"""Pure-stdlib safety gates, config validation, and secret scrubbing."""

from __future__ import annotations

import hmac
import re
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional, Tuple

ALLOWED_SIDES = frozenset({"BUY", "SELL"})

# Strict redaction rules so passwords, OTPs, cookies, tokens, or auth headers never hit logs/DB.
_SECRET_KEY_PATTERN = re.compile(
    r"(password|passwd|pwd|otp|2fa|totp|cookie|set-cookie|authorization|auth_token|"
    r"api_key|apikey|secret|private_key|session_id|csrf|bearer|pairing_token)",
    re.IGNORECASE,
)

_SECRET_VALUE_PATTERNS = [
    re.compile(r"(?i)(bearer\s+)[A-Za-z0-9\-._~+/]+=*"),
    re.compile(r"(?i)(exnsk-[A-Za-z0-9\-_]+)"),
    re.compile(r"(?i)((?:password|passwd|otp|cookie|secret|api[_-]?key|authorization)\s*[:=]\s*)[^\s,;\"']+"),
]


def scrub_text(text: Optional[str]) -> str:
    """Remove accidental sensitive tokens from log or status text."""
    if not text:
        return ""
    cleaned = str(text)
    cleaned = _SECRET_VALUE_PATTERNS[0].sub(r"\1[REDACTED]", cleaned)
    cleaned = _SECRET_VALUE_PATTERNS[1].sub("[REDACTED_KEY]", cleaned)
    cleaned = _SECRET_VALUE_PATTERNS[2].sub(r"\1[REDACTED]", cleaned)
    return cleaned


def scrub_dict(payload: Dict[str, Any]) -> Dict[str, Any]:
    """Return a copy of payload with sensitive keys removed/redacted."""
    out: Dict[str, Any] = {}
    for k, v in payload.items():
        if _SECRET_KEY_PATTERN.search(str(k)):
            out[k] = "[REDACTED]"
        elif isinstance(v, dict):
            out[k] = scrub_dict(v)
        elif isinstance(v, str):
            out[k] = scrub_text(v)
        else:
            out[k] = v
    return out


def verify_pairing_token(expected: str, provided: str) -> bool:
    """Constant-time comparison for local HTTP/WebSocket pairing token."""
    exp = (expected or "").strip()
    prov = (provided or "").strip()
    if not exp or not prov:
        return False
    return hmac.compare_digest(exp, prov)


@dataclass
class RunnerConfig:
    exness_login_url: str = "https://www.exness.com"
    host: str = "0.0.0.0"
    port: int = 8787
    pairing_token: str = ""
    firestore_database_id: str = ""
    firestore_user_uid: str = ""
    default_lot_size: float = 0.01
    min_lot_size: float = 0.01
    max_lot_size: float = 0.50
    max_trades_per_day: int = 10
    max_loss_per_day_usd: float = 100.0
    allowed_symbols: List[str] = field(default_factory=lambda: ["XAUUSD", "EURUSD", "GBPUSD", "USDJPY", "BTCUSD"])
    default_stop_loss_distance: float = 0.0
    default_take_profit_distance: float = 0.0
    one_open_position_per_symbol: bool = True
    confirmation_timeout_seconds: int = 12
    sqlite_path: str = "data/runner_audit.db"

    @classmethod
    def from_dict(cls, data: Dict[str, Any]) -> "RunnerConfig":
        allowed = [str(s).strip().upper() for s in data.get("allowed_symbols", ["XAUUSD", "EURUSD"]) if str(s).strip()]
        raw_host = str(data.get("host", "0.0.0.0")).strip()
        host = raw_host if raw_host in {"127.0.0.1", "0.0.0.0", "localhost"} else "127.0.0.1"
        return cls(
            exness_login_url=str(data.get("exness_login_url", "https://www.exness.com")).strip(),
            host=host,
            port=int(data.get("port", 8787)),
            pairing_token=str(data.get("pairing_token", "")).strip(),
            firestore_database_id=str(data.get("firestore_database_id", "")).strip(),
            firestore_user_uid=str(data.get("firestore_user_uid", "")).strip(),
            default_lot_size=float(data.get("default_lot_size", 0.01)),
            min_lot_size=float(data.get("min_lot_size", 0.01)),
            max_lot_size=float(data.get("max_lot_size", 0.50)),
            max_trades_per_day=int(data.get("max_trades_per_day", 10)),
            max_loss_per_day_usd=float(data.get("max_loss_per_day_usd", 100.0)),
            allowed_symbols=allowed,
            default_stop_loss_distance=float(data.get("default_stop_loss_distance", 0.0)),
            default_take_profit_distance=float(data.get("default_take_profit_distance", 0.0)),
            one_open_position_per_symbol=bool(data.get("one_open_position_per_symbol", True)),
            confirmation_timeout_seconds=max(3, min(60, int(data.get("confirmation_timeout_seconds", 12)))),
            sqlite_path=str(data.get("sqlite_path", "data/runner_audit.db")),
        )

    def to_safe_dict(self) -> Dict[str, Any]:
        return {
            "exness_login_url": self.exness_login_url,
            "host": self.host,
            "port": self.port,
            "pairing_token": self.pairing_token,
            "firestore_database_id": self.firestore_database_id,
            "firestore_user_uid": self.firestore_user_uid,
            "default_lot_size": self.default_lot_size,
            "min_lot_size": self.min_lot_size,
            "max_lot_size": self.max_lot_size,
            "max_trades_per_day": self.max_trades_per_day,
            "max_loss_per_day_usd": self.max_loss_per_day_usd,
            "allowed_symbols": list(self.allowed_symbols),
            "default_stop_loss_distance": self.default_stop_loss_distance,
            "default_take_profit_distance": self.default_take_profit_distance,
            "one_open_position_per_symbol": self.one_open_position_per_symbol,
            "confirmation_timeout_seconds": self.confirmation_timeout_seconds,
            "sqlite_path": self.sqlite_path,
        }


