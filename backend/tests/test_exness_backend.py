"""Automated pytest suite verifying Native JWT Auth (Argon2id), Ed25519 signing, and Exness API."""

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
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.config import Settings
from app.database import Database
from app.exness_service import ExnessApiService
from app.main import create_app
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


def _b64url_decode(val: str) -> bytes:
    pad = "=" * ((4 - len(val) % 4) % 4)
    return base64.urlsafe_b64decode(val + pad)


def _build_mocked_app(
    handler,
    *,
    configured: bool = True,
    allowed_emails: frozenset[str] = frozenset(),
) -> tuple[TestClient, str]:
    hex128, _ = _ephemeral_exness_keypair()
    settings = Settings(
        exness_api_key="exnsk-mock-server-key" if configured else "",
        exness_secret_hex=hex128 if configured else "",
        exness_account_id="21000216242" if configured else "",
        exness_primary_gateway="api.exness.com",
        exness_fallback_gateway="api.exness-api.com",
        database_url="sqlite:///:memory:",
        jwt_secret_key="test-jwt-secret-key-at-least-32-chars-long-123456",
        allowed_user_emails=allowed_emails,
        operation_poll_delay_seconds=0.01,
        operation_poll_attempts=3,
    )
    db = Database("sqlite:///:memory:")
    mock_client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    service = ExnessApiService(settings, http_client=mock_client)
    app = create_app(settings=settings, exness_service=service, database=db)
    return TestClient(app), hex128


def _register_and_get_tokens(client: TestClient, email: str = "trader@example.com", password: str = "StrongPass123!") -> dict:
    res = client.post(
        "/api/v1/auth/register",
        json={"email": email, "password": password, "full_name": "Demo Trader"},
    )
    assert res.status_code == 201, res.text
    return res.json()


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

    payload_bytes = _b64url_decode(headers["EXN-DATA"])
    payload = json.loads(payload_bytes.decode("utf-8"))
    assert payload["body_hash"] == EMPTY_BODY_SHA256_B64URL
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


def test_health_register_login_refresh_rotation_and_logout() -> None:
    def handler(req: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={})

    client, _ = _build_mocked_app(handler, allowed_emails=frozenset({"owner@example.com"}))

    # 0. Public root info route (no auth required)
    root_res = client.get("/")
    assert root_res.status_code == 200
    assert root_res.json()["service"] == "Side Candle FastAPI"
    assert root_res.json()["health_url"] == "/health"

    # 1. Public /health check with real DB verification
    health = client.get("/health")
    assert health.status_code == 200
    h_body = health.json()
    assert h_body["status"] == "ok"
    assert h_body["service"] == "Side Candle FastAPI"
    assert h_body["database"] == "connected"
    assert h_body["database_ok"] is True
    assert h_body["auth_mode"] == "jwt"
    assert h_body["exness_configured"] is True

    # 1b. Degraded /health check reports real DB outage (HTTP 503) instead of faking connected
    class _FailingDatabase(Database):
        def __init__(self) -> None:
            pass

        def init_db(self) -> None:
            pass

        def ping(self) -> bool:
            return False

        def dispose(self) -> None:
            pass

    degraded_app = create_app(
        settings=Settings(
            database_url="sqlite:///:memory:",
            jwt_secret_key="test-jwt-secret-key-at-least-32-chars-long-123456",
        ),
        database=_FailingDatabase(),
    )
    degraded_client = TestClient(degraded_app)
    degraded_health = degraded_client.get("/health")
    assert degraded_health.status_code == 503
    d_body = degraded_health.json()
    assert d_body["status"] == "degraded"
    assert d_body["service"] == "Side Candle FastAPI"
    assert d_body["database"] == "disconnected"
    assert d_body["database_ok"] is False

    # 2. Protected routes reject unauthenticated calls
    assert client.get("/api/v1/auth/me").status_code == 401
    assert client.post("/api/v1/exness/connect").status_code == 401

    # 3. Allowlist blocks non-owner registration
    blocked = client.post(
        "/api/v1/auth/register",
        json={"email": "stranger@example.com", "password": "StrongPassword123!"},
    )
    assert blocked.status_code == 403

    # 4. Weak password rejected
    weak = client.post(
        "/api/v1/auth/register",
        json={"email": "owner@example.com", "password": "short"},
    )
    assert weak.status_code == 422 or weak.status_code == 400

    # 5. Valid registration returns access + refresh tokens
    reg = _register_and_get_tokens(client, email="owner@example.com", password="StrongPassword123!")
    access_tok = reg["access_token"]
    refresh_tok = reg["refresh_token"]
    assert reg["user"]["email"] == "owner@example.com"

    # 6. Duplicate registration rejected with 409
    dup = client.post(
        "/api/v1/auth/register",
        json={"email": "owner@example.com", "password": "StrongPassword123!"},
    )
    assert dup.status_code == 409

    # 7. Refresh token cannot be used as an access token
    bad_use = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {refresh_tok}"})
    assert bad_use.status_code == 401

    # 8. Valid access token reaches /me
    me = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {access_tok}"})
    assert me.status_code == 200
    assert me.json()["email"] == "owner@example.com"

    # 9. Wrong password rejected
    wrong_pw = client.post(
        "/api/v1/auth/login",
        json={"email": "owner@example.com", "password": "WrongPassword999!"},
    )
    assert wrong_pw.status_code == 401

    # 10. Valid login succeeds
    login = client.post(
        "/api/v1/auth/login",
        json={"email": "owner@example.com", "password": "StrongPassword123!"},
    )
    assert login.status_code == 200
    login_refresh = login.json()["refresh_token"]

    # 11. Refresh rotates token; replaying old token returns 401
    refreshed = client.post("/api/v1/auth/refresh", json={"refresh_token": login_refresh})
    assert refreshed.status_code == 200
    new_access = refreshed.json()["access_token"]
    new_refresh = refreshed.json()["refresh_token"]
    replay = client.post("/api/v1/auth/refresh", json={"refresh_token": login_refresh})
    assert replay.status_code == 401

    # 12. Logout revokes active refresh token
    out = client.post(
        "/api/v1/auth/logout",
        headers={"Authorization": f"Bearer {new_access}"},
        json={"refresh_token": new_refresh},
    )
    assert out.status_code == 200
    after_logout = client.post("/api/v1/auth/refresh", json={"refresh_token": new_refresh})
    assert after_logout.status_code == 401


