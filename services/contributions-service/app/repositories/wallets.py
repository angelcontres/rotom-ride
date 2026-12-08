from sqlalchemy.orm import Session

from app.models.wallet import StudentWallet


class WalletRepository:
    def __init__(self, session: Session) -> None:
        self._session = session

    def get_by_student_id(self, student_id: str) -> StudentWallet | None:
        return self._session.get(StudentWallet, student_id)

    def add(self, wallet: StudentWallet) -> StudentWallet:
        self._session.add(wallet)
        self._session.flush()
        return wallet
