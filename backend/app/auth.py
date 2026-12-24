"""Native FastAPI authentication using Argon2id password hashing and rotating JWT tokens."""

from __future__ import annotations

import hashlib
import hmac
import logging
import re
import secrets
import threading
import time
from collections import defaultdict, deque
from datetime import datetime, timedelta, timezone
from typing import Callable

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerifyMismatchError
from fastapi import Depends, HTTPException, Request, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.config import Settings
from app.database import Database, RefreshTokenRecord, UserRecord, utc_now
from app.models import AuthenticatedUser, AuthTokenResponse, UserProfileResponse

logger = logging.getLogger("sidecandle.auth")
_bearer_scheme = HTTPBearer(auto_error=False)
_password_hasher = PasswordHasher()
_EMAIL_REGEX = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")


def normalize_email(raw_email: str) -> str:
    email = raw_email.strip().lower()
    if not _EMAIL_REGEX.match(email) or len(email) > 255:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Enter a valid email address.")
    return email


def validate_password_policy(raw_password: str) -> str:
    if len(raw_password) < 8:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Password must be at least 8 characters long.",
        )
    if len(raw_password) > 128:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Password must be 128 characters or fewer.",
        )
    return raw_password


def hash_password(plain_password: str) -> str:
    return _password_hasher.hash(plain_password)


def verify_password(password_hash: str, plain_password: str) -> bool:
    try:
        return _password_hasher.verify(password_hash, plain_password)
    except (VerifyMismatchError, InvalidHashError, ValueError):
        return False


def _sha256_hex(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _as_utc(dt: datetime) -> datetime:
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def _check_email_allowlist(email: str, settings: Settings) -> None:
    if settings.allowed_user_emails and email.lower() not in settings.allowed_user_emails:
        logger.warning("Blocked unauthorized email on native auth endpoint.")
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="This email is not authorized to access this backend.",
        )


def _to_user_profile(user: UserRecord) -> UserProfileResponse:
    return UserProfileResponse(id=user.id, email=user.email, full_name=user.full_name)


def issue_token_pair(user: UserRecord, settings: Settings, db: Session) -> AuthTokenResponse:
    now = utc_now()
    access_ttl = timedelta(minutes=settings.access_token_expire_minutes)
    refresh_ttl = timedelta(days=settings.refresh_token_expire_days)
    access_exp = now + access_ttl
    refresh_exp = now + refresh_ttl

    access_jti = secrets.token_hex(16)
    refresh_jti = secrets.token_hex(16)

    access_token = jwt.encode(
        {
            "sub": user.id,
            "email": user.email,
            "name": user.full_name,
            "type": "access",
            "jti": access_jti,
            "iat": int(now.timestamp()),
            "exp": int(access_exp.timestamp()),
        },
        settings.jwt_secret_key,
        algorithm=settings.jwt_algorithm,
    )
    refresh_token = jwt.encode(
        {
            "sub": user.id,
            "email": user.email,
            "type": "refresh",
            "jti": refresh_jti,
            "iat": int(now.timestamp()),
            "exp": int(refresh_exp.timestamp()),
        },
        settings.jwt_secret_key,
        algorithm=settings.jwt_algorithm,
    )

    db.add(
        RefreshTokenRecord(
            jti=refresh_jti,
            user_id=user.id,
            token_hash=_sha256_hex(refresh_token),
            expires_at=refresh_exp,
            revoked_at=None,
            created_at=now,
        )
    )
    db.commit()

    return AuthTokenResponse(
        access_token=access_token,
        refresh_token=refresh_token,
        token_type="bearer",
        expires_in_seconds=int(access_ttl.total_seconds()),
        refresh_expires_in_seconds=int(refresh_ttl.total_seconds()),
        user=_to_user_profile(user),
    )


def register_user(
    email_raw: str,
    password_raw: str,
    full_name_raw: str,
    settings: Settings,
    db: Session,
) -> AuthTokenResponse:
    if not settings.allow_public_registration:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="New user registration is disabled on this server.",
        )
    email = normalize_email(email_raw)
    _check_email_allowlist(email, settings)
    password = validate_password_policy(password_raw)
    full_name = full_name_raw.strip()[:120]

    existing = db.execute(select(UserRecord).where(UserRecord.email == email)).scalar_one_or_none()
    if existing is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail="An account with this email already exists.",
        )

    user = UserRecord(
        email=email,
        full_name=full_name,
        password_hash=hash_password(password),
        is_active=True,
    )
    db.add(user)
    db.commit()
    db.refresh(user)
    return issue_token_pair(user, settings, db)


def authenticate_user(
    email_raw: str,
    password_raw: str,
    settings: Settings,
    db: Session,
) -> AuthTokenResponse:
    email = normalize_email(email_raw)
    user = db.execute(select(UserRecord).where(UserRecord.email == email)).scalar_one_or_none()
    if user is None or not verify_password(user.password_hash, password_raw):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid email or password.",
            headers={"WWW-Authenticate": "Bearer"},
        )
    if not user.is_active:
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="This account has been disabled.",
        )
    _check_email_allowlist(user.email, settings)

    if _password_hasher.check_needs_rehash(user.password_hash):
        user.password_hash = hash_password(password_raw)
        db.commit()

    return issue_token_pair(user, settings, db)


