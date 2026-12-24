"""Server-side configuration loaded strictly from environment variables / secrets."""

from __future__ import annotations

import logging
import os
import secrets
from dataclasses import dataclass, field


def _split_csv(raw: str) -> tuple[str, ...]:
    return tuple(part.strip() for part in raw.split(",") if part.strip())


def _split_csv_lower(raw: str) -> frozenset[str]:
    return frozenset(part.strip().lower() for part in raw.split(",") if part.strip())


def _normalize_database_url(raw: str) -> str:
    url = raw.strip()
    if not url:
        return "sqlite:///./sidecandle.db"
    if url.startswith("postgres://"):
        return "postgresql+psycopg://" + url[len("postgres://") :]
    if url.startswith("postgresql://"):
        return "postgresql+psycopg://" + url[len("postgresql://") :]
    return url


def _load_bool(name: str, default: bool) -> bool:
    raw = os.getenv(name, "").strip().lower()
    if not raw:
        return default
    return raw in ("1", "true", "yes", "on")


def _load_jwt_secret() -> str:
    env_secret = os.getenv("JWT_SECRET_KEY", "").strip()
    if len(env_secret) >= 32:
        return env_secret
    if env_secret:
        logging.getLogger("sidecandle.config").warning(
            "JWT_SECRET_KEY is shorter than 32 characters; generating an ephemeral strong secret for this process."
        )
    else:
        logging.getLogger("sidecandle.config").warning(
            "JWT_SECRET_KEY is not set; using an ephemeral secret (tokens invalidate on restart). Set JWT_SECRET_KEY in production."
        )
    return secrets.token_urlsafe(48)


@dataclass(frozen=True)
class Settings:
    # Official Exness credentials — MUST come from server environment / secrets ONLY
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

    # Native FastAPI Auth & Database (SQLite dev / PostgreSQL prod)
    database_url: str = field(default_factory=lambda: _normalize_database_url(os.getenv("DATABASE_URL", "")))
    jwt_secret_key: str = field(default_factory=_load_jwt_secret)
    jwt_algorithm: str = "HS256"
    access_token_expire_minutes: int = field(
        default_factory=lambda: max(5, int(os.getenv("ACCESS_TOKEN_EXPIRE_MINUTES", "15")))
    )
    refresh_token_expire_days: int = field(
        default_factory=lambda: max(1, int(os.getenv("REFRESH_TOKEN_EXPIRE_DAYS", "30")))
    )
    allow_public_registration: bool = field(default_factory=lambda: _load_bool("ALLOW_PUBLIC_REGISTRATION", True))
    allowed_user_emails: frozenset[str] = field(
        default_factory=lambda: _split_csv_lower(os.getenv("ALLOWED_USER_EMAILS", ""))
    )
    firebase_project_id: str = field(
        default_factory=lambda: os.getenv("FIREBASE_PROJECT_ID", "").strip()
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
        default_factory=lambda: _split_csv(os.getenv("CORS_ALLOWED_ORIGINS", ""))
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

    def masked_account_id(self) -> str:
        acc = self.exness_account_id
        if not acc:
            return ""
        if len(acc) <= 4:
            return "****"
        return f"{'*' * (len(acc) - 4)}{acc[-4:]}"


def load_settings() -> Settings:
    return Settings()