@dataclass
class SelectorConfig:
    selectors: Dict[str, str]
    required_for_verify: List[str] = field(default_factory=lambda: ["demo_badge", "real_badge"])
    required_for_trade: List[str] = field(
        default_factory=lambda: [
            "symbol_search",
            "buy_button",
            "sell_button",
            "lot_input",
            "confirm_button",
            "open_positions_rows",
            "confirmation_toast",
        ]
    )

    @classmethod
    def from_dict(cls, data: Dict[str, Any]) -> "SelectorConfig":
        raw_sel = data.get("selectors", {})
        cleaned = {str(k): str(v).strip() for k, v in raw_sel.items()}
        return cls(
            selectors=cleaned,
            required_for_verify=list(data.get("required_for_verify", ["demo_badge", "real_badge"])),
            required_for_trade=list(
                data.get(
                    "required_for_trade",
                    [
                        "symbol_search",
                        "buy_button",
                        "sell_button",
                        "lot_input",
                        "confirm_button",
                        "open_positions_rows",
                        "confirmation_toast",
                    ],
                )
            ),
        )

    def missing_for_verify(self) -> List[str]:
        return [k for k in self.required_for_verify if not self.selectors.get(k, "").strip()]

    def missing_for_trade(self) -> List[str]:
        return [k for k in self.required_for_trade if not self.selectors.get(k, "").strip()]

    def get(self, key: str) -> str:
        return self.selectors.get(key, "").strip()


@dataclass
class SignalInput:
    signal_id: str
    strategy_name: str
    symbol: str
    side: str
    candle_timestamp_ms: int
    lot_size: float
    stop_loss_price: Optional[float] = None
    take_profit_price: Optional[float] = None
    reference_price: Optional[float] = None
    source: str = "SIDE_CANDLE_ANDROID"


@dataclass
class SafetyDecision:
    allowed: bool
    reason: str
    gate: str = "OK"
    resolved_lot_size: float = 0.0


def validate_sl_tp_direction(
    side: str,
    reference_price: Optional[float],
    sl_price: Optional[float],
    tp_price: Optional[float],
) -> Tuple[bool, str]:
    """Validate optional SL/TP direction relative to reference price when provided."""
    if reference_price is None or reference_price <= 0:
        if sl_price is not None and sl_price < 0:
            return False, "Stop Loss price cannot be negative."
        if tp_price is not None and tp_price < 0:
            return False, "Take Profit price cannot be negative."
        return True, "OK"

    if side == "BUY":
        if sl_price is not None and sl_price > 0 and sl_price >= reference_price:
            return False, f"BUY Stop Loss ({sl_price}) must be below entry reference ({reference_price})."
        if tp_price is not None and tp_price > 0 and tp_price <= reference_price:
            return False, f"BUY Take Profit ({tp_price}) must be above entry reference ({reference_price})."
    elif side == "SELL":
        if sl_price is not None and sl_price > 0 and sl_price <= reference_price:
            return False, f"SELL Stop Loss ({sl_price}) must be above entry reference ({reference_price})."
        if tp_price is not None and tp_price > 0 and tp_price >= reference_price:
            return False, f"SELL Take Profit ({tp_price}) must be below entry reference ({reference_price})."
    return True, "OK"


