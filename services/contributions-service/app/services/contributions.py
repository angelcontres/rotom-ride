"""Lógica de negocio de aportes/billeteras (CBK-11).

La cotización síncrona valida la existencia de la billetera y devuelve
el monto base informado por el conductor (`baseContributionCents` de la
ruta); el débito real ocurre asíncronamente en CBK-12.
"""

from sqlalchemy.orm import Session

from app.models.wallet import StudentWallet
from app.repositories.wallets import WalletRepository
from app.schemas.contributions import QuoteRequest, QuoteResponse
from app.schemas.wallets import WalletResponse

# Saldos iniciales de la semilla (CBK-11): Ana $5.00, Luis $0.50.
DEFAULT_WALLETS: tuple[tuple[str, str, int], ...] = (
    ("student-ana", "Ana", 500),
    ("student-luis", "Luis", 50),
)


class WalletNotFoundError(Exception):
    def __init__(self, student_id: str) -> None:
        super().__init__(f"Billetera no encontrada para {student_id}")
        self.student_id = student_id


class ContributionService:
    def __init__(self, wallet_repository: WalletRepository) -> None:
        self._wallets = wallet_repository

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
