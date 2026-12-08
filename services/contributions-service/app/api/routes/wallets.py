from typing import Annotated

from fastapi import APIRouter, Depends, Path

from app.api.deps import get_contribution_service
from app.schemas.contributions import STUDENT_ID_PATTERN
from app.schemas.wallets import WalletResponse
from app.services.contributions import ContributionService

router = APIRouter(tags=["wallets"])


@router.get("/{studentId}", response_model=WalletResponse)
def get_wallet(
    studentId: Annotated[
        str,
        Path(min_length=1, max_length=64, pattern=STUDENT_ID_PATTERN),
    ],
    service: ContributionService = Depends(get_contribution_service),
) -> WalletResponse:
    return service.get_wallet(studentId)
