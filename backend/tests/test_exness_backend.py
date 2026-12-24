"""Automated pytest suite verifying FastAPI backend, Ed25519 signing, Auth, and Exness contract."""

from __future__ import annotations

import base64
import json
import os
import sys
from pathlib import Path

import httpx
import pytest
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey, Ed25519PublicKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
from fastapi import HTTPException
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.config import Settings
from app.exness_service import ExnessApiService
from app.main import create_app
from app.models import AuthenticatedUser
from app.security import (
    EMPTY_BODY_SHA256_B64URL,
    scrub_secrets,
    sign_exness_request,
    validate_remote_https_url,
    validate_secret_key_hex128,
)


def _ephemeral_exness_keypair() -> tuple[str, bytes]:
    seed = os.urandom(32)
    priv = Ed25519PrivateKey.from_private_bytes(seed)
    pub = priv.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)
    return seed.hex() + pub.hex(), pub


def _fake_verifier(token: str, settings: Settings) -> AuthenticatedUser:
    if token == "valid-owner-token":
        return AuthenticatedUser(uid="owner-uid", email="owner@example.com")
    if token == "other-user-token":
        if settings.allowed_user_uids and "other-uid" not in settings.allowed_user_uids:
            raise HTTPException(status_code=403, detail="Unauthorized account")
        return AuthenticatedUser(uid="other-uid", email="other@example.com")
    raise RuntimeError("Invalid token")


def _b64url_decode(val: str) -> bytes:
    pad = "=" * ((4 - len(val) % 4) % 4)
    return base64.urlsafe_b64decode(val + pad)


def test_ed25519_signer_verifies_get_and_empty_body_hash() -> None:
    hex128, pub_bytes = _ephemeral_exness_keypair()
    ok, _ = validate_secret_key_hex128(hex128)
    assert ok

    corrupted = hex128[:-1] + ("0" if hex128[-1] != "0" else "1")
    ok_bad, _ = validate_secret_key_hex128(corrupted)
    assert not ok_bad

    signed = sign_exness_request(
        api_key="exnsk-ephemeral-test",
        secret_hex=hex128,
        method="GET",
        path_and_query="/v1/trading/access-point?account_id=21000216242",
        idempotency_key="",
        timestamp_ms=1773656070123,
    )
    headers = signed.headers
    assert headers["EXN-API-KEY"] == "exnsk-ephemeral-test"
    assert headers["EXN-IDEMPOTENCY-KEY"] == ""
    assert headers["EXN-SIGN-VERSION"] == "1"
    assert "=" not in headers["EXN-DATA"]
    assert "=" not in headers["EXN-SIGN"]

    payload_bytes = _b64url_decode(headers["EXN-DATA"])
    payload = json.loads(payload_bytes.decode("utf-8"))
    assert payload["body_hash"] == EMPTY_BODY_SHA256_B64URL
    assert payload["path"] == "/v1/trading/access-point?account_id=21000216242"

    sig_bytes = _b64url_decode(headers["EXN-SIGN"])
    Ed25519PublicKey.from_public_bytes(pub_bytes).verify(sig_bytes, payload_bytes)


def test_ed25519_signer_enforces_idempotency_rules() -> None:
    hex128, _ = _ephemeral_exness_keypair()
    with pytest.raises(ValueError):
        sign_exness_request("exnsk-test", hex128, "GET", "/v1/test", idempotency_key="abcde")
    with pytest.raises(ValueError):
        sign_exness_request("exnsk-test", hex128, "POST", "/v1/test", body_bytes=b"{}", idempotency_key="")


def test_url_validation_and_secret_scrubber() -> None:
    assert validate_remote_https_url("api.exness.com") == "https://api.exness.com"
    with pytest.raises(ValueError):
        validate_remote_https_url("http://api.exness.com")
    with pytest.raises(ValueError):
        validate_remote_https_url("https://localhost:8080")
    with pytest.raises(ValueError):
        validate_remote_https_url("https://192.168.1.5")

    sample_key = "exnsk-abcdef1234567890"
    sample_hex = "a" * 128
    cleaned = scrub_secrets(f"err {sample_key} {sample_hex} EXN-SIGN: xyz987 Authorization=BearerToken")
    assert sample_key not in cleaned
    assert sample_hex not in cleaned
    assert "xyz987" not in cleaned
    assert "BearerToken" not in cleaned


