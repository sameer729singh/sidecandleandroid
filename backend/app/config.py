"""Server-side configuration loaded strictly from environment variables / Secret Manager."""

from __future__ import annotations

import os
from dataclasses import dataclass, field


def _split_csv(raw: str) -> frozenset[str]:
    return frozenset(part.strip() for part in raw.split(",") if part.strip())


def _split_csv_lower(raw: str) -> frozenset[str]:
    return frozenset(part.strip().lower() for part in raw.split(",") if part.strip())


@dataclass(frozen=True)
class Settings:
    # Official Exness credentials — MUST come from server environment / Secret Manager ONLY
    exness_api_key: str = field(default_factory=lambda: os.getenv("EXNESS_API_KEY", "").strip())
    exness_secret_hex: str = field(default_factory=lambda: os.getenv("EXNESS_SECRET_HEX", "").strip().lower())
    exness_account_id: str = field(default_factory=lambda: os.getenv("EXNESS_ACCOUNT_ID", "").strip())

    # Official Exness Host Discovery DNS hostnames
    exness_primary_gateway: str = field(
        default_factory=lambda: os.getenv("EXNESS_PRIMARY_GATEWAY", "api.exness.com").strip()
    )
    exness_fallback_gateway: str = field(
        default_factory=lambda: os.getenv("EXNESS_FALLBACK_GATEWAY", "api.exness-api.com").strip()
    )

    # Firebase Auth verification
    firebase_project_id: str = field(default_factory=lambda: os.getenv("FIREBASE_PROJECT_ID", "").strip())
    allowed_user_uids: frozenset[str] = field(
        default_factory=lambda: _split_csv(os.getenv("ALLOWED_USER_UIDS", ""))
    )
    allowed_user_emails: frozenset[str] = field(
        default_factory=lambda: _split_csv_lower(os.getenv("ALLOWED_USER_EMAILS", ""))
    )

    # Cache & polling tuning
    access_point_ttl_seconds: int = field(
        default_factory=lambda: int(os.getenv("ACCESS_POINT_TTL_SECONDS", "43200"))
    )
    operation_poll_attempts: int = field(
        default_factory=lambda: int(os.getenv("OPERATION_POLL_ATTEMPTS", "10"))
    )
    operation_poll_delay_seconds: float = field(
        default_factory=lambda: float(os.getenv("OPERATION_POLL_DELAY_SECONDS", "0.75"))
    )
    http_timeout_seconds: float = field(
        default_factory=lambda: float(os.getenv("HTTP_TIMEOUT_SECONDS", "15.0"))
    )
    cors_allowed_origins: tuple[str, ...] = field(
        default_factory=lambda: tuple(
            o.strip() for o in os.getenv("CORS_ALLOWED_ORIGINS", "").split(",") if o.strip()
        )
    )
    log_level: str = field(default_factory=lambda: os.getenv("LOG_LEVEL", "INFO").strip().upper())

    @property
    def is_exness_configured(self) -> bool:
        return bool(self.exness_api_key and self.exness_secret_hex and self.exness_account_id)

    def masked_api_key(self) -> str:
        k = self.exness_api_key
        if not k:
            return "not_set"
        if len(k) <= 12:
            return "****"
        return f"{k[:8]}****{k[-4:]}"


def load_settings() -> Settings:
    return Settings()
