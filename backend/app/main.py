"""Side Candle Exness FastAPI Backend — Native JWT Auth (Argon2id) + Exness Trader API v1.0.2."""

from __future__ import annotations

import asyncio
import json
import logging
import time
from contextlib import asynccontextmanager

from fastapi import Depends, FastAPI, HTTPException, Query, Request, WebSocket, WebSocketDisconnect, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from app.auth import (
    AuthRateLimiter,
    authenticate_firebase_user,
    authenticate_user,
    make_auth_dependency,
    register_user,
    revoke_refresh_token,
    rotate_refresh_token,
    verify_access_token,
)
from app.config import Settings, load_settings
from app.database import Database
from app.errors import ExnessUpstreamError
from app.exness_service import ExnessApiService
from app.firebase_auth import FirebaseTokenVerifier
from app.models import (
    AuthenticatedUser,
    AuthTokenResponse,
    BalanceResponse,
    ClosePositionRequest,
    ConnectionStatusResponse,
    DealsResponse,
    DiagnosticsResponse,
    FirebaseLoginRequest,
    HealthResponse,
    LoginRequest,
    LogoutRequest,
    MessageResponse,
    ModifyPositionRequest,
    OrderExecutionResponse,
    OrderRequest,
    QuotesResponse,
    RefreshTokenRequest,
    RegisterRequest,
    RootResponse,
    UserProfileResponse,
)
from app.security import scrub_secrets


def _client_ip(request: Request) -> str:
    forwarded = request.headers.get("x-forwarded-for", "").strip()
    if forwarded:
        return forwarded.split(",")[0].strip()
    return request.client.host if request.client else "unknown"


