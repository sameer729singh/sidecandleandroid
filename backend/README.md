# Side Candle Exness FastAPI Backend

Production-ready HTTPS gateway using **native JWT authentication (Argon2id password hashing + rotating refresh tokens)** and **SQLite / PostgreSQL** user storage. All Exness Trader API v1.0.2 credentials and Ed25519 request signing remain **strictly on the server** — zero broker keys ever live in the Android APK or Git repository.

## Required Environment Variables (Supabase Secrets)

- `EXNESS_API_KEY` — Your rotated Exness API key
- `EXNESS_SECRET_HEX` — Your rotated 128-character hex Ed25519 secret key
- `EXNESS_ACCOUNT_ID` — Your numeric Exness account ID (e.g., `21000216242`)
- `JWT_SECRET_KEY` — Strong random 48+ character secret (`python3 -c "import secrets; print(secrets.token_urlsafe(48))"`)
- `FIREBASE_PROJECT_ID` — Your Firebase Project ID (e.g., `alertview-38nqk`)
- `ALLOWED_USER_EMAILS` — *(Recommended)* Comma-separated email allowlist (e.g., `you@example.com`)
- `EXNESS_PRIMARY_GATEWAY` = `api.exness.com`
- `EXNESS_FALLBACK_GATEWAY` = `api.exness-api.com`

## Deploy on Supabase

1. See `supabase/README.md` for full setup using `supabase/config.toml`, `supabase/functions/api/`, and `supabase/migrations/`.
2. Set secrets with `supabase secrets set ...` and deploy with `supabase functions deploy api --no-verify-jwt`.
3. Verify `GET https://<your-project-ref>.supabase.co/functions/v1/api/health` returns `{"status":"ok","database_ok":true,"auth_mode":"firebase_jwt",...}`.
4. Note: Supabase Edge Functions are short-lived HTTPS endpoints and do not proxy persistent Exness WebSockets (`/api/v1/exness/ws/quotes` returns `501`). The Android app automatically falls back to fast REST `/quotes` polling.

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
