"""DTOs REST del servicio (contrato SAD-03 §3.3.2).

Validación de borde (capa de servicio, autoritativa): ids con patrón
acotado y trim, montos enteros en centavos > 0, distancia finita >= 0.
Cualquier violación llega como 422 en el handler de `app.main`.
"""

import uuid

from pydantic import BaseModel, ConfigDict, Field, field_validator

STUDENT_ID_PATTERN = r"^[A-Za-z0-9][A-Za-z0-9._-]*$"


class QuoteRequest(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    correlation_id: uuid.UUID = Field(alias="correlationId")
    passenger_id: str = Field(
        alias="passengerId",
        min_length=1,
        max_length=64,
        pattern=STUDENT_ID_PATTERN,
    )
    distance_meters: float = Field(
        alias="distanceMeters", ge=0, allow_inf_nan=False
    )
    base_contribution_cents: int = Field(alias="baseContributionCents", gt=0)

    @field_validator("passenger_id", mode="before")
    @classmethod
    def _strip_passenger_id(cls, value):
        if isinstance(value, str):
            return value.strip()
        return value


class QuoteResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    passenger_id: str = Field(alias="passengerId")
    quoted_amount_cents: int = Field(alias="quotedAmountCents")
    wallet_exists: bool = Field(alias="walletExists")
    current_balance_cents: int = Field(alias="currentBalanceCents")
