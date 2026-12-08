from fastapi import APIRouter, Depends

from app.api.deps import get_contribution_service
from app.schemas.contributions import QuoteRequest, QuoteResponse
from app.services.contributions import ContributionService

router = APIRouter(tags=["contributions"])


@router.post("/quote", response_model=QuoteResponse)
def quote(
    request: QuoteRequest,
    service: ContributionService = Depends(get_contribution_service),
) -> QuoteResponse:
    # La validación de entrada (422) y de billetera inexistente (404)
    # ocurre en la capa de servicio / handlers de app.main.
    return service.quote(request)
