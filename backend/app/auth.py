"""Firebase ID Token verification middleware with optional UID/email owner allowlist."""

from __future__ import annotations

import logging
import threading
from typing import Callable

import firebase_admin
from fastapi import Depends, HTTPException, Request, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from firebase_admin import auth as firebase_auth

from app.config import Settings
from app.models import AuthenticatedUser

logger = logging.getLogger("sidecandle.auth")
_bearer_scheme = HTTPBearer(auto_error=False)
_init_lock = threading.Lock()


def _ensure_firebase_initialized(settings: Settings) -> None:
    with _init_lock:
        if firebase_admin._apps:
            return
        options = {"projectId": settings.firebase_project_id} if settings.firebase_project_id else None
        firebase_admin.initialize_app(options=options)


def verify_firebase_id_token(token: str, settings: Settings) -> AuthenticatedUser:
    """Verifies a Firebase ID Token using Firebase Admin SDK and checks owner allowlist."""
    _ensure_firebase_initialized(settings)
    decoded = firebase_auth.verify_id_token(token, check_revoked=False)
    uid = str(decoded.get("uid") or "").strip()
    email = str(decoded.get("email") or "").strip().lower()
    if not uid:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid Firebase ID token: missing user ID.",
        )

    if settings.allowed_user_uids and uid not in settings.allowed_user_uids:
        logger.warning("Blocked unauthorized UID attempting trading access.")
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="This Google account is not authorized to trade on this backend.",
        )
    if settings.allowed_user_emails and email not in settings.allowed_user_emails:
        logger.warning("Blocked unauthorized email attempting trading access.")
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="This Google account email is not authorized to trade on this backend.",
        )
    return AuthenticatedUser(uid=uid, email=email)


def make_auth_dependency(
    settings_provider: Callable[[], Settings],
    verifier: Callable[[str, Settings], AuthenticatedUser] = verify_firebase_id_token,
):
    async def require_user(
        request: Request,
        credentials: HTTPAuthorizationCredentials | None = Depends(_bearer_scheme),
    ) -> AuthenticatedUser:
        if credentials is None or credentials.scheme.lower() != "bearer" or not credentials.credentials.strip():
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Missing Authorization: Bearer <Firebase ID Token> header.",
                headers={"WWW-Authenticate": "Bearer"},
            )
        settings = settings_provider()
        try:
            user = verifier(credentials.credentials.strip(), settings)
            request.state.user_uid = user.uid
            return user
        except HTTPException:
            raise
        except Exception as exc:
            logger.warning("Firebase ID token verification failed: %s", type(exc).__name__)
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid or expired Firebase ID Token. Sign in again in Side Candle.",
                headers={"WWW-Authenticate": "Bearer"},
            ) from exc

    return require_user
