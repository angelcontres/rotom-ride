"""Consumidor RabbitMQ de SeatReserved (CBK-12 y CBK-13).

Recibe `SeatReserved` desde `contributions.seat-reserved.q`, aplica el
débito/rechazo en una transacción local y publica
`ContributionApproved`/`ContributionRejected` con Publisher Confirms.
El ACK manual va después de confirmar el efecto persistido y la
publicación.

Resiliencia (CBK-13):
- Idempotencia por `eventId` (`processed_events` en la misma tx): una
  entrega repetida devuelve el resultado ya persistido sin re-debitar.
- Fallo transitorio (o `simulateTransientError`): se republica el
  mismo mensaje con `x-retry-count` incrementado, hasta `max_retries`
  reintentos; al agotarlos va a la DLQ.
- Fallo permanente (mensaje inválido o `simulatePermanentError`):
  NACK sin requeue → DLX → `contributions.seat-reserved.dlq`, sin
  bloquear el resto de la cola.
"""

import json
import logging
import threading
import time
import uuid
from collections.abc import Callable
from typing import Any

import pika
from opentelemetry import trace
from pydantic import ValidationError

from app.core.config import Settings
from app.core.telemetry import current_traceparent, extract_trace_context
from app.messaging.events import SeatReservedEnvelope
from app.messaging.publisher import RabbitPublisher
from app.repositories.contributions import ContributionRepository
from app.repositories.processed_events import ProcessedEventRepository
from app.repositories.wallets import WalletRepository
from app.services.contributions import ContributionService

logger = logging.getLogger(__name__)

QUEUE = "contributions.seat-reserved.q"
RETRY_QUEUE = "contributions.seat-reserved.retry.q"
DLQ = "contributions.seat-reserved.dlq"
DLX = "carpool.dlx"
ROUTING_SEAT_RESERVED = "ride.seat.reserved"


class TransientProcessingError(Exception):
    def __init__(self, attempt: int) -> None:
        super().__init__(f"Fallo transitorio (intento {attempt})")
        self.attempt = attempt


class PermanentProcessingError(Exception):
    pass


