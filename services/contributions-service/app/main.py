"""Composition root del servicio: crea la app, el engine y los handlers.

Errores estandarizados (skill data-validation):
- 422 entrada inválida -> {"message": ..., "errors": {"campo": ["motivo"]}}
- 404 billetera inexistente -> mismo formato, campo studentId/passengerId
"""

import threading
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from app.api.router import api_router
from app.core.config import Settings, get_settings
from app.core.telemetry import setup_telemetry
from app.messaging.consumer import SeatReservedConsumer
from app.models.database import get_engine, get_session_factory, init_db
from app.services.contributions import WalletNotFoundError, seed_default_wallets


def _validation_errors(exc: RequestValidationError) -> dict[str, list[str]]:
    errors: dict[str, list[str]] = {}
    for error in exc.errors():
        loc = error["loc"]
        field = str(loc[-1]) if loc else "body"
        # Nuestros DTOs exponen alias camelCase; el loc ya trae el alias
        # en los campos del body (passengerId, distanceMeters, ...).
        errors.setdefault(field, []).append(error["msg"])
    return errors


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    settings: Settings = app.state.settings
    if settings.create_tables:
        init_db(app.state.engine)
    if settings.seed_on_startup:
        with app.state.session_factory() as session:
            seed_default_wallets(session)

    consumer: SeatReservedConsumer | None = None
    consumer_thread: threading.Thread | None = None
    stop_event = threading.Event()
    if settings.consumer_enabled:
        consumer = SeatReservedConsumer(app.state.session_factory, settings)
        consumer_thread = threading.Thread(
            target=consumer.run,
            args=(stop_event,),
            daemon=True,
            name="contributions-seat-reserved-consumer",
        )
        consumer_thread.start()

    try:
        yield
    finally:
        stop_event.set()
        if consumer is not None:
            consumer.close()
        if consumer_thread is not None:
            consumer_thread.join(timeout=5)


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or get_settings()
    engine = get_engine(settings)

    app = FastAPI(title=settings.app_name, lifespan=lifespan)
    app.state.settings = settings
    app.state.engine = engine
    app.state.session_factory = get_session_factory(engine)

    @app.exception_handler(RequestValidationError)
    async def validation_handler(
        _request: Request, exc: RequestValidationError
    ) -> JSONResponse:
        return JSONResponse(
            status_code=422,
            content={
                "message": "Datos de entrada inválidos",
                "errors": _validation_errors(exc),
            },
        )

    @app.exception_handler(WalletNotFoundError)
    async def wallet_not_found_handler(
        _request: Request, exc: WalletNotFoundError
    ) -> JSONResponse:
        return JSONResponse(
            status_code=404,
            content={
                "message": "Billetera no encontrada",
                "errors": {
                    "studentId": [
                        f"La billetera del estudiante {exc.student_id} no existe."
                    ]
                },
            },
        )

    app.include_router(api_router, prefix="/api/v1")
    setup_telemetry(app, settings)
    return app


app = create_app()
