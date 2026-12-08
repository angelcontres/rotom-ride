"""Consumidor RabbitMQ de SeatReserved (CBK-12).

Recibe `SeatReserved` desde `contributions.seat-reserved.q`, aplica el
débito/rechazo en una transacción local y publica
`ContributionApproved`/`ContributionRejected` con Publisher Confirms.
El ACK manual va después de confirmar el efecto persistido y la
publicación. La idempotencia por eventId y los reintentos acotados
llegan en CBK-13.
"""

import json
import logging
import threading
import time
from collections.abc import Callable
from typing import Any

import pika
from pydantic import ValidationError

from app.core.config import Settings
from app.messaging.events import SeatReservedEnvelope
from app.messaging.publisher import RabbitPublisher
from app.repositories.contributions import ContributionRepository
from app.repositories.wallets import WalletRepository
from app.services.contributions import ContributionService

logger = logging.getLogger(__name__)

QUEUE = "contributions.seat-reserved.q"
RETRY_QUEUE = "contributions.seat-reserved.retry.q"
DLQ = "contributions.seat-reserved.dlq"
DLX = "carpool.dlx"
ROUTING_SEAT_RESERVED = "ride.seat.reserved"


class SeatReservedConsumer:
    def __init__(
        self,
        session_factory: Callable,
        settings: Settings,
        publisher: RabbitPublisher | None = None,
    ) -> None:
        self._session_factory = session_factory
        self._settings = settings
        self._publisher = publisher
        self._connection: pika.BlockingConnection | None = None

    # -- procesamiento de un mensaje (testeable sin broker) --
    def handle_message(
        self,
        body: bytes,
        delivery_tag: int,
        headers: dict[str, Any] | None,
        channel,
    ) -> None:
        headers = headers or {}
        traceparent = headers.get("traceparent")
        try:
            event = SeatReservedEnvelope.model_validate(json.loads(body))
        except (ValueError, ValidationError) as exc:
            logger.error(
                "Mensaje inválido en %s; va a DLQ: %s", QUEUE, exc
            )
            channel.basic_nack(delivery_tag=delivery_tag, requeue=False)
            return

        if self._publisher is None:
            raise RuntimeError("Publisher no configurado en el consumidor")

        try:
            with self._session_factory() as session:
                with session.begin():
                    service = ContributionService(
                        WalletRepository(session),
                        ContributionRepository(session),
                        session,
                    )
                    outcome = service.process_seat_reserved(event)
        except Exception:
            logger.exception(
                "Fallo procesando SeatReserved correlationId=%s",
                event.correlation_id,
            )
            channel.basic_nack(delivery_tag=delivery_tag, requeue=False)
            return

        try:
            self._publisher.publish_result(
                self._settings.rabbitmq_exchange,
                source=event,
                status=outcome.status,
                contribution_id=outcome.contribution_id,
                reason=outcome.reason,
                traceparent=traceparent or event.traceparent,
            )
        except Exception:
            logger.exception(
                "Fallo publicando resultado para correlationId=%s",
                event.correlation_id,
            )
            channel.basic_nack(delivery_tag=delivery_tag, requeue=False)
            return

        logger.info(
            "SeatReserved procesado correlationId=%s eventId=%s status=%s",
            event.correlation_id,
            event.event_id,
            outcome.status,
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
