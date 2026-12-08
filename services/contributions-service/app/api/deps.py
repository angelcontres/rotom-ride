"""Proveedores de dependencias FastAPI (sesión, repositorios, servicios)."""

from collections.abc import Iterator

from fastapi import Depends, Request
from sqlalchemy.orm import Session

from app.repositories.wallets import WalletRepository
from app.services.contributions import ContributionService


def get_session(request: Request) -> Iterator[Session]:
    session_factory = request.app.state.session_factory
    with session_factory() as session:
        yield session


def get_wallet_repository(
    session: Session = Depends(get_session),
) -> WalletRepository:
    return WalletRepository(session)


def get_contribution_service(
    wallet_repository: WalletRepository = Depends(get_wallet_repository),
) -> ContributionService:
    return ContributionService(wallet_repository)