def _build_mocked_app(
    handler,
    *,
    configured: bool = True,
    allowed_uids: frozenset[str] = frozenset({"owner-uid"}),
) -> tuple[TestClient, str]:
    hex128, _ = _ephemeral_exness_keypair()
    settings = Settings(
        exness_api_key="exnsk-mock-server-key" if configured else "",
        exness_secret_hex=hex128 if configured else "",
        exness_account_id="21000216242" if configured else "",
        exness_primary_gateway="api.exness.com",
        exness_fallback_gateway="api.exness-api.com",
        allowed_user_uids=allowed_uids,
        operation_poll_delay_seconds=0.01,
        operation_poll_attempts=3,
    )
    mock_client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    service = ExnessApiService(settings, http_client=mock_client)
    app = create_app(settings=settings, exness_service=service, token_verifier=_fake_verifier)
    return TestClient(app), hex128


def test_auth_is_strictly_required_on_all_trading_endpoints() -> None:
    def handler(req: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={})

    client, _ = _build_mocked_app(handler)
    assert client.get("/health").status_code == 200
    assert client.post("/api/v1/exness/connect").status_code == 401
    assert client.get("/api/v1/exness/status", headers={"Authorization": "Bearer bad"}).status_code == 401
    assert client.get("/api/v1/exness/balance", headers={"Authorization": "Bearer other-user-token"}).status_code == 403


def test_unconfigured_backend_never_reports_connected() -> None:
    def handler(req: httpx.Request) -> httpx.Response:
        return httpx.Response(500)

    client, _ = _build_mocked_app(handler, configured=False)
    res = client.post("/api/v1/exness/connect", headers={"Authorization": "Bearer valid-owner-token"})
    assert res.status_code == 200
    body = res.json()
    assert body["connected"] is False
    assert body["configured"] is False
    assert body["exness_authenticated"] is False


def test_exness_401_never_reports_connected() -> None:
    def handler(req: httpx.Request) -> httpx.Response:
        return httpx.Response(
            401,
            json={"code": 1000, "error_message": "AUTH_INVALID_API_KEY", "description": "revoked"},
        )

    client, _ = _build_mocked_app(handler)
    res = client.post("/api/v1/exness/connect", headers={"Authorization": "Bearer valid-owner-token"})
    assert res.status_code == 200
    body = res.json()
    assert body["connected"] is False
    assert body["exness_authenticated"] is False
    assert body["error_code"] == "AUTH_INVALID_API_KEY"


