"""Cryptographic Ed25519 signing, URL validation, idempotency, and secret redaction."""

from __future__ import annotations

import base64
import hashlib
import ipaddress
import json
import re
import secrets
import time
from dataclasses import dataclass
from urllib.parse import urlparse

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

SIGN_VERSION = 1
EMPTY_BODY_SHA256_B64URL = "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU"

_HEX128_RE = re.compile(r"^[0-9a-fA-F]{128}$")
_ACCOUNT_ID_RE = re.compile(r"^[0-9]{1,20}$")
_IDEMPOTENCY_RE = re.compile(r"^[A-Za-z0-9._~-]{5,128}$")
_IDEMPOTENCY_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._-~"

_API_KEY_SCRUB_RE = re.compile(r"exnsk-[A-Za-z0-9_-]{6,}", re.IGNORECASE)
_HEX_SECRET_SCRUB_RE = re.compile(r"\b[0-9a-fA-F]{64,128}\b")
_HEADER_SCRUB_RE = re.compile(r"(?i)(EXN-(?:API-KEY|SIGN|DATA)|Authorization)\s*[:=]\s*[^\s,;]+")


def scrub_secrets(raw: str) -> str:
    if not raw:
        return raw
    cleaned = _API_KEY_SCRUB_RE.sub("exnsk-[REDACTED]", raw)
    cleaned = _HEX_SECRET_SCRUB_RE.sub("[SECRET_REDACTED]", cleaned)
    cleaned = _HEADER_SCRUB_RE.sub(lambda m: f"{m.group(1)}=[REDACTED]", cleaned)
    return cleaned


def b64url_no_pad(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def sha256_b64url(body: bytes) -> str:
    if not body:
        return EMPTY_BODY_SHA256_B64URL
    return b64url_no_pad(hashlib.sha256(body).digest())


def is_valid_account_id(account_id: str) -> bool:
    return bool(_ACCOUNT_ID_RE.match(account_id.strip()))


def is_valid_idempotency_key(key: str) -> bool:
    return bool(_IDEMPOTENCY_RE.match(key))


def generate_idempotency_key(prefix: str = "sc") -> str:
    clean = re.sub(r"[^A-Za-z0-9._~-]", "", prefix)[:16] or "sc"
    ts = int(time.time() * 1000)
    rand = "".join(secrets.choice(_IDEMPOTENCY_ALPHABET) for _ in range(16))
    return f"{clean}-{ts}-{rand}"[:128]


def validate_secret_key_hex128(secret_hex: str) -> tuple[bool, str]:
    """Verifies 128-char Exness hex key format and checks seed->public key match."""
    clean = secret_hex.strip()
    if not _HEX128_RE.match(clean):
        return False, f"EXNESS_SECRET_HEX must be exactly 128 hexadecimal characters (got {len(clean)})."
    try:
        raw = bytes.fromhex(clean)
        seed = raw[:32]
        expected_pub = raw[32:]
        priv = Ed25519PrivateKey.from_private_bytes(seed)
        derived_pub = priv.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)
        if derived_pub != expected_pub:
            return False, "EXNESS_SECRET_HEX checksum mismatch: public key half does not match Ed25519 seed."
    except Exception:
        return False, "EXNESS_SECRET_HEX could not be parsed as a valid Ed25519 key pair."
    return True, "ok"


def validate_remote_https_url(raw_url: str) -> str:
    """Validates upstream Exness HTTPS URL and rejects loopback/private/link-local targets."""
    trimmed = raw_url.strip().rstrip("/")
    if not trimmed:
        raise ValueError("URL must not be empty.")
    if not trimmed.lower().startswith(("https://", "http://")):
        trimmed = f"https://{trimmed}"
    parsed = urlparse(trimmed)
    if parsed.scheme.lower() != "https":
        raise ValueError("Only HTTPS URLs are permitted for Exness upstream requests.")
    host = (parsed.hostname or "").lower()
    if not host or host == "localhost" or host.endswith((".local", ".localhost")):
        raise ValueError("Localhost hosts are not permitted for Exness upstream requests.")
    try:
        addr = ipaddress.ip_address(host)
        if addr.is_private or addr.is_loopback or addr.is_link_local or addr.is_unspecified:
            raise ValueError("Private or loopback IP addresses are not permitted for Exness upstream requests.")
    except ValueError as exc:
        if "not permitted" in str(exc):
            raise
    port_part = f":{parsed.port}" if parsed.port and parsed.port != 443 else ""
    return f"https://{host}{port_part}"


@dataclass(frozen=True)
class SignedHeaders:
    headers: dict[str, str]
    payload_json: str


def sign_exness_request(
    api_key: str,
    secret_hex: str,
    method: str,
    path_and_query: str,
    body_bytes: bytes = b"",
    idempotency_key: str = "",
    timestamp_ms: int | None = None,
) -> SignedHeaders:
    """
    Signs an HTTP request per Exness Host Discovery v1.0.0 & Trader API v1.0.2.

    - EXN-DATA: base64url (unpadded) of compact UTF-8 JSON payload.
    - EXN-SIGN: base64url (unpadded) of Ed25519 signature over the exact decoded JSON bytes.
    - EXN-IDEMPOTENCY-KEY: empty string for signed GET/HEAD; 5..128 chars for POST/PATCH/DELETE.
    """
    clean_api_key = api_key.strip()
    clean_hex = secret_hex.strip().lower()
    clean_method = method.strip().upper()
    clean_path = path_and_query if path_and_query.startswith("/") else f"/{path_and_query}"

    if not clean_api_key:
        raise ValueError("EXNESS_API_KEY must not be empty.")
    if not _HEX128_RE.match(clean_hex):
        raise ValueError("EXNESS_SECRET_HEX must be 128 hexadecimal characters.")

    if clean_method in ("GET", "HEAD"):
        if idempotency_key != "":
            raise ValueError(f"EXN-IDEMPOTENCY-KEY must be empty for {clean_method} requests.")
    else:
        if not is_valid_idempotency_key(idempotency_key):
            raise ValueError(
                f"EXN-IDEMPOTENCY-KEY must match [A-Za-z0-9._~-]{{5,128}} for {clean_method} requests."
            )

    ts_ms = int(time.time() * 1000) if timestamp_ms is None else int(timestamp_ms)
    body_hash = sha256_b64url(body_bytes)

    payload_obj = {
        "api_key": clean_api_key,
        "idempotency_key": idempotency_key,
        "timestamp": ts_ms,
        "sign_version": SIGN_VERSION,
        "method": clean_method,
        "path": clean_path,
        "body_hash": body_hash,
    }
    payload_json = json.dumps(payload_obj, separators=(",", ":"), ensure_ascii=False)
    payload_bytes = payload_json.encode("utf-8")

    seed = bytes.fromhex(clean_hex[:64])
    priv_key = Ed25519PrivateKey.from_private_bytes(seed)
    signature = priv_key.sign(payload_bytes)

    data_b64 = b64url_no_pad(payload_bytes)
    sig_b64 = b64url_no_pad(signature)

    headers = {
        "EXN-API-KEY": clean_api_key,
        "EXN-IDEMPOTENCY-KEY": idempotency_key,
        "EXN-TIMESTAMP": str(ts_ms),
        "EXN-SIGN-VERSION": str(SIGN_VERSION),
        "EXN-DATA": data_b64,
        "EXN-SIGN": sig_b64,
    }
    return SignedHeaders(headers=headers, payload_json=payload_json)
