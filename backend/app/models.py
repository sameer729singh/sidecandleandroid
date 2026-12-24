"""Pydantic request and response models for Side Candle Exness FastAPI backend."""

from __future__ import annotations

from pydantic import BaseModel, Field


class AuthenticatedUser(BaseModel):
    uid: str
    email: str = ""
    full_name: str = ""


class RegisterRequest(BaseModel):
    email: str = Field(..., min_length=5, max_length=255)
    password: str = Field(..., min_length=8, max_length=128)
    full_name: str = Field(default="", max_length=120)


class LoginRequest(BaseModel):
    email: str = Field(..., min_length=5, max_length=255)
    password: str = Field(..., min_length=1, max_length=128)


class FirebaseLoginRequest(BaseModel):
    id_token: str = Field(..., min_length=50, max_length=8192)


class RefreshTokenRequest(BaseModel):
    refresh_token: str = Field(..., min_length=20, max_length=2048)


class LogoutRequest(BaseModel):
    refresh_token: str | None = Field(default=None, max_length=2048)
    logout_all_devices: bool = False


class UserProfileResponse(BaseModel):
    id: str
    email: str
    full_name: str = ""


class AuthTokenResponse(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in_seconds: int
    refresh_expires_in_seconds: int
    user: UserProfileResponse


class RootResponse(BaseModel):
    status: str = "ok"
    service: str = "Side Candle FastAPI"
    version: str = "2.0.0"
    health_url: str = "/health"


class HealthResponse(BaseModel):
    status: str
    service: str = "Side Candle FastAPI"
    database: str
    database_ok: bool
    auth_mode: str = "jwt"
    exness_configured: bool
    account_id_masked: str = ""
    version: str = "2.0.0"


class MessageResponse(BaseModel):
    ok: bool = True
    message: str


class AccountInfoDto(BaseModel):
    account_id: str
    account_name: str = ""
    create_date: str = ""
    currency: str = ""
    leverage: str = ""
    margin_call_level: str = ""
    stopout_level: str = ""
    trade_mode: str = "unknown"
    account_status: str = "unknown"
    execution_mode: str = "unknown"
    can_trade: bool = False


class PositionDto(BaseModel):
    position_id: str
    instrument: str
    direction: str
    volume: str
    initial_volume: str = ""
    open_price: str = ""
    current_price: str = ""
    stop_loss_price: str = ""
    take_profit_price: str = ""
    profit: str = "0.00"
    state: str = "open"
    create_time: str = ""
    comment: str = ""


class OrderDto(BaseModel):
    order_id: str
    instrument: str = ""
    order_type: str = ""
    side: str = ""
    volume: str = ""
    price: str = ""
    state: str = ""
    create_time: str = ""


class DealDto(BaseModel):
    deal_id: str
    order_id: str = ""
    position_id: str = ""
    instrument: str = ""
    side: str = ""
    volume: str = ""
    price: str = ""
    profit: str = "0.00"
    time: str = ""
    comment: str = ""


class BalanceResponse(BaseModel):
    connected: bool
    account_id: str = ""
    currency: str = ""
    leverage: str = ""
    balance: str = "0.00"
    equity: str = "0.00"
    used_margin: str = "0.00"
    free_margin: str = "0.00"
    unrealized_pnl: str = "0.00"
    open_positions: list[PositionDto] = Field(default_factory=list)
    active_orders: list[OrderDto] = Field(default_factory=list)
    synced_at_ms: int = 0


class QuoteDto(BaseModel):
    instrument: str
    bid: str
    ask: str
    spread_points: str = "0"
    timestamp_ms: int = 0


class QuotesResponse(BaseModel):
    items: list[QuoteDto] = Field(default_factory=list)
    count: int = 0
    synced_at_ms: int = 0


class ConnectionStatusResponse(BaseModel):
    connected: bool
    configured: bool
    exness_authenticated: bool
    account_id: str = ""
    masked_api_key: str = "not_set"
    gateway_host: str = ""
    access_point_host: str = ""
    account_info: AccountInfoDto | None = None
    balance: BalanceResponse | None = None
    instruments_count: int = 0
    available_instruments: list[str] = Field(default_factory=list)
    latency_ms: int = 0
    last_verified_at_ms: int = 0
    error_code: str = ""
    message: str = ""


class OrderRequest(BaseModel):
    instrument: str = Field(..., min_length=1, max_length=32)
    volume: float = Field(..., gt=0.0, le=1000.0)
    stop_loss_price: float | None = Field(default=None, gt=0.0)
    take_profit_price: float | None = Field(default=None, gt=0.0)
    comment: str = Field(default="SideCandle", max_length=31)
    idempotency_key: str | None = Field(default=None, max_length=128)


class ClosePositionRequest(BaseModel):
    volume: float | None = Field(default=None, gt=0.0, le=1000.0)
    idempotency_key: str | None = Field(default=None, max_length=128)


class ModifyPositionRequest(BaseModel):
    stop_loss_price: float | None = Field(default=None, ge=0.0)
    take_profit_price: float | None = Field(default=None, ge=0.0)
    idempotency_key: str | None = Field(default=None, max_length=128)


class OrderExecutionResponse(BaseModel):
    ok: bool
    status: str  # confirmed, pending, rejected, failed
    operation_id: str = ""
    position_id: str = ""
    idempotency_key: str = ""
    instrument: str = ""
    side: str = ""
    volume: str = ""
    error_code: str = ""
    message: str = ""
    balance: BalanceResponse | None = None


class DiagnosticsResponse(BaseModel):
    ok: bool
    config_present: bool
    account_id_valid: bool
    key_pair_valid: bool
    host_discovery_ok: bool
    exness_auth_ok: bool
    can_trade: bool
    gateway_host: str = ""
    access_point_host: str = ""
    account_status: str = ""
    trade_mode: str = ""
    execution_mode: str = ""
    instruments_count: int = 0
    latency_ms: int = 0
    last_error_code: str = ""
    checks: list[dict[str, object]] = Field(default_factory=list)
    message: str = ""


class DealsResponse(BaseModel):
    items: list[DealDto] = Field(default_factory=list)
    count: int = 0
