import json
import uuid

import pytest

from app.core.config import Settings
from app.messaging.consumer import SeatReservedConsumer
from app.models.database import get_engine, get_session_factory, init_db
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
    def __init__(self):
        self.published = []

    def publish_result(self, exchange, **kwargs):
        self.published.append(kwargs)


def make_event_body(passenger_id="student-ana", amount_cents=100, **flags):
    payload = {
        "requestId": str(uuid.uuid4()),
        "routeId": str(uuid.uuid4()),
        "passengerId": passenger_id,
        "dropoffLat": -0.180653,
        "dropoffLng": -78.484863,
        "amountCents": amount_cents,
        "simulateTransientError": flags.get("simulateTransientError", False),
        "simulatePermanentError": flags.get("simulatePermanentError", False),
    }
    envelope = {
        "eventId": str(uuid.uuid4()),
        "eventType": "SeatReserved",
        "occurredAt": "2026-12-07T17:20:00Z",
        "correlationId": str(uuid.uuid4()),
        "traceparent": None,
        "payload": payload,
    }
    return json.dumps(envelope).encode(), envelope


@pytest.fixture()
def consumer_setup(settings: Settings):
    engine = get_engine(settings)
    init_db(engine)
    session_factory = get_session_factory(engine)
    with session_factory() as session:
        seed_default_wallets(session)
    publisher = FakePublisher()
    consumer = SeatReservedConsumer(session_factory, settings, publisher=publisher)
    return consumer, publisher, session_factory


def _balance(session_factory, student_id):
    with session_factory() as session:
        wallet = WalletRepository(session).get_by_student_id(student_id)
        return wallet.balance_cents if wallet else None


def test_consumer_aprueba_y_debita(consumer_setup):
    consumer, publisher, session_factory = consumer_setup
    body, _ = make_event_body(amount_cents=100)
    channel = FakeChannel()

    consumer.handle_message(body, delivery_tag=1, headers={}, channel=channel)

    assert channel.acked == [1]
    assert channel.nacked == []
    assert _balance(session_factory, "student-ana") == 400
    assert len(publisher.published) == 1
    assert publisher.published[0]["status"] == "APPROVED"


def test_consumer_rechaza_por_saldo_insuficiente(consumer_setup):
    consumer, publisher, session_factory = consumer_setup
    body, _ = make_event_body(passenger_id="student-luis", amount_cents=100)
    channel = FakeChannel()

    consumer.handle_message(body, delivery_tag=2, headers={}, channel=channel)

    assert channel.acked == [2]
    assert _balance(session_factory, "student-luis") == 50
    assert publisher.published[0]["status"] == "REJECTED"
    assert publisher.published[0]["reason"]


def test_consumer_mensaje_invalido_va_a_dlq_sin_efectos(consumer_setup):
    consumer, publisher, session_factory = consumer_setup
    channel = FakeChannel()

    consumer.handle_message(b"not-json", delivery_tag=3, headers={}, channel=channel)

    assert channel.nacked == [(3, False)]
    assert channel.acked == []
    assert publisher.published == []
    assert _balance(session_factory, "student-ana") == 500
