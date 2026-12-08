"""Publicador AMQP con Publisher Confirms y mensajes persistentes."""

import uuid

import pika
from pika.adapters.blocking_connection import BlockingChannel

from app.messaging.events import SeatReservedEnvelope, build_result_envelope


class RabbitPublisher:
    def __init__(self, channel: BlockingChannel) -> None:
        self._channel = channel
        self._channel.confirm_delivery()

    def publish(
        self,
        exchange: str,
        routing_key: str,
        body: bytes,
        headers: dict | None = None,
        correlation_id: uuid.UUID | None = None,
    ) -> None:
        properties = pika.BasicProperties(
            content_type="application/json",
            delivery_mode=2,
            headers=headers or {},
            correlation_id=str(correlation_id) if correlation_id else None,
        )
        # Con confirms activados, basic_publish lanza UnroutableError /
        # NackError si el broker no confirma; no devuelve éxito falso.
        self._channel.basic_publish(
            exchange=exchange,
            routing_key=routing_key,
            body=body,
            properties=properties,
            mandatory=True,
        )

    def publish_result(
        self,
        exchange: str,
        *,
        source: SeatReservedEnvelope,
        status: str,
        contribution_id: uuid.UUID,
        reason: str | None,
        traceparent: str | None,
    ) -> None:
        import json

        envelope = build_result_envelope(
            source=source,
            status=status,
            contribution_id=contribution_id,
            reason=reason,
        )
        routing_key = (
            "contribution.approved" if status == "APPROVED" else "contribution.rejected"
        )
        headers = {"traceparent": traceparent} if traceparent else {}
        self.publish(
            exchange,
            routing_key,
            json.dumps(envelope).encode(),
            headers=headers,
            correlation_id=source.correlation_id,
        )
