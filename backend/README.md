# Side Candle Exness FastAPI Backend

Production-ready HTTPS gateway that keeps all Exness Trader API v1.0.2 credentials and Ed25519 request signing **strictly on the server** — zero broker keys ever live in the Android APK or Git repository.

## Deploy to Google Cloud Run (with Secret Manager)

1. Rotate any previously shared Exness API key in **Exness Personal Area → Key Management**.
2. Store secrets in Google Cloud Secret Manager:
   ```bash
   printf '%s' "YOUR_ROTATED_EXNESS_API_KEY" | gcloud secrets create EXNESS_API_KEY --data-file=-
   printf '%s' "YOUR_ROTATED_128_HEX_SECRET" | gcloud secrets create EXNESS_SECRET_HEX --data-file=-
   ```
3. Deploy from `/backend`:
   ```bash
   gcloud run deploy sidecandle-exness-api \
     --source . \
     --region asia-east1 \
     --allow-unauthenticated \
     --set-env-vars="EXNESS_ACCOUNT_ID=21000216242,EXNESS_PRIMARY_GATEWAY=api.exness.com,EXNESS_FALLBACK_GATEWAY=api.exness-api.com,ALLOWED_USER_EMAILS=you@example.com" \
     --set-secrets="EXNESS_API_KEY=EXNESS_API_KEY:latest,EXNESS_SECRET_HEX=EXNESS_SECRET_HEX:latest"
   ```
   *(All `/api/v1/exness/*` endpoints enforce Firebase ID Token verification even when Cloud Run allows unauthenticated ingress for mobile HTTPS access.)*
4. Copy the generated `https://...a.run.app` URL into Side Candle → **Exness API** → **Backend URL**, sign in with Google, and tap **Connect Account**.

> **IP Whitelist Note:** If you enable IP Whitelist on your Exness API key, attach a static Cloud NAT outbound IP to your Cloud Run service and add that IP in Exness Key Management.

## Run Automated Tests Locally

```bash
cd backend
pip install -r requirements-dev.txt
pytest -v
```