def test_unconfigured_backend_and_exness_401_never_report_connected() -> None:
    client_unconf, _ = _build_mocked_app(lambda _r: httpx.Response(500), configured=False)
    tok = _register_and_get_tokens(client_unconf)["access_token"]
    res = client_unconf.post("/api/v1/exness/connect", headers={"Authorization": f"Bearer {tok}"})
    assert res.status_code == 200
    assert res.json()["connected"] is False
    assert res.json()["configured"] is False

    def handler_401(_r: httpx.Request) -> httpx.Response:
        return httpx.Response(401, json={"code": 1000, "error_message": "AUTH_INVALID_API_KEY"})

    client_401, _ = _build_mocked_app(handler_401)
    tok401 = _register_and_get_tokens(client_401)["access_token"]
    res401 = client_401.post("/api/v1/exness/connect", headers={"Authorization": f"Bearer {tok401}"})
    assert res401.status_code == 200
    assert res401.json()["connected"] is False
    assert res401.json()["exness_authenticated"] is False


def test_full_exness_flow_with_native_jwt_auth() -> None:
    op_counter = {"n": 0}

    def handler(req: httpx.Request) -> httpx.Response:
        if req.url.path == "/v1/trading/access-point":
            if req.url.host == "api.exness.com":
                return httpx.Response(503, json={"code": 2, "error_message": "SYSTEM_TEMPORARY_UNAVAILABLE"})
            return httpx.Response(200, json={"access_point": "https://ap1.exness.example", "account_id": "21000216242"})
        if req.url.path.endswith("/account"):
            return httpx.Response(
                200,
                json={
                    "account_id": "21000216242",
                    "account_name": "Demo Standard",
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
            op_counter["n"] += 1
            return httpx.Response(202, json={"operation_id": f"900{op_counter['n']}", "status": "accepted"})
        if "/positions/555001" in req.url.path and req.method == "DELETE":
            return httpx.Response(202, json={"operation_id": "9099", "status": "accepted"})
        if "/positions/555001" in req.url.path and req.method == "PATCH":
            return httpx.Response(202, json={"operation_id": "9100", "status": "accepted"})
        if req.url.path.endswith("/quotes"):
            return httpx.Response(
                200,
                json={"quotes": [{"instrument": "XAUUSDm", "bid": "2650.10", "ask": "2650.35", "spread_points": "25.0"}]},
            )
        if "/operations/" in req.url.path:
            return httpx.Response(200, json={"operation_id": req.url.path.split("/")[-1], "status": "confirmed"})
        if req.url.path.endswith("/deals"):
            return httpx.Response(
                200,
                json={"items": [{"deal_id": "d1", "instrument": "XAUUSDm", "side": "buy", "volume": "0.01", "price": "2650.10", "profit": "5.00"}]},
            )
        return httpx.Response(404)

    client, _ = _build_mocked_app(handler)
    tokens = _register_and_get_tokens(client)
    auth_headers = {"Authorization": f"Bearer {tokens['access_token']}"}

    conn = client.post("/api/v1/exness/connect", headers=auth_headers)
    assert conn.status_code == 200
    assert conn.json()["connected"] is True
    assert conn.json()["gateway_host"] == "api.exness-api.com"

    buy = client.post(
        "/api/v1/exness/orders/buy",
        headers=auth_headers,
        json={"instrument": "XAUUSD", "volume": 0.01, "idempotency_key": "idem-buy-test-001"},
    )
    assert buy.status_code == 200
    assert buy.json()["status"] == "confirmed"

    buy_replay = client.post(
        "/api/v1/exness/orders/buy",
        headers=auth_headers,
        json={"instrument": "XAUUSD", "volume": 0.01, "idempotency_key": "idem-buy-test-001"},
    )
    assert buy_replay.json()["operation_id"] == buy.json()["operation_id"]
    assert op_counter["n"] == 1

    cls = client.post(
        "/api/v1/exness/positions/555001/close",
        headers=auth_headers,
        json={"idempotency_key": "idem-close-test-001"},
    )
    assert cls.status_code == 200
    assert cls.json()["status"] == "confirmed"

    mod = client.patch(
        "/api/v1/exness/positions/555001",
        headers=auth_headers,
        json={"stop_loss_price": 2640.0, "take_profit_price": 2670.0, "idempotency_key": "idem-mod-test-001"},
    )
    assert mod.status_code == 200
    assert mod.json()["status"] == "confirmed"

    quotes = client.get("/api/v1/exness/quotes?instruments=XAUUSD", headers=auth_headers)
    assert quotes.status_code == 200
    assert quotes.json()["count"] == 1
    assert quotes.json()["items"][0]["bid"] == "2650.10"

    assert client.get("/api/v1/exness/deals?limit=10", headers=auth_headers).json()["count"] == 1
    assert client.get("/api/v1/exness/diagnostics", headers=auth_headers).json()["ok"] is True


def _generate_self_signed_cert_pem():
    import datetime as _dt
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import rsa
    from cryptography.x509.oid import NameOID

    private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    subject = issuer = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "securetoken.google.com")])
    now = _dt.datetime.now(_dt.timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(issuer)
        .public_key(private_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - _dt.timedelta(minutes=5))
        .not_valid_after(now + _dt.timedelta(days=1))
        .sign(private_key, hashes.SHA256())
    )
    return private_key, cert.public_bytes(serialization.Encoding.PEM).decode("utf-8")


