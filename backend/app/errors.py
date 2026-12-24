"""Official Exness Trader API v1.0.2 & Host Discovery v1.0.0 error catalog."""

from __future__ import annotations

from dataclasses import dataclass

from app.security import scrub_secrets

_ERROR_MESSAGES: dict[str, str] = {
    "AUTH_INVALID_API_KEY": (
        "API key invalid, expired, revoked, account not linked, or server egress IP not in Exness IP whitelist."
    ),
    "AUTH_INVALID_SIGNATURE": (
        "Ed25519 signature rejected. Verify EXNESS_SECRET_HEX matches the API key and server clock is synced."
    ),
    "AUTH_PERMISSION_DENIED": "API key lacks Trading permission for this operation.",
    "ACCOUNT_NOT_FOUND": "Trading account not found or not linked to this API key.",
    "ACCOUNT_DISABLED": "Trading account is disabled.",
    "ACCOUNT_CLOSE_ONLY": "Account is in close-only mode (new positions blocked).",
    "REQUEST_INVALID": "Request rejected as invalid by Exness.",
    "REQUEST_INVALID_PARAMETERS": "Invalid request parameters or mismatched EXN-* signature headers.",
    "REQUEST_INVALID_PRICE": "Invalid price supplied for this instrument.",
    "REQUEST_POSITION_NOT_FOUND": "Position not found or already closed.",
    "REQUEST_OPERATION_NOT_FOUND": "Operation status expired or not found.",
    "REQUEST_RATE_LIMIT": "Exness rate limit reached. Backing off automatically.",
    "SYSTEM_RATE_LIMIT": "Exness system rate limit reached. Retry shortly.",
    "MARKET_INSTRUMENT_NOT_FOUND": "Instrument symbol is not available on this Exness account.",
    "MARKET_TRADE_DISABLED": "Trading is currently disabled for this instrument.",
    "MARKET_CLOSE_ONLY": "Market is currently close-only for this instrument.",
    "MARKET_SESSION_CLOSED": "Market session is closed for this instrument.",
    "MARKET_NO_QUOTES": "No live quotes available for this instrument right now.",
    "TRADING_RULE_VOLUME_TOO_SMALL": "Order volume is below the instrument minimum.",
    "TRADING_RULE_VOLUME_TOO_LARGE": "Order volume exceeds the instrument maximum.",
    "TRADING_RULE_INVALID_VOLUME": "Order volume is invalid for this instrument.",
    "TRADING_RULE_INVALID_VOLUME_STEP": "Order volume does not match the instrument step size.",
    "TRADING_RULE_MARGIN_LEVEL_TOO_LOW": "Insufficient margin to open this position.",
    "TRADING_RULE_OPERATION_RESTRICTED": "Operation restricted by trading rules.",
    "EXECUTION_REQUOTE": "Broker returned a requote; order was not filled.",
    "EXECUTION_REJECTED": "Order rejected by Exness execution server.",
    "SYSTEM_TEMPORARY_UNAVAILABLE": "Exness API temporarily unavailable. Retry shortly.",
    "SYSTEM_INTERNAL_ERROR": "Exness internal error occurred.",
}


def describe_exness_error(
    http_status: int,
    code: int = 0,
    error_name: str = "",
    detail: str = "",
) -> str:
    upper = error_name.strip().upper()
    base = _ERROR_MESSAGES.get(upper)
    if not base:
        if http_status == 401:
            base = "Authentication failed (HTTP 401). Check EXNESS_API_KEY, EXNESS_SECRET_HEX, and IP whitelist."
        elif http_status == 403:
            base = "Permission denied (HTTP 403). Check API key scope."
        elif http_status == 404:
            base = "Resource or account not found (HTTP 404)."
        elif http_status == 429:
            base = "Rate limit exceeded (HTTP 429). Retry shortly."
        elif 500 <= http_status <= 599:
            base = f"Exness server error (HTTP {http_status})."
        elif upper:
            base = upper
        elif detail:
            base = detail
        else:
            base = f"Exness request failed (HTTP {http_status})."

    prefix = ""
    if code > 0 and upper:
        prefix = f"[{code} {upper}] "
    elif upper:
        prefix = f"[{upper}] "

    extra = f" ({detail})" if detail and detail.lower() not in base.lower() else ""
    return scrub_secrets(f"{prefix}{base}{extra}")


@dataclass
class ExnessUpstreamError(Exception):
    http_status: int
    error_code: int = 0
    error_name: str = ""
    description: str = ""
    retry_after_seconds: int = 0

    @property
    def user_message(self) -> str:
        return describe_exness_error(
            http_status=self.http_status,
            code=self.error_code,
            error_name=self.error_name,
            detail=self.description,
        )

    def __str__(self) -> str:
        return self.user_message
