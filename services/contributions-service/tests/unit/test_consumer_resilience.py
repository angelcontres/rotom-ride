import json
import uuid

import pytest

from app.core.config import Settings
from app.messaging.consumer import SeatReservedConsumer
from app.models.database import get_engine, get_session_factory, init_db
from app.repositories.contributions import ContributionRepository
from app.repositories.wallets import WalletRepository
from app.services.contributions import seed_default_wallets


class FakeChannel:
    def __init__(self):
        self.acked = []
        self.nacked = []

    def basic_ack(self, delivery_tag):
        self.acked.append(delivery_tag)

    def basic_nack(self, delivery_tag, requeue=False):
        self.nacked.append((delivery_tag, requeue))


class FakePublisher:
    def __init__(self, fail_result_times=0):
        self.results = []
        self.retries = []
        self._fail_result_times = fail_result_times

    def publish_result(self, exchange, **kwargs):
        if self._fail_result_times > 0:
            self._fail_result_times -= 1
            raise RuntimeError("broker no confirmó la publicación")
        self.results.append(kwargs)

    def publish(self, exchange, routing_key, body, headers=None, correlation_id=None):
        self.retries.append(
            {
                "exchange": exchange,
                "routing_key": routing_key,
                "headers": headers or {},
            }
        )


def make_event_body(passenger_id="student-ana", amount_cents=100, **flags):
    envelope = {
        "eventId": str(uuid.uuid4()),
        "eventType": "SeatReserved",
        "occurredAt": "2026-12-07T17:20:00Z",
        "correlationId": str(uuid.uuid4()),
        "traceparent": None,
        "payload": {
            "requestId": str(uuid.uuid4()),
            "routeId": str(uuid.uuid4()),
            "passengerId": passenger_id,
            "dropoffLat": -0.180653,
            "dropoffLng": -78.484863,
            "amountCents": amount_cents,
            "simulateTransientError": flags.get("simulateTransientError", False),
            "simulatePermanentError": flags.get("simulatePermanentError", False),
        },
    }
    return json.dumps(envelope).encode(), envelope


@pytest.fixture()
def setup_consumer(settings: Settings):
    def _make(publisher):
        engine = get_engine(settings)
        init_db(engine)
        session_factory = get_session_factory(engine)
        with session_factory() as session:
            seed_default_wallets(session)
        consumer = SeatReservedConsumer(
            session_factory, settings, publisher=publisher
        )
        return consumer, session_factory

    return _make


def _balance(session_factory, student_id):
    with session_factory() as session:
        wallet = WalletRepository(session).get_by_student_id(student_id)
        return wallet.balance_cents


def test_duplicado_no_vuelve_a_debitar(setup_consumer):
    publisher = FakePublisher()
    consumer, session_factory = setup_consumer(publisher)
    body, _ = make_event_body(amount_cents=100)
    channel = FakeChannel()

    consumer.handle_message(body, 1, {}, channel)
    consumer.handle_message(body, 2, {}, channel)

    assert channel.acked == [1, 2]
    assert channel.nacked == []
    assert _balance(session_factory, "student-ana") == 400
    # Dos publicaciones del mismo resultado (mismo eventId determinista)
    assert len(publisher.results) == 2
    assert (
        publisher.results[0]["contribution_id"]
        == publisher.results[1]["contribution_id"]
    )

    with session_factory() as session:
        import uuid as _uuid

        request_id = _uuid.UUID(
            json.loads(body)["payload"]["requestId"]
        )
        contribution = ContributionRepository(session).get_by_request_id(request_id)
    assert contribution is not None
    assert contribution.status == "APPROVED"


def test_transitorio_reintenta_y_luego_procesa(setup_consumer):
    publisher = FakePublisher()
    consumer, session_factory = setup_consumer(publisher)
    body, _ = make_event_body(simulateTransientError=True)
    channel = FakeChannel()

    consumer.handle_message(body, 1, {"x-retry-count": 0}, channel)
    assert _balance(session_factory, "student-ana") == 500
    assert publisher.retries[-1]["exchange"] == ""
    assert publisher.retries[-1]["routing_key"] == "contributions.seat-reserved.retry.q"
    assert publisher.retries[-1]["headers"]["x-retry-count"] == 1

    consumer.handle_message(body, 2, {"x-retry-count": 1}, channel)
    assert _balance(session_factory, "student-ana") == 500
    assert publisher.retries[-1]["headers"]["x-retry-count"] == 2

    # Tercer intento: el fallo simulado ya no aplica y procesa.
    consumer.handle_message(body, 3, {"x-retry-count": 2}, channel)
    assert channel.acked == [1, 2, 3]
    assert _balance(session_factory, "student-ana") == 400
    assert publisher.results[-1]["status"] == "APPROVED"


def test_permanente_simulado_va_a_dlq_sin_efectos(setup_consumer):
    publisher = FakePublisher()
    consumer, session_factory = setup_consumer(publisher)
    body, _ = make_event_body(simulatePermanentError=True)
    channel = FakeChannel()

    consumer.handle_message(body, 9, {}, channel)

    assert channel.nacked == [(9, False)]
    assert channel.acked == []
    assert publisher.results == []
    assert _balance(session_factory, "student-ana") == 500


def test_payload_invalido_va_a_dlq(setup_consumer):
    publisher = FakePublisher()
    consumer, session_factory = setup_consumer(publisher)
    body, envelope = make_event_body()
    envelope["payload"]["dropoffLat"] = 999.0
    envelope["payload"]["amountCents"] = 0
    channel = FakeChannel()

    consumer.handle_message(
        json.dumps(envelope).encode(), 10, {}, channel
    )

    assert channel.nacked == [(10, False)]
    assert _balance(session_factory, "student-ana") == 500


def test_fallo_de_publicacion_reintenta_sin_doble_debito(setup_consumer):
    publisher = FakePublisher(fail_result_times=1)
    consumer, session_factory = setup_consumer(publisher)
    body, _ = make_event_body(amount_cents=100)
    channel = FakeChannel()

    # 1er intento: debita y commitea, pero la publicación falla ->
    # republica el SeatReserved con x-retry-count=1 y ACK del original.
    consumer.handle_message(body, 1, {}, channel)
    assert _balance(session_factory, "student-ana") == 400
    assert publisher.retries[-1]["headers"]["x-retry-count"] == 1

    # 2do intento (redelivery): duplicado detectado, publica el mismo
    # resultado sin volver a debitar.
    consumer.handle_message(body, 2, {"x-retry-count": 1}, channel)
    assert channel.acked == [1, 2]
    assert _balance(session_factory, "student-ana") == 400
    assert publisher.results[-1]["status"] == "APPROVED"


def test_reintentos_agotados_van_a_dlq(setup_consumer):
    publisher = FakePublisher()
    consumer, session_factory = setup_consumer(publisher)
    body, _ = make_event_body(simulateTransientError=True)
    channel = FakeChannel()

    # Cuando attempt == max_retries (3), fuerza fallo permanente/no recuperado
    # simulando un error transitorio agotado con max_retries=2 -> va directo a DLQ.
    exhausted_consumer = SeatReservedConsumer(
        session_factory,
        consumer._settings,
        publisher=publisher,
        max_retries=3,
        transient_failures=4,
    )
    exhausted_consumer.handle_message(body, 4, {"x-retry-count": 3}, channel)

    assert channel.nacked == [(4, False)]
    assert channel.acked == []
    assert publisher.retries == []
    assert publisher.results == []
    assert _balance(session_factory, "student-ana") == 500
