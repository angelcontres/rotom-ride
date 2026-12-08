from fastapi import APIRouter

from app.api.routes import contributions, health, wallets

api_router = APIRouter()
api_router.include_router(health.router)
api_router.include_router(contributions.router, prefix="/contributions")
api_router.include_router(wallets.router, prefix="/wallets")
