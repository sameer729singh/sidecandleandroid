"""Side Candle Exness FastAPI Backend — HTTPS + Firebase Auth protected broker gateway."""

from __future__ import annotations

import logging
from contextlib import asynccontextmanager
from typing import Callable

from fastapi import Depends, FastAPI, HTTPException, Query, Request, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.auth import make_auth_dependency, verify_firebase_id_token
from app.config import Settings, load_settings
from app.errors import ExnessUpstreamError
from app.exness_service import ExnessApiService
from app.models import (
    AuthenticatedUser,
    BalanceResponse,
    ClosePositionRequest,
    ConnectionStatusResponse,
    DealsResponse,
    DiagnosticsResponse,
    OrderExecutionResponse,
    OrderRequest,
)
from app.security import scrub_secrets


def create_app(
    settings: Settings | None = None,
    exness_service: ExnessApiService | None = None,
    token_verifier: Callable[[str, Settings], AuthenticatedUser] = verify_firebase_id_token,
) -> FastAPI:
    active_settings = settings or load_settings()
    logging.basicConfig(level=getattr(logging, active_settings.log_level, logging.INFO))
    service = exness_service or ExnessApiService(active_settings)

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        yield
        await service.aclose()

    app = FastAPI(
        title="Side Candle Exness API Gateway",
        version="1.0.0",
        description="Server-side Ed25519 Exness Trader API v1.0.2 proxy secured by Firebase ID Tokens.",
        lifespan=lifespan,
    )

    if active_settings.cors_allowed_origins:
        app.add_middleware(
            CORSMiddleware,
            allow_origins=list(active_settings.cors_allowed_origins),
            allow_credentials=False,
            allow_methods=["GET", "POST"],
            allow_headers=["Authorization", "Content-Type"],
        )

    require_user = make_auth_dependency(lambda: active_settings, verifier=token_verifier)

    @app.exception_handler(ExnessUpstreamError)
    async def handle_upstream_error(_request: Request, exc: ExnessUpstreamError) -> JSONResponse:
        status_code = exc.http_status if exc.http_status in (400, 401, 403, 404, 429, 502, 503) else 502
        return JSONResponse(
            status_code=status_code,
            content={
                "error_code": exc.error_name or f"HTTP_{exc.http_status}",
                "code": exc.error_code,
                "detail": exc.user_message,
                "retry_after_seconds": exc.retry_after_seconds,
            },
        )

    @app.exception_handler(ValueError)
    async def handle_value_error(_request: Request, exc: ValueError) -> JSONResponse:
        return JSONResponse(
            status_code=status.HTTP_400_BAD_REQUEST,
            content={"error_code": "INVALID_REQUEST", "detail": scrub_secrets(str(exc))},
        )

    @app.exception_handler(Exception)
    async def handle_unexpected_error(_request: Request, exc: Exception) -> JSONResponse:
        logging.getLogger("sidecandle.api").error("Unhandled server error: %s", type(exc).__name__)
        return JSONResponse(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            content={"error_code": "INTERNAL_ERROR", "detail": "Unexpected server error occurred."},
        )

    @app.get("/health", tags=["System"])
    async def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.post("/api/v1/exness/connect", response_model=ConnectionStatusResponse, tags=["Exness"])
    async def connect_account(_user: AuthenticatedUser = Depends(require_user)) -> ConnectionStatusResponse:
        return await service.connect(force_rediscover=True)

    @app.get("/api/v1/exness/status", response_model=ConnectionStatusResponse, tags=["Exness"])
    async def connection_status(_user: AuthenticatedUser = Depends(require_user)) -> ConnectionStatusResponse:
        return await service.get_status()

    @app.get("/api/v1/exness/balance", response_model=BalanceResponse, tags=["Exness"])
    async def account_balance(_user: AuthenticatedUser = Depends(require_user)) -> BalanceResponse:
        return await service.get_balance()

    @app.post("/api/v1/exness/orders/buy", response_model=OrderExecutionResponse, tags=["Exness"])
    async def buy_order(
        body: OrderRequest,
        _user: AuthenticatedUser = Depends(require_user),
    ) -> OrderExecutionResponse:
        return await service.place_market_order(
            side="buy",
            instrument=body.instrument,
            volume=body.volume,
            stop_loss_price=body.stop_loss_price,
            take_profit_price=body.take_profit_price,
            comment=body.comment,
            idempotency_key=body.idempotency_key,
        )

    @app.post("/api/v1/exness/orders/sell", response_model=OrderExecutionResponse, tags=["Exness"])
    async def sell_order(
        body: OrderRequest,
        _user: AuthenticatedUser = Depends(require_user),
    ) -> OrderExecutionResponse:
        return await service.place_market_order(
            side="sell",
            instrument=body.instrument,
            volume=body.volume,
            stop_loss_price=body.stop_loss_price,
            take_profit_price=body.take_profit_price,
            comment=body.comment,
            idempotency_key=body.idempotency_key,
        )

    @app.post(
        "/api/v1/exness/positions/{position_id}/close",
        response_model=OrderExecutionResponse,
        tags=["Exness"],
    )
    async def close_position(
        position_id: str,
        body: ClosePositionRequest | None = None,
        _user: AuthenticatedUser = Depends(require_user),
    ) -> OrderExecutionResponse:
        payload = body or ClosePositionRequest()
        return await service.close_position(
            position_id=position_id,
            volume=payload.volume,
            idempotency_key=payload.idempotency_key,
        )

    @app.get("/api/v1/exness/deals", response_model=DealsResponse, tags=["Exness"])
    async def deals_history(
        limit: int = Query(default=50, ge=1, le=200),
        _user: AuthenticatedUser = Depends(require_user),
    ) -> DealsResponse:
        items = await service.get_deals(limit=limit)
        return DealsResponse(items=items, count=len(items))

    @app.get("/api/v1/exness/diagnostics", response_model=DiagnosticsResponse, tags=["Exness"])
    async def diagnostics(_user: AuthenticatedUser = Depends(require_user)) -> DiagnosticsResponse:
        return await service.run_diagnostics()

    return app


app = create_app()
