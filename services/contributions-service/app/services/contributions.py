"""Lógica de negocio de aportes/billeteras (CBK-11).

La cotización síncrona valida la existencia de la billetera y devuelve
el monto base informado por el conductor (`baseContributionCents` de la
ruta); el débito real ocurre asíncronamente en CBK-12.
"""

import uuid
from dataclasses import dataclass
from typing import TYPE_CHECKING

from sqlalchemy.orm import Session

from app.models.contribution import Contribution
from app.models.wallet import StudentWallet
from app.repositories.contributions import ContributionRepository
from app.repositories.processed_events import ProcessedEventRepository
from app.repositories.wallets import WalletRepository
from app.schemas.contributions import QuoteRequest, QuoteResponse
from app.schemas.wallets import WalletResponse

if TYPE_CHECKING:
    from app.messaging.events import SeatReservedEnvelope

# Saldos iniciales de la semilla (CBK-11): Ana $5.00, Luis $0.50.
DEFAULT_WALLETS: tuple[tuple[str, str, int], ...] = (
    ("student-ana", "Ana", 500),
    ("student-luis", "Luis", 50),
)


@dataclass(frozen=True)
class ContributionOutcome:
    status: str  # APPROVED | REJECTED
    contribution_id: uuid.UUID
    reason: str | None = None
    duplicate: bool = False


class WalletNotFoundError(Exception):
    def __init__(self, student_id: str) -> None:
        super().__init__(f"Billetera no encontrada para {student_id}")
        self.student_id = student_id


class ContributionService:
    def __init__(
        self,
        wallet_repository: WalletRepository,
        contribution_repository: ContributionRepository | None = None,
        session: Session | None = None,
        processed_event_repository: ProcessedEventRepository | None = None,
    ) -> None:
        self._wallets = wallet_repository
        self._contributions = contribution_repository
        self._session = session
        self._processed = processed_event_repository

    def quote(self, request: QuoteRequest) -> QuoteResponse:
        wallet = self._require_wallet(request.passenger_id)
        return QuoteResponse(
            passenger_id=wallet.student_id,
            quoted_amount_cents=request.base_contribution_cents,
            wallet_exists=True,
            current_balance_cents=wallet.balance_cents,
        )

    def get_wallet(self, student_id: str) -> WalletResponse:
        return WalletResponse.from_wallet(self._require_wallet(student_id))

    def process_seat_reserved(
        self, event: "SeatReservedEnvelope"
    ) -> ContributionOutcome:
        """Debita la billetera si hay saldo o la rechaza (CBK-12).

        Corre en la transacción del caller si ya hay una abierta; si no,
        abre una propia. Desde CBK-13 es idempotente por eventId: una
        entrega repetida devuelve el resultado ya persistido sin
        volver a aplicar efectos.
        """
        if self._session is not None and not self._session.in_transaction():
            with self._session.begin():
                return self._process_seat_reserved(event)
        return self._process_seat_reserved(event)

    def _process_seat_reserved(
        self, event: "SeatReservedEnvelope"
    ) -> ContributionOutcome:
        if self._contributions is None:
            raise RuntimeError("ContributionRepository requerido para procesar eventos")
        payload = event.payload

        # Idempotencia (CBK-13): mismo eventId -> mismo resultado, sin
        # segundo débito ni segundo registro.
        if self._processed is not None and self._processed.exists(event.event_id):
            existing = self._contributions.get_by_request_id(payload.request_id)
            if existing is None:
                raise RuntimeError(
                    f"processed_events sin contribution para eventId={event.event_id}"
                )
            return ContributionOutcome(
                status=existing.status,
                contribution_id=existing.id,
                reason=existing.reason,
                duplicate=True,
            )

        wallet = self._wallets.get_for_update(payload.passenger_id)

        if wallet is None:
            status, reason = "REJECTED", "Billetera no encontrada"
        elif wallet.balance_cents >= payload.amount_cents:
            wallet.balance_cents -= payload.amount_cents
            status, reason = "APPROVED", None
        else:
            status = "REJECTED"
            reason = "Saldo insuficiente en la billetera estudiantil"

        contribution = self._contributions.add(
            Contribution(
                request_id=payload.request_id,
                correlation_id=event.correlation_id,
                passenger_id=payload.passenger_id,
                amount_cents=payload.amount_cents,
                status=status,
                reason=reason,
            )
        )
        if self._processed is not None:
            self._processed.add(event.event_id, event.event_type)

        return ContributionOutcome(
            status=status,
            contribution_id=contribution.id,
            reason=reason,
        )

    def _require_wallet(self, student_id: str) -> StudentWallet:
        wallet = self._wallets.get_by_student_id(student_id)
        if wallet is None:
            raise WalletNotFoundError(student_id)
        return wallet


def seed_default_wallets(session: Session) -> int:
    """Inserta las billeteras semilla si no existen. Idempotente."""
    repository = WalletRepository(session)
    for student_id, display_name, balance_cents in DEFAULT_WALLETS:
        if repository.get_by_student_id(student_id) is None:
            repository.add(
                StudentWallet(
                    student_id=student_id,
                    display_name=display_name,
                    balance_cents=balance_cents,
                )
            )
    session.commit()
    return len(DEFAULT_WALLETS)
