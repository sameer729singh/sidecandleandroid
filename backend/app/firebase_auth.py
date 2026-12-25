"""Stateless Firebase ID token verifier using Google's official rotating X.509 certificates."""

from __future__ import annotations

import logging
import re
import threading
import time
from dataclasses import dataclass
from typing import Callable

import httpx
import jwt
from cryptography.x509 import load_pem_x509_certificate
from fastapi import HTTPException, status

logger = logging.getLogger("sidecandle.firebase_auth")

FIREBASE_CERTS_URL = (
    "https://www.googleapis.com/robot/v1/metadata/x509/"
    "securetoken@system.gserviceaccount.com"
)
_MAX_AGE_RE = re.compile(r"max-age=(\d+)")
_DEFAULT_CACHE_TTL_SECONDS = 3600.0
_MIN_CACHE_TTL_SECONDS = 300.0
_MAX_CACHE_TTL_SECONDS = 86400.0
_MIN_FORCE_REFRESH_INTERVAL_SECONDS = 60.0


@dataclass(frozen=True)
class FirebaseIdentity:
    uid: str
    email: str
    full_name: str
    email_verified: bool
    provider: str = ""


CertFetcher = Callable[[], tuple[dict[str, str], float]]


def _parse_max_age(cache_control: str) -> float:
    match = _MAX_AGE_RE.search(cache_control or "")
    if not match:
        return _DEFAULT_CACHE_TTL_SECONDS
    parsed = float(match.group(1))
    return max(_MIN_CACHE_TTL_SECONDS, min(_MAX_CACHE_TTL_SECONDS, parsed))


def _default_fetch_certs() -> tuple[dict[str, str], float]:
    with httpx.Client(timeout=10.0) as client:
        response = client.get(FIREBASE_CERTS_URL, headers={"Accept": "application/json"})
        response.raise_for_status()
        data = response.json()
    if not isinstance(data, dict) or not data:
        raise ValueError("Google public certificate response was empty or invalid.")
    certs = {str(k): str(v) for k, v in data.items() if isinstance(k, str) and isinstance(v, str)}
    if not certs:
        raise ValueError("No valid PEM certificates found in Google certificate response.")
    ttl = _parse_max_age(response.headers.get("cache-control", ""))
    return certs, ttl


class FirebaseTokenVerifier:
    """Verifies Firebase Authentication RS256 ID tokens without requiring a service-account key."""

    def __init__(self, cert_fetcher: CertFetcher | None = None) -> None:
        self._fetch_certs: CertFetcher = cert_fetcher or _default_fetch_certs
        self._lock = threading.Lock()
        self._certs: dict[str, str] = {}
        self._expires_at_mono: float = 0.0
        self._last_refresh_mono: float = 0.0

    def _get_cert(self, kid: str) -> str | None:
        now = time.monotonic()
        with self._lock:
            if self._certs and now < self._expires_at_mono and kid in self._certs:
                return self._certs[kid]
            # Refresh if expired, empty, or unknown kid (respecting cooldown for rotation protection)
            should_refresh = (
                not self._certs
                or now >= self._expires_at_mono
                or (kid not in self._certs and (now - self._last_refresh_mono) >= _MIN_FORCE_REFRESH_INTERVAL_SECONDS)
            )
            if not should_refresh:
                return self._certs.get(kid)
            try:
                certs, ttl = self._fetch_certs()
            except Exception as exc:
                logger.warning("Failed to fetch Firebase public certificates: %s", type(exc).__name__)
                if self._certs:
                    return self._certs.get(kid)
                raise HTTPException(
                    status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                    detail="Unable to verify Google Sign-In right now. Please try again shortly.",
                ) from exc
            self._certs = certs
            self._last_refresh_mono = now
            self._expires_at_mono = now + ttl
            return self._certs.get(kid)

    def verify_id_token(self, raw_token: str, project_id: str) -> FirebaseIdentity:
        expected_project = project_id.strip()
        if not expected_project:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Server FIREBASE_PROJECT_ID is not configured. Set it in Supabase secrets / backend environment variables and redeploy.",
            )

        token = raw_token.strip()
        if not token:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Missing Firebase ID token.",
                headers={"WWW-Authenticate": "Bearer"},
            )

        try:
            header = jwt.get_unverified_header(token)
        except jwt.PyJWTError as exc:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Malformed Firebase ID token header.",
                headers={"WWW-Authenticate": "Bearer"},
            ) from exc

        alg = header.get("alg")
        kid = str(header.get("kid") or "").strip()
        if alg != "RS256" or not kid:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid Firebase ID token signing algorithm or key ID.",
                headers={"WWW-Authenticate": "Bearer"},
            )

        pem = self._get_cert(kid)
        if not pem:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Firebase ID token key ID is not recognized.",
                headers={"WWW-Authenticate": "Bearer"},
            )

        try:
            cert = load_pem_x509_certificate(pem.encode("utf-8"))
            public_key = cert.public_key()
            claims = jwt.decode(
                token,
                public_key,
                algorithms=["RS256"],
                audience=expected_project,
                issuer=f"https://securetoken.google.com/{expected_project}",
                leeway=30,
                options={"require": ["exp", "iat", "sub", "aud", "iss"]},
            )
        except jwt.ExpiredSignatureError as exc:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Firebase ID token expired. Please sign in with Google again.",
                headers={"WWW-Authenticate": "Bearer"},
            ) from exc
        except jwt.PyJWTError as exc:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Firebase ID token verification failed.",
                headers={"WWW-Authenticate": "Bearer"},
            ) from exc
        except Exception as exc:
            logger.warning("Firebase certificate parse error: %s", type(exc).__name__)
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Could not validate Firebase ID token signature.",
                headers={"WWW-Authenticate": "Bearer"},
            ) from exc

        now_epoch = int(time.time())
        auth_time = claims.get("auth_time")
        if auth_time is not None:
            try:
                if int(auth_time) > now_epoch + 60:
                    raise HTTPException(
                        status_code=status.HTTP_401_UNAUTHORIZED,
                        detail="Firebase ID token auth_time is in the future.",
                    )
            except (TypeError, ValueError) as exc:
                raise HTTPException(
                    status_code=status.HTTP_401_UNAUTHORIZED,
                    detail="Invalid Firebase ID token auth_time claim.",
                ) from exc

        uid = str(claims.get("sub") or "").strip()
        if not uid or len(uid) > 128:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Invalid Firebase ID token subject.",
            )

        email = str(claims.get("email") or "").strip().lower()
        email_verified = bool(claims.get("email_verified", False))
        if not email or not email_verified:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="A verified Google email address is required to sign in.",
            )

        firebase_meta = claims.get("firebase")
        provider = ""
        if isinstance(firebase_meta, dict):
            provider = str(firebase_meta.get("sign_in_provider") or "").strip()

        full_name = str(claims.get("name") or "").strip()[:120]
        return FirebaseIdentity(
            uid=uid,
            email=email,
            full_name=full_name,
            email_verified=email_verified,
            provider=provider,
        )