def test_full_flow_with_gateway_failover_and_202_confirmation() -> None:
    calls: list[tuple[str, str, str]] = []
    op_counter = {"n": 0}

    def handler(req: httpx.Request) -> httpx.Response:
        calls.append((req.method, req.url.host, req.url.path))
        if req.url.path == "/v1/trading/access-point":
            # Verify primary fails over to backup api.exness-api.com on 503
            if req.url.host == "api.exness.com":
                return httpx.Response(503, json={"code": 2, "error_message": "SYSTEM_TEMPORARY_UNAVAILABLE"})
            return httpx.Response(200, json={"access_point": "https://ap1.exness.example", "account_id": "21000216242"})
        if req.url.path.endswith("/account"):
            return httpx.Response(
                200,
                json={
                    "account_id": "21000216242",
                    "account_name": "Demo Standard",
                    "create_date": "2026-01-01T00:00:00+00:00",
                    "settings": {
                        "currency": "USD",
                        "leverage": "2000",
                        "trade_mode": "enabled",
                        "account_status": "active",
                        "execution_mode": "market",
                    },
                },
            )
        if req.url.path.endswith("/snapshot"):
            return httpx.Response(
                200,
                json={
                    "account_state": {"balance": "1000.00", "equity": "1012.50", "used_margin": "25.00"},
                    "positions": [
                        {
                            "position_id": "555001",
                            "instrument": "XAUUSDm",
                            "direction": "buy",
                            "volume": "0.01",
                            "open_price": "2650.10",
                            "profit": "12.50",
                            "state": "open",
                        }
                    ],
                    "orders": [],
                },
            )
        if req.url.path.endswith("/instruments"):
            return httpx.Response(200, json={"instruments": ["EURUSDm", "XAUUSDm"]})
        if req.url.path.endswith("/positions") and req.method == "POST":
            payload = json.loads(req.content.decode("utf-8"))
            assert payload["instrument"] == "XAUUSDm"
            assert req.headers["EXN-IDEMPOTENCY-KEY"]
            op_counter["n"] += 1
            return httpx.Response(202, json={"operation_id": f"900{op_counter['n']}", "status": "accepted"})
        if "/positions/555001" in req.url.path and req.method == "DELETE":
            assert req.headers["EXN-IDEMPOTENCY-KEY"]
            return httpx.Response(202, json={"operation_id": "9099", "status": "accepted"})
        if "/operations/" in req.url.path:
            return httpx.Response(
                200,
                json={
                    "operation_id": req.url.path.split("/")[-1],
                    "status": "confirmed",
                    "created_at": "2026-12-24T00:00:00+00:00",
                    "updated_at": "2026-12-24T00:00:01+00:00",
                },
            )
        if req.url.path.endswith("/deals"):
            return httpx.Response(
                200,
                json={
                    "items": [
                        {
                            "deal_id": "d1",
                            "instrument": "XAUUSDm",
                            "side": "buy",
                            "volume": "0.01",
                            "price": "2650.10",
                            "profit": "5.00",
                            "time": "2026-12-24T00:00:00+00:00",
                        }
                    ]
                },
            )
        return httpx.Response(404)

    auth_headers = {"Authorization": "Bearer valid-owner-token"}
    client, _ = _build_mocked_app(handler)

    # Connect (tests primary -> fallback failover!)
    conn = client.post("/api/v1/exness/connect", headers=auth_headers)
    assert conn.status_code == 200
    c_body = conn.json()
    assert c_body["connected"] is True
    assert c_body["gateway_host"] == "api.exness-api.com"
    assert c_body["access_point_host"] == "ap1.exness.example"
    assert c_body["balance"]["balance"] == "1000.00"
    assert c_body["instruments_count"] == 2

    # Buy (resolves XAUUSD -> XAUUSDm + confirms 202)
    buy = client.post(
        "/api/v1/exness/orders/buy",
        headers=auth_headers,
        json={"instrument": "XAUUSD", "volume": 0.01, "idempotency_key": "idem-buy-test-001"},
    )
    assert buy.status_code == 200
    assert buy.json()["ok"] is True
    assert buy.json()["status"] == "confirmed"
    assert buy.json()["instrument"] == "XAUUSDm"

    # Idempotency replay returns cached result without calling Exness POST again
    buy_replay = client.post(
        "/api/v1/exness/orders/buy",
        headers=auth_headers,
        json={"instrument": "XAUUSD", "volume": 0.01, "idempotency_key": "idem-buy-test-001"},
    )
    assert buy_replay.json()["operation_id"] == buy.json()["operation_id"]
    assert op_counter["n"] == 1

    # Close position
    cls = client.post(
        "/api/v1/exness/positions/555001/close",
        headers=auth_headers,
        json={"idempotency_key": "idem-close-test-001"},
    )
    assert cls.status_code == 200
    assert cls.json()["status"] == "confirmed"

    # Deals
    deals = client.get("/api/v1/exness/deals?limit=10", headers=auth_headers)
    assert deals.status_code == 200
    assert deals.json()["count"] == 1

    # Diagnostics
    diag = client.get("/api/v1/exness/diagnostics", headers=auth_headers)
    assert diag.status_code == 200
    assert diag.json()["ok"] is True
    assert diag.json()["exness_auth_ok"] is True
