# Side Candle Exness FastAPI Backend

Production-ready HTTPS gateway using **native JWT authentication (Argon2id password hashing + rotating refresh tokens)** and **SQLite / PostgreSQL** user storage. All Exness Trader API v1.0.2 credentials and Ed25519 request signing remain **strictly on the server** — zero broker keys ever live in the Android APK or Git repository.

## Required Environment Variables (Render / Cloud Run)

- `EXNESS_API_KEY` — Your rotated Exness API key
- `EXNESS_SECRET_HEX` — Your rotated 128-character hex Ed25519 secret key
- `EXNESS_ACCOUNT_ID` — Your numeric Exness account ID (e.g., `21000216242`)
- `JWT_SECRET_KEY` — Strong random 48+ character secret (`python3 -c "import secrets; print(secrets.token_urlsafe(48))"`)
- `DATABASE_URL` — PostgreSQL URL on Render (defaults to `sqlite:///./sidecandle.db` for local dev)
- `ALLOWED_USER_EMAILS` — *(Recommended)* Comma-separated email allowlist (e.g., `you@example.com`)
- `EXNESS_PRIMARY_GATEWAY` = `api.exness.com`
- `EXNESS_FALLBACK_GATEWAY` = `api.exness-api.com`

## Deploy on Render (Free Tier)

1. Connect your GitHub repository to a **New Web Service**.
2. Set **Root Directory** to `backend`.
3. Choose **Docker** runtime (uses `backend/Dockerfile` automatically).
4. Add the environment variables above.
5. Verify `GET https://<your-service>.onrender.com/health` returns `{"status":"ok","database_ok":true,"auth_mode":"jwt",...}`.

## Auth & Exness Endpoints

- `GET /health` — Server, DB, and Exness config status (no auth)
- `POST /api/v1/auth/register` — Register with Argon2id password hash, returns access + refresh JWT
- `POST /api/v1/auth/login` — Login, returns access + refresh JWT
- `POST /api/v1/auth/refresh` — Rotates refresh token (old token revoked)
- `POST /api/v1/auth/logout` — Revokes refresh token server-side
- `GET /api/v1/auth/me` — Current user profile (JWT Bearer)
- `POST /api/v1/exness/connect` — Verify Exness Host Discovery + Auth (JWT Bearer)
- `GET /api/v1/exness/status` — Current connection status (JWT Bearer)
- `GET /api/v1/exness/balance` — Account balance, positions & orders (JWT Bearer)
- `POST /api/v1/exness/orders/buy` & `/sell` — Execute order with `HTTP 202` polling (JWT Bearer)
- `POST /api/v1/exness/positions/{id}/close` — Close position (JWT Bearer)
- `GET /api/v1/exness/deals` — Recent deals history (JWT Bearer)
- `GET /api/v1/exness/diagnostics` — Multi-step connection diagnostics (JWT Bearer)

## Run Automated Tests Locally

```bash
cd backend
pip install -r requirements-dev.txt
pytest -v
```