def create_app(
    settings: Settings | None = None,
    exness_service: ExnessApiService | None = None,
    database: Database | None = None,
    firebase_verifier: FirebaseTokenVerifier | None = None,
) -> FastAPI:
    active_settings = settings or load_settings()
    logging.basicConfig(level=getattr(logging, active_settings.log_level, logging.INFO))

    db_wrapper = database or Database(active_settings.database_url)
    db_wrapper.init_db()
    service = exness_service or ExnessApiService(active_settings)
    verifier = firebase_verifier or FirebaseTokenVerifier()
    rate_limiter = AuthRateLimiter(max_requests=25, window_seconds=60)

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        db_wrapper.init_db()
        yield
        await service.aclose()
        if database is None:
            db_wrapper.dispose()

    app = FastAPI(
        title="Side Candle Exness API Gateway",
        version="2.0.0",
        description="Native JWT + Argon2id authenticated server-side Ed25519 Exness Trader API v1.0.2 gateway.",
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

    require_user = make_auth_dependency(lambda: active_settings, lambda: db_wrapper)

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

    # ── Public Root & Health Check (accessible without authentication) ───────
    @app.get("/", response_model=RootResponse, tags=["System"])
    async def root() -> RootResponse:
        return RootResponse(
            status="ok",
            service="Side Candle FastAPI",
            version="2.0.0",
            health_url="/health",
        )

    @app.get("/health", response_model=HealthResponse, tags=["System"])
    async def health() -> JSONResponse:
        db_ok = db_wrapper.ping()
        payload = HealthResponse(
            status="ok" if db_ok else "degraded",
            service="Side Candle FastAPI",
            database="connected" if db_ok else "disconnected",
            database_ok=db_ok,
            auth_mode="firebase_jwt" if active_settings.firebase_project_id else "jwt",
            exness_configured=active_settings.is_exness_configured,
            account_id_masked=active_settings.masked_account_id(),
            version="2.0.0",
        )
        return JSONResponse(
            status_code=status.HTTP_200_OK if db_ok else status.HTTP_503_SERVICE_UNAVAILABLE,
            content=payload.model_dump(),
        )

    # ── Firebase Google Sign-In Token Exchange & Rotating JWT Routes ────────
    @app.post("/api/v1/auth/firebase", response_model=AuthTokenResponse, tags=["Auth"])
    async def auth_firebase(body: FirebaseLoginRequest, request: Request) -> AuthTokenResponse:
        rate_limiter.check(f"firebase:{_client_ip(request)}")
        identity = await asyncio.to_thread(
            verifier.verify_id_token,
            body.id_token,
            active_settings.firebase_project_id,
        )
        with db_wrapper.session() as db:
            return authenticate_firebase_user(
                email_raw=identity.email,
                full_name_raw=identity.full_name,
                settings=active_settings,
                db=db,
            )

    @app.post(
        "/api/v1/auth/register",
        response_model=AuthTokenResponse,
        status_code=status.HTTP_201_CREATED,
        tags=["Auth"],
    )
    async def auth_register(body: RegisterRequest, request: Request) -> AuthTokenResponse:
        rate_limiter.check(f"register:{_client_ip(request)}")
        with db_wrapper.session() as db:
            return register_user(body.email, body.password, body.full_name, active_settings, db)

    @app.post("/api/v1/auth/login", response_model=AuthTokenResponse, tags=["Auth"])
    async def auth_login(body: LoginRequest, request: Request) -> AuthTokenResponse:
        rate_limiter.check(f"login:{_client_ip(request)}")
        with db_wrapper.session() as db:
            return authenticate_user(body.email, body.password, active_settings, db)

    @app.post("/api/v1/auth/refresh", response_model=AuthTokenResponse, tags=["Auth"])
    async def auth_refresh(body: RefreshTokenRequest, request: Request) -> AuthTokenResponse:
        rate_limiter.check(f"refresh:{_client_ip(request)}")
        with db_wrapper.session() as db:
            return rotate_refresh_token(body.refresh_token, active_settings, db)

    @app.post("/api/v1/auth/logout", response_model=MessageResponse, tags=["Auth"])
    async def auth_logout(
        body: LogoutRequest | None = None,
        user: AuthenticatedUser = Depends(require_user),
    ) -> MessageResponse:
        payload = body or LogoutRequest()
        with db_wrapper.session() as db:
            revoke_refresh_token(
                raw_refresh_token=payload.refresh_token,
                user_id=user.uid,
                db=db,
                logout_all=payload.logout_all_devices,
            )
        return MessageResponse(ok=True, message="Signed out and refresh token revoked.")

    @app.get("/api/v1/auth/me", response_model=UserProfileResponse, tags=["Auth"])
    async def auth_me(user: AuthenticatedUser = Depends(require_user)) -> UserProfileResponse:
        return UserProfileResponse(id=user.uid, email=user.email, full_name=user.full_name)

    # ── Protected Exness API Routes (strictly require JWT access token) ─────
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

    @app.patch(
        "/api/v1/exness/positions/{position_id}",
        response_model=OrderExecutionResponse,
        tags=["Exness"],
    )
    async def modify_position(
        position_id: str,
        body: ModifyPositionRequest,
        _user: AuthenticatedUser = Depends(require_user),
    ) -> OrderExecutionResponse:
        return await service.modify_position_sl_tp(
            position_id=position_id,
            stop_loss_price=body.stop_loss_price,
            take_profit_price=body.take_profit_price,
            idempotency_key=body.idempotency_key,
        )

    @app.get("/api/v1/exness/quotes", response_model=QuotesResponse, tags=["Exness"])
    async def market_quotes(
        instruments: str = Query(..., min_length=1, max_length=500),
        _user: AuthenticatedUser = Depends(require_user),
    ) -> QuotesResponse:
        import time as _time

        requested = [part.strip() for part in instruments.split(",") if part.strip()]
        items = await service.get_quotes(requested)
        return QuotesResponse(items=items, count=len(items), synced_at_ms=int(_time.time() * 1000))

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

    # Shared short-TTL quote cache prevents hammering Exness when multiple WS clients subscribe.
    quote_cache: dict[tuple[str, ...], tuple[float, list[dict[str, object]]]] = {}
    quote_cache_locks: dict[tuple[str, ...], asyncio.Lock] = {}

    async def fetch_quotes_cached(active_syms: list[str]) -> list[dict[str, object]]:
        cache_key = tuple(sorted(s.upper() for s in active_syms))
        cached = quote_cache.get(cache_key)
        now_mono = time.monotonic()
        if cached is not None and (now_mono - cached[0]) < 0.09:
            return cached[1]
        lock = quote_cache_locks.get(cache_key)
        if lock is None:
            lock = asyncio.Lock()
            quote_cache_locks[cache_key] = lock
        async with lock:
            cached = quote_cache.get(cache_key)
            now_mono = time.monotonic()
            if cached is not None and (now_mono - cached[0]) < 0.09:
                return cached[1]
            raw_quotes = await service.get_quotes(active_syms)
            server_ts_ms = int(time.time() * 1000)
            serialized: list[dict[str, object]] = [
                {
                    "instrument": q.instrument,
                    "bid": q.bid,
                    "ask": q.ask,
                    "spread_points": q.spread_points,
                    "timestamp_ms": q.timestamp_ms,
                    "server_ts_ms": server_ts_ms,
                }
                for q in raw_quotes
            ]
            quote_cache[cache_key] = (time.monotonic(), serialized)
            return serialized

    @app.websocket("/api/v1/exness/ws/quotes")
    async def ws_market_quotes(websocket: WebSocket) -> None:
        await websocket.accept()
        # Authenticate via initial JSON frame so JWTs never appear in URL query logs.
        try:
            raw_auth = await asyncio.wait_for(websocket.receive_text(), timeout=8.0)
            auth_payload = json.loads(raw_auth)
        except (asyncio.TimeoutError, WebSocketDisconnect, ValueError):
            await websocket.close(code=4401, reason="Authentication frame required")
            return

        token = str(auth_payload.get("token") or "").strip() if auth_payload.get("type") == "auth" else ""
        if not token:
            await websocket.close(code=4401, reason="Missing access token")
            return

        db = db_wrapper.session()
        try:
            user = verify_access_token(token, active_settings, db)
        except HTTPException:
            await websocket.close(code=4401, reason="Invalid or expired access token")
            return
        finally:
            db.close()

        await websocket.send_json({"type": "ready", "user_id": user.uid, "interval_ms": 120})

        subscribed: list[str] = []
        last_sent: dict[str, tuple[str, str]] = {}
        stop_event = asyncio.Event()

        async def reader_loop() -> None:
            nonlocal subscribed
            try:
                while not stop_event.is_set():
                    raw_msg = await websocket.receive_text()
                    try:
                        msg = json.loads(raw_msg)
                    except ValueError:
                        continue
                    msg_type = msg.get("type")
                    if msg_type == "subscribe":
                        items = msg.get("instruments") or []
                        if isinstance(items, list):
                            cleaned = [
                                str(sym).strip()
                                for sym in items
                                if isinstance(sym, str) and sym.strip()
                            ]
                            subscribed = list(dict.fromkeys(cleaned))[:25]
                            last_sent.clear()
                    elif msg_type == "unsubscribe":
                        items = msg.get("instruments") or []
                        if isinstance(items, list):
                            remove_set = {str(sym).strip().upper() for sym in items if isinstance(sym, str)}
                            subscribed = [s for s in subscribed if s.upper() not in remove_set]
                            for sym in list(last_sent.keys()):
                                if sym.upper() in remove_set:
                                    last_sent.pop(sym, None)
                    elif msg_type == "ping":
                        await websocket.send_json({"type": "pong", "ts_ms": int(time.time() * 1000)})
            except WebSocketDisconnect:
                stop_event.set()
            except Exception:
                stop_event.set()

        async def stream_loop() -> None:
            target_interval_s = 0.12
            try:
                while not stop_event.is_set():
                    active_syms = list(subscribed)
                    if not active_syms:
                        await asyncio.sleep(0.10)
                        continue
                    cycle_start = time.monotonic()
                    try:
                        quotes = await fetch_quotes_cached(active_syms)
                    except Exception:
                        await asyncio.sleep(0.35)
                        continue

                    changed: list[dict[str, object]] = []
                    for q in quotes:
                        key = str(q["instrument"]).upper()
                        pair = (str(q["bid"]), str(q["ask"]))
                        if last_sent.get(key) != pair:
                            last_sent[key] = pair
                            changed.append(q)
                    if changed:
                        await websocket.send_json({
                            "type": "quotes",
                            "quotes": changed,
                            "server_ts_ms": int(time.time() * 1000),
                        })
                    elapsed = time.monotonic() - cycle_start
                    await asyncio.sleep(max(0.03, target_interval_s - elapsed))
            except WebSocketDisconnect:
                stop_event.set()
            except Exception:
                stop_event.set()

        reader_task = asyncio.create_task(reader_loop())
        stream_task = asyncio.create_task(stream_loop())
        try:
            await stop_event.wait()
        finally:
            stop_event.set()
            reader_task.cancel()
            stream_task.cancel()
            await asyncio.gather(reader_task, stream_task, return_exceptions=True)

    return app


app = create_app()