def authenticate_firebase_user(
    email_raw: str,
    full_name_raw: str,
    settings: Settings,
    db: Session,
) -> AuthTokenResponse:
    """Provision or load a user from a verified Firebase Google identity and issue rotating JWTs."""
    email = normalize_email(email_raw)
    _check_email_allowlist(email, settings)
    full_name = full_name_raw.strip()[:120]

    user = db.execute(select(UserRecord).where(UserRecord.email == email)).scalar_one_or_none()
    if user is None:
        if not settings.allow_public_registration and email not in settings.allowed_user_emails:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="New user registration is disabled on this server.",
            )
        user = UserRecord(
            email=email,
            full_name=full_name,
            # Unusable sentinel hash ensures password login can never authenticate Google accounts.
            password_hash=f"!firebase-google:{secrets.token_urlsafe(32)}",
            is_active=True,
        )
        db.add(user)
        db.commit()
        db.refresh(user)
    else:
        if not user.is_active:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="This account has been disabled.",
            )
        if not user.full_name and full_name:
            user.full_name = full_name
            db.commit()

    return issue_token_pair(user, settings, db)


def rotate_refresh_token(raw_refresh_token: str, settings: Settings, db: Session) -> AuthTokenResponse:
    token = raw_refresh_token.strip()
    try:
        payload = jwt.decode(token, settings.jwt_secret_key, algorithms=[settings.jwt_algorithm])
    except jwt.PyJWTError as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or expired refresh token. Please sign in again.",
            headers={"WWW-Authenticate": "Bearer"},
        ) from exc

    if payload.get("type") != "refresh":
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Token is not a refresh token.",
            headers={"WWW-Authenticate": "Bearer"},
        )

    jti = str(payload.get("jti") or "")
    user_id = str(payload.get("sub") or "")
    if not jti or not user_id:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Malformed refresh token.")

    record = db.execute(
        select(RefreshTokenRecord).where(RefreshTokenRecord.jti == jti, RefreshTokenRecord.user_id == user_id)
    ).scalar_one_or_none()
    now = utc_now()
    if (
        record is None
        or record.revoked_at is not None
        or _as_utc(record.expires_at) <= now
        or not hmac.compare_digest(record.token_hash, _sha256_hex(token))
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Refresh token has expired or was revoked. Please sign in again.",
            headers={"WWW-Authenticate": "Bearer"},
        )

    user = db.execute(select(UserRecord).where(UserRecord.id == user_id)).scalar_one_or_none()
    if user is None or not user.is_active:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Account not found or disabled.")
    _check_email_allowlist(user.email, settings)

    # Rotate immediately so old refresh tokens cannot be replayed
    record.revoked_at = now
    db.commit()
    return issue_token_pair(user, settings, db)


def revoke_refresh_token(raw_refresh_token: str | None, user_id: str | None, db: Session, logout_all: bool = False) -> None:
    now = utc_now()
    if logout_all and user_id:
        db.execute(
            update(RefreshTokenRecord)
            .where(RefreshTokenRecord.user_id == user_id, RefreshTokenRecord.revoked_at.is_(None))
            .values(revoked_at=now)
        )
        db.commit()
        return

    if not raw_refresh_token:
        return
    token_hash = _sha256_hex(raw_refresh_token.strip())
    record = db.execute(
        select(RefreshTokenRecord).where(RefreshTokenRecord.token_hash == token_hash)
    ).scalar_one_or_none()
    if record is not None and record.revoked_at is None:
        record.revoked_at = now
        db.commit()


def verify_access_token(token: str, settings: Settings, db: Session) -> AuthenticatedUser:
    try:
        payload = jwt.decode(token, settings.jwt_secret_key, algorithms=[settings.jwt_algorithm])
    except jwt.ExpiredSignatureError as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Access token expired. Refreshing session required.",
            headers={"WWW-Authenticate": "Bearer"},
        ) from exc
    except jwt.PyJWTError as exc:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid access token. Please sign in again.",
            headers={"WWW-Authenticate": "Bearer"},
        ) from exc

    if payload.get("type") != "access":
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Expected a JWT access token.",
            headers={"WWW-Authenticate": "Bearer"},
        )

    user_id = str(payload.get("sub") or "").strip()
    if not user_id:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid token subject.")

    user = db.execute(select(UserRecord).where(UserRecord.id == user_id)).scalar_one_or_none()
    if user is None or not user.is_active:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="User account not found or disabled.",
            headers={"WWW-Authenticate": "Bearer"},
        )
    _check_email_allowlist(user.email, settings)
    return AuthenticatedUser(uid=user.id, email=user.email, full_name=user.full_name)


def make_auth_dependency(
    settings_provider: Callable[[], Settings],
    database_provider: Callable[[], Database],
):
    async def require_user(
        request: Request,
        credentials: HTTPAuthorizationCredentials | None = Depends(_bearer_scheme),
    ) -> AuthenticatedUser:
        if credentials is None or credentials.scheme.lower() != "bearer" or not credentials.credentials.strip():
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Missing Authorization: Bearer <JWT Access Token> header.",
                headers={"WWW-Authenticate": "Bearer"},
            )
        settings = settings_provider()
        db_wrapper = database_provider()
        with db_wrapper.session() as db:
            user = verify_access_token(credentials.credentials.strip(), settings, db)
            request.state.user_uid = user.uid
            return user

    return require_user


class AuthRateLimiter:
    """Lightweight sliding-window rate limiter protecting login/register routes."""

    def __init__(self, max_requests: int = 25, window_seconds: int = 60) -> None:
        self._max = max_requests
        self._window = window_seconds
        self._lock = threading.Lock()
        self._hits: dict[str, deque[float]] = defaultdict(deque)

    def check(self, key: str) -> None:
        now = time.monotonic()
        cutoff = now - self._window
        with self._lock:
            dq = self._hits[key]
            while dq and dq[0] < cutoff:
                dq.popleft()
            if len(dq) >= self._max:
                raise HTTPException(
                    status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                    detail="Too many authentication attempts. Please wait a minute and retry.",
                )
            dq.append(now)
