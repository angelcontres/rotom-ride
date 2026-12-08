import uuid

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models.contribution import Contribution


class ContributionRepository:
    def __init__(self, session: Session) -> None:
        self._session = session

    def add(self, contribution: Contribution) -> Contribution:
        self._session.add(contribution)
        self._session.flush()
        return contribution

    def get_by_request_id(self, request_id: uuid.UUID) -> Contribution | None:
        stmt = select(Contribution).where(Contribution.request_id == request_id)
        return self._session.scalars(stmt).first()