class SeatReservedConsumer:
    def __init__(
        self,
        session_factory: Callable,
        settings: Settings,
        publisher: RabbitPublisher | None = None,
        max_retries: int = 3,
        transient_failures: int = 2,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._publisher = publisher
        self._max_retries = max_retries
        self._transient_failures = transient_failures
        self._connection: pika.BlockingConnection | None = None

    # -- helpers --
    @staticmethod
    def _retry_count(headers: dict[str, Any]) -> int:
        try:
            return max(int(headers.get("x-retry-count", 0) or 0), 0)
        except (TypeError, ValueError):
            return 0

    @staticmethod
    def _parse_event(body: bytes) -> SeatReservedEnvelope:
        try:
            return SeatReservedEnvelope.model_validate(json.loads(body))
        except (ValueError, ValidationError) as exc:
            raise PermanentProcessingError(f"Mensaje inválido: {exc}") from exc

    def _republish_or_dlq(
        self,
        body: bytes,
        headers: dict[str, Any],
        attempt: int,
        channel,
        delivery_tag: int,
    ) -> None:
        """Republica con contador incrementado (y ACK del original);
        si ya se agotaron los reintentos o la republicación falla, el
        original va a la DLQ vía NACK sin requeue."""
        if self._publisher is None or attempt >= self._max_retries:
            channel.basic_nack(delivery_tag=delivery_tag, requeue=False)
            return
        retry_headers = {**headers, "x-retry-count": attempt + 1}
        correlation_id = None
        try:
            raw = json.loads(body)
            correlation_id = uuid.UUID(raw["correlationId"])
        except Exception:
            correlation_id = None
        try:
            # Publica al exchange por defecto hacia RETRY_QUEUE (TTL 2000ms)
            # para evitar un bucle inmediato; al vencer el TTL RabbitMQ la
            # devuelve a carpool.events / ride.seat.reserved.
            self._publisher.publish(
                "",
                RETRY_QUEUE,
                body,
                headers=retry_headers,
                correlation_id=correlation_id,
            )
        except Exception:
            logger.exception("No se pudo republicar para reintento; va a DLQ")
            channel.basic_nack(delivery_tag=delivery_tag, requeue=False)
            return
        logger.warning(
            "Reintento %s programado en %s (correlationId=%s)",
            attempt + 1,
            RETRY_QUEUE,
            correlation_id,
        )
        channel.basic_ack(delivery_tag=delivery_tag)

    # -- procesamiento de un mensaje (testeable sin broker) --
    def handle_message(
        self,
        body: bytes,
        delivery_tag: int,
        headers: dict[str, Any] | None,
        channel,
    ) -> None:
        headers = headers or {}
        attempt = self._retry_count(headers)
        traceparent = headers.get("traceparent")
        event: SeatReservedEnvelope | None = None
        tracer = trace.get_tracer(__name__)
        parent_ctx = extract_trace_context(headers)

        with tracer.start_as_current_span(f"consume {QUEUE}", context=parent_ctx) as span:
            try:
                event = self._parse_event(body)
                span.set_attribute("carbook.correlation_id", str(event.correlation_id))
                span.set_attribute("carbook.event_id", str(event.event_id))
                if event.payload.simulate_permanent_error:
                    raise PermanentProcessingError(
                        "simulatePermanentError=true (fallo permanente simulado)"
                    )
                if (
                    event.payload.simulate_transient_error
                    and attempt < self._transient_failures
                ):
                    raise TransientProcessingError(attempt)

                if self._publisher is None:
                    raise RuntimeError("Publisher no configurado en el consumidor")

                with self._session_factory() as session:
                    with session.begin():
                        service = ContributionService(
                            WalletRepository(session),
                            ContributionRepository(session),
                            session,
                            ProcessedEventRepository(session),
                        )
                        outcome = service.process_seat_reserved(event)

                self._publisher.publish_result(
                    self._settings.rabbitmq_exchange,
                    source=event,
                    status=outcome.status,
                    contribution_id=outcome.contribution_id,
                    reason=outcome.reason,
                    traceparent=current_traceparent(traceparent or event.traceparent),
                )
            except PermanentProcessingError as exc:
                span.record_exception(exc)
                logger.error(
                    "Mensaje no procesable en %s; va a DLQ: %s", QUEUE, exc
                )
                channel.basic_nack(delivery_tag=delivery_tag, requeue=False)
                return
            except TransientProcessingError as exc:
                span.record_exception(exc)
                self._republish_or_dlq(body, headers, attempt, channel, delivery_tag)
                return
            except Exception as exc:
                span.record_exception(exc)
                logger.exception(
                    "Fallo procesando SeatReserved correlationId=%s intento=%s",
                    event.correlation_id if event else None,
                    attempt,
                )
                self._republish_or_dlq(body, headers, attempt, channel, delivery_tag)
                return

            logger.info(
                "SeatReserved procesado correlationId=%s eventId=%s status=%s duplicate=%s",
                event.correlation_id,
                event.event_id,
                outcome.status,
                outcome.duplicate,
            )
            channel.basic_ack(delivery_tag=delivery_tag)

    # -- bucle de consumo --
    def _declare_topology(self, channel) -> None:
        exchange = self._settings.rabbitmq_exchange
        channel.exchange_declare(exchange=DLX, exchange_type="direct", durable=True)
        channel.exchange_declare(
            exchange=exchange, exchange_type="topic", durable=True
        )
        channel.queue_declare(
            queue=QUEUE,
            durable=True,
            arguments={
                "x-dead-letter-exchange": DLX,
                "x-dead-letter-routing-key": DLQ,
            },
        )
        channel.queue_declare(
            queue=RETRY_QUEUE,
            durable=True,
            arguments={
                "x-message-ttl": 2000,
                "x-dead-letter-exchange": exchange,
                "x-dead-letter-routing-key": ROUTING_SEAT_RESERVED,
            },
        )
        channel.queue_declare(queue=DLQ, durable=True)
        channel.queue_bind(
            exchange=exchange, queue=QUEUE, routing_key=ROUTING_SEAT_RESERVED
        )
        channel.queue_bind(exchange=DLX, queue=DLQ, routing_key=DLQ)

    def run(self, stop_event: threading.Event) -> None:
        settings = self._settings
        url = (
            f"amqp://{settings.rabbitmq_user}:{settings.rabbitmq_password}"
            f"@{settings.rabbitmq_host}:{settings.rabbitmq_port}"
            f"{settings.rabbitmq_vhost}"
        )
        while not stop_event.is_set():
            try:
                self._connection = pika.BlockingConnection(
                    pika.URLParameters(url)
                )
                channel = self._connection.channel()
                self._publisher = RabbitPublisher(channel)
                self._declare_topology(channel)
                channel.basic_qos(prefetch_count=settings.consumer_prefetch)

                def _callback(_ch, method, properties, body):
                    self.handle_message(
                        body,
                        method.delivery_tag,
                        properties.headers if properties else None,
                        channel,
                    )

                channel.basic_consume(queue=QUEUE, on_message_callback=_callback)
                logger.info("Consumidor escuchando en %s", QUEUE)
                channel.start_consuming()
            except Exception:
                if stop_event.is_set():
                    break
                logger.exception(
                    "Consumidor desconectado; reintentando en 2s"
                )
                time.sleep(2)
            finally:
                if self._connection is not None:
                    try:
                        self._connection.close()
                    except Exception:
                        pass
                    self._connection = None

    def close(self) -> None:
        if self._connection is not None:
            try:
                self._connection.close()
            except Exception:
                pass
