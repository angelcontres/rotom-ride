from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.wallet import StudentWallet


class WalletRepository:
    def __init__(self, session: Session) -> None:
        self._session = session

    def get_by_student_id(self, student_id: str) -> StudentWallet | None:
        return self._session.get(StudentWallet, student_id)

    def get_for_update(self, student_id: str) -> StudentWallet | None:
        stmt = select(StudentWallet).where(StudentWallet.student_id == student_id)
        if self._session.bind is not None and self._session.bind.dialect.name != "sqlite":
            stmt = stmt.with_for_update()
        return self._session.scalars(stmt).first()

    def add(self, wallet: StudentWallet) -> StudentWallet:
        self._session.add(wallet)
        self._session.flush()
        return wallet
