"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const {
  createHandler,
  signExnessRequest,
  validateSecretKeyHex128,
  validateRemoteHttpsUrl,
  scrubSecrets,
  createFirebaseVerifier,
} = require("./api");

function makeEd25519Hex128() {
  const { privateKey, publicKey } = crypto.generateKeyPairSync("ed25519");
  const privDer = privateKey.export({ format: "der", type: "pkcs8" });
  const pubDer = publicKey.export({ format: "der", type: "spki" });
  const seed = privDer.subarray(privDer.length - 32);
  const pubRaw = pubDer.subarray(pubDer.length - 32);
  return { hex128: Buffer.concat([seed, pubRaw]).toString("hex"), publicKey };
}

function makeRsaIdToken(privateKey, claims, kid = "kid-1") {
  const b64 = (obj) =>
    Buffer.from(JSON.stringify(obj), "utf8").toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  const header = b64({ alg: "RS256", typ: "JWT", kid });
  const payload = b64(claims);
  const signer = crypto.createSign("RSA-SHA256");
  signer.update(`${header}.${payload}`);
  signer.end();
  const sig = signer.sign(privateKey).toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  return `${header}.${payload}.${sig}`;
}

test("Ed25519 signing and validation match Exness v1.0.2 format", () => {
  const { hex128, publicKey } = makeEd25519Hex128();
  assert.equal(validateSecretKeyHex128(hex128).ok, true);
  assert.equal(validateSecretKeyHex128("deadbeef").ok, false);

  const signed = signExnessRequest({
    apiKey: "exnsk-test-key",
    secretHex: hex128,
    method: "GET",
    pathAndQuery: "/v1/trading/access-point?account_id=21000216242",
    timestampMs: 1773656070123,
  });
  const payloadBytes = Buffer.from(signed.headers["EXN-DATA"], "base64url");
  const sigBytes = Buffer.from(signed.headers["EXN-SIGN"], "base64url");
  assert.equal(crypto.verify(null, payloadBytes, publicKey, sigBytes), true);
});

test("URL validation blocks HTTP, localhost, and private IPs; scrubber redacts keys", () => {
  assert.equal(validateRemoteHttpsUrl("api.exness.com"), "https://api.exness.com");
  assert.throws(() => validateRemoteHttpsUrl("http://api.exness.com"));
  assert.throws(() => validateRemoteHttpsUrl("https://127.0.0.1"));
  assert.throws(() => validateRemoteHttpsUrl("https://192.168.1.5"));
  const scrubbed = scrubSecrets("bad key exnsk-1234567890abcdef and Authorization: Bearer secret123");
  assert.ok(!scrubbed.includes("1234567890abcdef"));
  assert.ok(!scrubbed.includes("secret123"));
});

test("health, Firebase token exchange, refresh, and Exness quotes work end-to-end", async () => {
  const { hex128 } = makeEd25519Hex128();
  const { privateKey: rsaPriv, publicKey: rsaPub } = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
  const pubPem = rsaPub.export({ type: "spki", format: "pem" });

  const mockFetch = async (url) => {
    const u = String(url);
    if (u.includes("securetoken@system.gserviceaccount.com")) {
      return new Response(JSON.stringify({ "kid-1": pubPem }), {
        status: 200,
        headers: { "Content-Type": "application/json", "Cache-Control": "max-age=3600" },
      });
    }
    if (u.includes("/v1/trading/access-point")) {
      return new Response(JSON.stringify({ access_point: "https://ap.exness.com" }), { status: 200 });
    }
    if (u.includes("/quotes")) {
      return new Response(JSON.stringify({ items: [{ instrument: "XAUUSD", bid: "3616.10", ask: "3616.35" }] }), { status: 200 });
    }
    return new Response(JSON.stringify({ detail: "not mocked" }), { status: 404 });
  };

  const handler = createHandler({
    env: {
      EXNESS_API_KEY: "exnsk-mock-key-123",
      EXNESS_SECRET_HEX: hex128,
      EXNESS_ACCOUNT_ID: "21000216242",
      JWT_SECRET_KEY: "test-jwt-secret-key-at-least-32-chars-long-999",
      FIREBASE_PROJECT_ID: "alertview-38nqk",
      ALLOWED_USER_EMAILS: "trader@gmail.com",
    },
    fetchImpl: mockFetch,
    firebaseVerifier: createFirebaseVerifier(mockFetch),
  });

  const health = await handler({ httpMethod: "GET", path: "/health" });
  assert.equal(health.statusCode, 200);
  assert.equal(JSON.parse(health.body).auth_mode, "firebase_jwt");

  const now = Math.floor(Date.now() / 1000);
  const validIdToken = makeRsaIdToken(rsaPriv, {
    iss: "https://securetoken.google.com/alertview-38nqk",
    aud: "alertview-38nqk",
    sub: "fb-uid-1",
    iat: now - 10,
    auth_time: now - 10,
    exp: now + 3600,
    email: "trader@gmail.com",
    email_verified: true,
    name: "Trader",
  });
  const exchange = await handler({
    httpMethod: "POST",
    path: "/api/v1/auth/firebase",
    body: JSON.stringify({ id_token: validIdToken }),
  });
  assert.equal(exchange.statusCode, 200);
  const tokens = JSON.parse(exchange.body);
  assert.ok(tokens.access_token);
  assert.ok(tokens.refresh_token);

  const denied = await handler({
    httpMethod: "POST",
    path: "/api/v1/auth/firebase",
    body: JSON.stringify({
      id_token: makeRsaIdToken(rsaPriv, {
        iss: "https://securetoken.google.com/alertview-38nqk",
        aud: "alertview-38nqk",
        sub: "fb-uid-2",
        iat: now - 10,
        exp: now + 3600,
        email: "other@gmail.com",
        email_verified: true,
      }),
    }),
  });
  assert.equal(denied.statusCode, 403);

  const quotes = await handler({
    httpMethod: "GET",
    path: "/.netlify/functions/api/api/v1/exness/quotes",
    queryStringParameters: { instruments: "XAUUSD" },
    headers: { authorization: `Bearer ${tokens.access_token}` },
  });
  assert.equal(quotes.statusCode, 200);
  assert.equal(JSON.parse(quotes.body).items[0].bid, "3616.10");

  const ws = await handler({ httpMethod: "GET", path: "/api/v1/exness/ws/quotes" });
  assert.equal(ws.statusCode, 501);
});