def evaluate_pre_order_gates(
    *,
    auto_trading_enabled: bool,
    stop_requested: bool,
    session_alive: bool,
    account_mode: str,
    captcha_or_modal_visible: bool,
    selector_config: SelectorConfig,
    runner_config: RunnerConfig,
    signal: SignalInput,
    already_processed_signal_ids: set[str],
    open_symbols: set[str],
    daily_trade_count: int,
    daily_realized_loss_usd: float,
) -> SafetyDecision:
    """Evaluate all fail-closed safety gates BEFORE touching the order ticket."""
    # Gate 1: Explicit auto-trading + non-stopped state
    if stop_requested or not auto_trading_enabled:
        return SafetyDecision(False, "Auto trading is paused/stopped.", gate="STOP_GATE")

    # Gate 2: Session alive & no CAPTCHA/modal challenge
    if not session_alive:
        return SafetyDecision(False, "Exness browser session is not active or logged out.", gate="SESSION_GATE")
    if captcha_or_modal_visible:
        return SafetyDecision(False, "Challenge/CAPTCHA or blocking modal detected on terminal.", gate="MODAL_GATE")

    # Gate 3: Strict confirmed DEMO mode (never REAL, never UNKNOWN)
    if account_mode != "DEMO":
        return SafetyDecision(
            False,
            f"Account mode is '{account_mode}' (strictly requires confirmed 'DEMO'). Auto trading blocked.",
            gate="DEMO_GATE",
        )

    # Gate 4: Selectors completeness (never guess/blind-click)
    missing_verify = selector_config.missing_for_verify()
    missing_trade = selector_config.missing_for_trade()
    missing_all = missing_verify + missing_trade
    if missing_all:
        return SafetyDecision(
            False,
            f"Missing unconfigured selectors in selectors.config.json: {', '.join(missing_all)}.",
            gate="SELECTOR_GATE",
        )

    # Gate 5: Signal schema, allowlist, lot bounds, SL/TP validation
    if not signal.signal_id or not signal.signal_id.strip():
        return SafetyDecision(False, "Signal ID is missing.", gate="SCHEMA_GATE")
    norm_side = signal.side.strip().upper()
    if norm_side not in ALLOWED_SIDES:
        return SafetyDecision(False, f"Invalid signal side '{signal.side}' (must be BUY or SELL).", gate="SCHEMA_GATE")
    norm_symbol = signal.symbol.strip().upper()
    allowed_set = {s.upper() for s in runner_config.allowed_symbols}
    if norm_symbol not in allowed_set:
        return SafetyDecision(False, f"Symbol '{norm_symbol}' is not in allowed_symbols.", gate="SYMBOL_GATE")

    lot = signal.lot_size if signal.lot_size > 0 else runner_config.default_lot_size
    if lot < runner_config.min_lot_size or lot > runner_config.max_lot_size:
        return SafetyDecision(
            False,
            f"Lot size {lot:.2f} outside configured bounds [{runner_config.min_lot_size:.2f}, {runner_config.max_lot_size:.2f}].",
            gate="LOT_GATE",
        )

    sl_tp_ok, sl_tp_msg = validate_sl_tp_direction(
        norm_side, signal.reference_price, signal.stop_loss_price, signal.take_profit_price
    )
    if not sl_tp_ok:
        return SafetyDecision(False, sl_tp_msg, gate="SLTP_GATE")

    # Gate 6: Deduplication, one-open-per-symbol, daily trade & loss limits
    if signal.signal_id in already_processed_signal_ids:
        return SafetyDecision(False, f"Duplicate signal_id '{signal.signal_id}' already processed.", gate="DEDUP_GATE")

    if runner_config.one_open_position_per_symbol and norm_symbol in {s.upper() for s in open_symbols}:
        return SafetyDecision(
            False,
            f"Open position already exists for {norm_symbol} (one_open_position_per_symbol=true).",
            gate="OPEN_POS_GATE",
        )

    if daily_trade_count >= runner_config.max_trades_per_day:
        return SafetyDecision(
            False,
            f"Daily trade limit reached ({daily_trade_count}/{runner_config.max_trades_per_day}).",
            gate="DAILY_TRADES_GATE",
        )

    if runner_config.max_loss_per_day_usd > 0 and daily_realized_loss_usd >= runner_config.max_loss_per_day_usd:
        return SafetyDecision(
            False,
            f"Daily loss cap reached (${daily_realized_loss_usd:.2f}/${runner_config.max_loss_per_day_usd:.2f}).",
            gate="DAILY_LOSS_GATE",
        )

    return SafetyDecision(True, "All 6 safety gates passed (DEMO confirmed).", gate="OK", resolved_lot_size=round(lot, 2))
