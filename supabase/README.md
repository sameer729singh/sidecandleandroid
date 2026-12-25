# Side Candle Supabase Backend

Zero-dependency **Supabase Edge Function** (`supabase/functions/api`) paired with a **PostgreSQL migration** (Row Level Security enabled). All Exness Trader API v1.0.2 credentials and Ed25519 request signing remain strictly inside **Supabase Edge Function Secrets** — zero broker keys ever live in the Android APK, GitHub, or database tables.

## Required Supabase Secrets

Set these in **Supabase Dashboard → Project Settings → Edge Functions → Secrets** (or via CLI):

```bash
supabase secrets set \
  EXNESS_API_KEY="your_rotated_exness_api_key" \
  EXNESS_SECRET_HEX="your_rotated_128_hex_ed25519_key" \
  EXNESS_ACCOUNT_ID="21000216242" \
  JWT_SECRET_KEY="$(python3 -c 'import secrets; print(secrets.token_urlsafe(48))')" \
  FIREBASE_PROJECT_ID="alertview-38nqk" \
  SUPABASE_URL="https://qraboebvtempzlwyghxp.supabase.co" \
  SUPABASE_SECRET_KEY="your_rotated_supabase_secret_key" \
  ALLOWED_USER_EMAILS="you@gmail.com"
```

Optional overrides:
- `EXNESS_PRIMARY_GATEWAY` (default `api.exness.com`)
- `EXNESS_FALLBACK_GATEWAY` (default `api.exness-api.com`)
- `SUPABASE_JWKS_URL` = `https://qraboebvtempzlwyghxp.supabase.co/auth/v1/.well-known/jwks.json` *(only needed if switching from Firebase Google Sign-In to Supabase Auth)*

> **Note on `@supabase/server`**: This Edge Function runs on Deno 2 (no `npm install` needed in this Android repo). If you later add endpoints authenticated with Supabase Auth instead of Firebase Google Sign-In, import it directly via `import { withSupabase } from "npm:@supabase/server@1";`.

## Deploy

```bash
# 1. Login and link your Supabase project
supabase login
supabase link --project-ref qraboebvtempzlwyghxp

# 2. (Optional) Apply the Postgres schema with RLS enabled
supabase db push

# 3. Deploy the API Edge Function (--no-verify-jwt lets our Firebase RS256 verifier run)
supabase functions deploy api --no-verify-jwt
```

Your backend HTTPS URL for Side Candle is:
```
https://qraboebvtempzlwyghxp.supabase.co/functions/v1/api
```

Verify health:
```bash
curl https://qraboebvtempzlwyghxp.supabase.co/functions/v1/api/health
```

> **WebSocket Note**: Supabase Edge Functions are short-lived HTTPS endpoints and do not proxy persistent Exness WebSockets (`/api/v1/exness/ws/quotes` returns `501`). Side Candle's Android app automatically falls back to fast REST `/quotes` polling.

## Run Automated Tests Locally (Node 22+)

```bash
node --test supabase/functions/api/handler.test.mjs
```
