"""Contrato de eventos RabbitMQ (SAD-03 §3.5).

Entrada: envolvente `SeatReserved` que produce rides-service (Outbox).
Salida: `ContributionApproved` / `ContributionRejected` con el mismo
`correlationId` de la Saga. El `eventId` del resultado es determinista
(uuid5 desde el eventId origen) para que una republicación tras caída
sea reconocible como duplicado por el consumidor de Java.
"""

import uuid
from datetime import datetime, timezone
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from app.schemas.contributions import STUDENT_ID_PATTERN


class SeatReservedPayload(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="ignore")

    request_id: uuid.UUID = Field(alias="requestId")
    route_id: uuid.UUID = Field(alias="routeId")
    passenger_id: str = Field(
        alias="passengerId", min_length=1, max_length=64, pattern=STUDENT_ID_PATTERN
    )
    dropoff_lat: float = Field(alias="dropoffLat", ge=-90, le=90, allow_inf_nan=False)
    dropoff_lng: float = Field(alias="dropoffLng", ge=-180, le=180, allow_inf_nan=False)
    amount_cents: int = Field(alias="amountCents", gt=0)
    simulate_transient_error: bool = Field(
        default=False, alias="simulateTransientError"
    )
    simulate_permanent_error: bool = Field(
        default=False, alias="simulatePermanentError"
    )


class SeatReservedEnvelope(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="ignore")

    event_id: uuid.UUID = Field(alias="eventId")
    event_type: Literal["SeatReserved"] = Field(alias="eventType")
    occurred_at: datetime = Field(alias="occurredAt")
    correlation_id: uuid.UUID = Field(alias="correlationId")
    traceparent: str | None = None
    payload: SeatReservedPayload


class ContributionResultPayload(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    request_id: uuid.UUID = Field(alias="requestId")
    route_id: uuid.UUID = Field(alias="routeId")
    passenger_id: str = Field(alias="passengerId")
    amount_cents: int = Field(alias="amountCents")
    contribution_id: uuid.UUID = Field(alias="contributionId")
    status: str
    reason: str | None = None


def result_event_id(source_event_id: uuid.UUID, status: str) -> uuid.UUID:
    return uuid.uuid5(
        uuid.NAMESPACE_URL, f"carbook:contribution-result:{source_event_id}:{status}"
    )


def build_result_envelope(
    *,
    source: SeatReservedEnvelope,
    status: str,
    contribution_id: uuid.UUID,
    reason: str | None,
) -> dict:
    payload = ContributionResultPayload(
        request_id=source.payload.request_id,
        route_id=source.payload.route_id,
        passenger_id=source.payload.passenger_id,
        amount_cents=source.payload.amount_cents,
        contribution_id=contribution_id,
        status=status,
        reason=reason,
    )
    return {
        "eventId": str(result_event_id(source.event_id, status)),
        "eventType": "ContributionApproved" if status == "APPROVED" else "ContributionRejected",
        "occurredAt": datetime.now(timezone.utc)
        .isoformat()
        .replace("+00:00", "Z"),
        "correlationId": str(source.correlation_id),
        "traceparent": source.traceparent,
        "payload": payload.model_dump(
            by_alias=True, exclude_none=True, mode="json"
        ),
    }