def test_firebase_id_token_exchange_and_validation() -> None:
    import time as _time
    import jwt as _jwt
    from app.firebase_auth import FirebaseTokenVerifier

    priv_key, cert_pem = _generate_self_signed_cert_pem()
    verifier = FirebaseTokenVerifier(cert_fetcher=lambda: ({"kid-1": cert_pem}, 3600.0))
    project_id = "alertview-38nqk"

    def make_token(**overrides):
        now = int(_time.time())
        claims = {
            "iss": f"https://securetoken.google.com/{project_id}",
            "aud": project_id,
            "sub": "firebase-uid-123",
            "iat": now - 10,
            "auth_time": now - 10,
            "exp": now + 3600,
            "email": "trader@gmail.com",
            "email_verified": True,
            "name": "Google Trader",
            "firebase": {"sign_in_provider": "google.com"},
        }
        claims.update(overrides)
        return _jwt.encode(claims, priv_key, algorithm="RS256", headers={"kid": "kid-1"})

    settings = Settings(
        database_url="sqlite:///:memory:",
        jwt_secret_key="test-jwt-secret-key-at-least-32-chars-long-123456",
        firebase_project_id=project_id,
        allowed_user_emails=frozenset({"trader@gmail.com"}),
    )
    db = Database("sqlite:///:memory:")
    mock_client = httpx.AsyncClient(transport=httpx.MockTransport(lambda _r: httpx.Response(200, json={})))
    app = create_app(
        settings=settings,
        exness_service=ExnessApiService(settings, http_client=mock_client),
        database=db,
        firebase_verifier=verifier,
    )
    client = TestClient(app)

    # Valid Google-verified Firebase ID token exchanges for FastAPI rotating JWT pair
    ok_res = client.post("/api/v1/auth/firebase", json={"id_token": make_token()})
    assert ok_res.status_code == 200, ok_res.text
    body = ok_res.json()
    assert body["user"]["email"] == "trader@gmail.com"
    assert body["access_token"] and body["refresh_token"]

    # Password login must never work for Firebase-provisioned account
    pw_res = client.post("/api/v1/auth/login", json={"email": "trader@gmail.com", "password": "any-password"})
    assert pw_res.status_code == 401

    # Wrong audience rejected
    bad_aud = client.post("/api/v1/auth/firebase", json={"id_token": make_token(aud="other-project")})
    assert bad_aud.status_code == 401

    # Wrong issuer rejected
    bad_iss = client.post("/api/v1/auth/firebase", json={"id_token": make_token(iss="https://example.com/fake")})
    assert bad_iss.status_code == 401

    # Expired token rejected
    expired = client.post("/api/v1/auth/firebase", json={"id_token": make_token(exp=int(_time.time()) - 120)})
    assert expired.status_code == 401

    # Unverified email rejected
    unverified = client.post("/api/v1/auth/firebase", json={"id_token": make_token(email_verified=False)})
    assert unverified.status_code == 403

    # Non-allowlisted email rejected
    blocked = client.post("/api/v1/auth/firebase", json={"id_token": make_token(email="intruder@gmail.com")})
    assert blocked.status_code == 403

