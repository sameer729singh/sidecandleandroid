import assert from "node:assert/strict";
import test from "node:test";
import {
  createFirebaseVerifier,
  createHandler,
  scrubSecrets,
  signExnessRequest,
  validateRemoteHttpsUrl,
  validateSecretKeyHex128,
} from "./handler.mjs";

function bytesToHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

function b64urlEncode(input) {
  const bytes = input instanceof Uint8Array ? input : new TextEncoder().encode(String(input));
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function b64urlDecode(str) {
  const norm = str.replace(/-/g, "+").replace(/_/g, "/");
  const bin = atob(norm + "=".repeat((4 - (norm.length % 4)) % 4));
  return Uint8Array.from(bin, (c) => c.charCodeAt(0));
}

async function generateEd25519Hex128() {
  const kp = await crypto.subtle.generateKey("Ed25519", true, ["sign", "verify"]);
  const pkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", kp.privateKey));
  const seed = pkcs8.slice(pkcs8.length - 32);
  const jwk = await crypto.subtle.exportKey("jwk", kp.publicKey);
  const pub = b64urlDecode(jwk.x);
  const combined = new Uint8Array(64);
  combined.set(seed, 0);
  combined.set(pub, 32);
  return { secretHex: bytesToHex(combined), publicKey: kp.publicKey };
}

test("Ed25519 signing and validation match Exness v1.0.2 format", async () => {
  const { secretHex, publicKey } = await generateEd25519Hex128();
  const valid = await validateSecretKeyHex128(secretHex);
  assert.equal(valid.ok, true);

  const badHex = secretHex.slice(0, 126) + (secretHex.endsWith("00") ? "ff" : "00");
  const mismatch = await validateSecretKeyHex128(badHex);
  assert.equal(mismatch.ok, false);

  const signed = await signExnessRequest({
    apiKey: "exnsk-testkey12345",
    secretHex,
    method: "GET",
    pathAndQuery: "/v1/trading/access-point?account_id=21000216242",
    timestampMs: 1700000000000,
  });
  assert.equal(signed.headers["EXN-SIGN-VERSION"], "1");
  assert.equal(signed.headers["EXN-IDEMPOTENCY-KEY"], "");

  const verified = await crypto.subtle.verify(
    { name: "Ed25519" },
    publicKey,
    b64urlDecode(signed.headers["EXN-SIGN"]),
    b64urlDecode(signed.headers["EXN-DATA"]),
  );
  assert.equal(verified, true);
});

test("URL validation blocks HTTP, localhost, and private IPs; scrubber redacts keys and Bearer tokens", () => {
  assert.equal(validateRemoteHttpsUrl("https://api.exness.com/"), "https://api.exness.com");
  assert.throws(() => validateRemoteHttpsUrl("http://api.exness.com"));
  assert.throws(() => validateRemoteHttpsUrl("https://localhost:8000"));
  assert.throws(() => validateRemoteHttpsUrl("https://127.0.0.1"));
  assert.throws(() => validateRemoteHttpsUrl("https://192.168.1.10"));

  const scrubbed = scrubSecrets(
    `Failed exnsk-abcd123456 sb_secret_fake123456 key=${"a".repeat(128)} Authorization: Bearer secret123 apikey: tok999`,
  );
  assert.ok(!scrubbed.includes("abcd123456"));
  assert.ok(!scrubbed.includes("fake123456"));
  assert.ok(!scrubbed.includes("a".repeat(64)));
  assert.ok(!scrubbed.includes("secret123"));
  assert.ok(!scrubbed.includes("tok999"));
});

test("Firebase RS256 JWK verifier validates real signed tokens and enforces claims", async () => {
  const kp = await crypto.subtle.generateKey(
    {
      name: "RSASSA-PKCS1-v1_5",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    true,
    ["sign", "verify"],
  );
  const pubJwk = await crypto.subtle.exportKey("jwk", kp.publicKey);
  pubJwk.kid = "test-kid-1";
  pubJwk.alg = "RS256";
  pubJwk.use = "sig";

  const mockFetch = async () =>
    new Response(JSON.stringify({ keys: [pubJwk] }), {
      status: 200,
      headers: { "Content-Type": "application/json", "Cache-Control": "public, max-age=3600" },
    });
  const verify = createFirebaseVerifier(mockFetch);

  const nowSec = Math.floor(Date.now() / 1000);
  const headerB64 = b64urlEncode(JSON.stringify({ alg: "RS256", kid: "test-kid-1", typ: "JWT" }));
  const payloadB64 = b64urlEncode(
    JSON.stringify({
      aud: "alertview-38nqk",
      iss: "https://securetoken.google.com/alertview-38nqk",
      sub: "uid-42",
      email: "trader@gmail.com",
      email_verified: true,
      name: "Trader",
      iat: nowSec - 10,
      auth_time: nowSec - 10,
      exp: nowSec + 3600,
    }),
  );
  const sig = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    kp.privateKey,
    new TextEncoder().encode(`${headerB64}.${payloadB64}`),
  );
  const idToken = `${headerB64}.${payloadB64}.${b64urlEncode(new Uint8Array(sig))}`;

  const identity = await verify(idToken, "alertview-38nqk");
  assert.equal(identity.id, "uid-42");
  assert.equal(identity.email, "trader@gmail.com");

  await assert.rejects(() => verify(idToken, "wrong-project"), /audience or issuer/);
});

test("health, Firebase exchange, allowlist, Exness quotes, and WS 501 work under /functions/v1/api", async () => {
  const { secretHex } = await generateEd25519Hex128();
  const envMap = {
    EXNESS_API_KEY: "exnsk-demo123456",
    EXNESS_SECRET_HEX: secretHex,
    EXNESS_ACCOUNT_ID: "21000216242",
    JWT_SECRET_KEY: "j".repeat(48),
    FIREBASE_PROJECT_ID: "alertview-38nqk",
    ALLOWED_USER_EMAILS: "trader@gmail.com",
  };
  const mockFetch = async (url) => {
    if (String(url).includes("/v1/trading/access-point")) {
      return new Response(JSON.stringify({ access_point: "https://ap.exness.com" }), { status: 200 });
    }
    if (String(url).includes("/v1/market-data/accounts/")) {
      return new Response(
        JSON.stringify({ quotes: [{ instrument: "EURUSD", bid: "1.1001", ask: "1.1003", spread: "2" }] }),
        { status: 200 },
      );
    }
    return new Response("{}", { status: 404 });
  };
  const handle = createHandler({
    getEnv: (k) => envMap[k] || "",
    fetchImpl: mockFetch,
    firebaseVerifier: async (tok) => {
      if (tok === "blocked-token") {
        return { id: "u-bad", email: "intruder@gmail.com", full_name: "No" };
      }
      return { id: "u-ok", email: "trader@gmail.com", full_name: "Alex" };
    },
  });

  // Health under Supabase Edge Function URL prefix
  const healthRes = await handle(new Request("https://abc.supabase.co/functions/v1/api/health"));
  assert.equal(healthRes.status, 200);
  const health = await healthRes.json();
  assert.equal(health.status, "ok");
  assert.equal(health.auth_mode, "firebase_jwt");
  assert.equal(health.exness_configured, true);

  // Blocked email denied
  const blockedRes = await handle(
    new Request("https://abc.supabase.co/functions/v1/api/api/v1/auth/firebase", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ id_token: "blocked-token" }),
    }),
  );
  assert.equal(blockedRes.status, 403);

  // Valid exchange -> JWT pair
  const authRes = await handle(
    new Request("https://abc.supabase.co/functions/v1/api/api/v1/auth/firebase", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ id_token: "ok-token" }),
    }),
  );
  assert.equal(authRes.status, 200);
  const tokens = await authRes.json();
  assert.ok(tokens.access_token && tokens.refresh_token);

  // Refresh works
  const refreshRes = await handle(
    new Request("https://abc.supabase.co/functions/v1/api/api/v1/auth/refresh", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ refresh_token: tokens.refresh_token }),
    }),
  );
  assert.equal(refreshRes.status, 200);

  // Quotes work
  const quotesRes = await handle(
    new Request("https://abc.supabase.co/functions/v1/api/api/v1/exness/quotes?instruments=EURUSD", {
      headers: { Authorization: `Bearer ${tokens.access_token}` },
    }),
  );
  assert.equal(quotesRes.status, 200);
  const quotes = await quotesRes.json();
  assert.equal(quotes.count, 1);
  assert.equal(quotes.items[0].instrument, "EURUSD");

  // WebSocket endpoint explicitly returns 501
  const wsRes = await handle(
    new Request("https://abc.supabase.co/functions/v1/api/api/v1/exness/ws/quotes"),
  );
  assert.equal(wsRes.status, 501);
});
