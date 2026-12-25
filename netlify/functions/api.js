/**
 * Side Candle Exness Netlify Function — Zero-dependency Node.js 22+ serverless gateway.
 *
 * Implements:
 *   - GET  / and GET /health
 *   - POST /api/v1/auth/firebase   (verifies Firebase RS256 ID token -> HS256 JWT pair)
 *   - POST /api/v1/auth/refresh    (validates refresh JWT -> fresh HS256 JWT pair)
 *   - POST /api/v1/auth/logout
 *   - GET  /api/v1/auth/me
 *   - POST /api/v1/exness/connect
 *   - GET  /api/v1/exness/status
 *   - GET  /api/v1/exness/balance
 *   - GET  /api/v1/exness/quotes
 *   - GET  /api/v1/exness/deals
 *   - GET  /api/v1/exness/diagnostics
 *   - POST /api/v1/exness/orders/buy
 *   - POST /api/v1/exness/orders/sell
 *   - POST /api/v1/exness/positions/{position_id}/close
 *   - PATCH /api/v1/exness/positions/{position_id}
 *
 * Note: Netlify Functions are stateless HTTPS endpoints and do not support persistent
 * WebSockets. The Android app automatically falls back to fast REST /quotes polling.
 */

"use strict";

const crypto = require("crypto");

const SIGN_VERSION = 1;
const EMPTY_BODY_SHA256_B64URL = "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU";
const FIREBASE_CERTS_URL =
  "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com";
const ED25519_PKCS8_PREFIX = Buffer.from("302e020100300506032b657004220420", "hex");
const HEX128_RE = /^[0-9a-fA-F]{128}$/;
const NUMERIC_ID_RE = /^[0-9]{1,20}$/;
const IDEMPOTENCY_RE = /^[A-Za-z0-9._~-]{5,128}$/;
const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

// ── Secret redaction & encoding helpers ───────────────────────────────────────

function scrubSecrets(raw) {
  if (!raw) return "";
  return String(raw)
    .replace(/exnsk-[A-Za-z0-9_-]{6,}/gi, "exnsk-[REDACTED]")
    .replace(/\b[0-9a-fA-F]{64,128}\b/g, "[SECRET_REDACTED]")
    .replace(/(EXN-(?:API-KEY|SIGN|DATA)|Authorization)\s*[:=]\s*(?:Bearer\s+)?[^\s,;]+/gi, "$1=[REDACTED]");
}

function b64urlEncode(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(String(input), "utf8");
  return buf.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function b64urlDecode(str) {
  const normalized = String(str).replace(/-/g, "+").replace(/_/g, "/");
  const pad = "=".repeat((4 - (normalized.length % 4)) % 4);
  return Buffer.from(normalized + pad, "base64");
}

function sha256B64Url(bodyBuf) {
  if (!bodyBuf || bodyBuf.length === 0) return EMPTY_BODY_SHA256_B64URL;
  return b64urlEncode(crypto.createHash("sha256").update(bodyBuf).digest());
}

function generateIdempotencyKey(prefix = "sc") {
  const cleanPrefix = String(prefix).replace(/[^A-Za-z0-9._~-]/g, "").slice(0, 16) || "sc";
  return `${cleanPrefix}-${Date.now()}-${crypto.randomBytes(8).toString("hex")}`.slice(0, 128);
}

function isPrivateOrLoopbackHost(hostname) {
  const host = String(hostname || "").toLowerCase();
  if (!host || host === "localhost" || host.endsWith(".local") || host.endsWith(".localhost") || host === "::1") {
    return true;
  }
  const ipv4Match = host.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (ipv4Match) {
    const octets = ipv4Match.slice(1).map((n) => Number(n));
    if (octets.some((n) => n < 0 || n > 255)) return true;
    const [a, b] = octets;
    if (a === 0 || a === 10 || a === 127) return true;
    if (a === 169 && b === 254) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 168) return true;
  }
  return false;
}

function validateRemoteHttpsUrl(rawUrl) {
  const trimmed = String(rawUrl || "").trim().replace(/\/+$/, "");
  if (!trimmed) throw new Error("URL must not be empty.");
  const withScheme = /^https?:\/\//i.test(trimmed) ? trimmed : `https://${trimmed}`;
  const parsed = new URL(withScheme);
  if (parsed.protocol !== "https:") throw new Error("Only HTTPS URLs are permitted for Exness upstream requests.");
  if (isPrivateOrLoopbackHost(parsed.hostname)) {
    throw new Error("Private or loopback hosts are not permitted for Exness upstream requests.");
  }
  const portPart = parsed.port && parsed.port !== "443" ? `:${parsed.port}` : "";
  return `https://${parsed.hostname.toLowerCase()}${portPart}`;
}

function validateSecretKeyHex128(secretHex) {
  const clean = String(secretHex || "").trim();
  if (!HEX128_RE.test(clean)) {
    return { ok: false, message: `EXNESS_SECRET_HEX must be exactly 128 hexadecimal characters (got ${clean.length}).` };
  }
  try {
    const raw = Buffer.from(clean, "hex");
    const seed = raw.subarray(0, 32);
    const expectedPub = raw.subarray(32);
    const privKey = crypto.createPrivateKey({
      key: Buffer.concat([ED25519_PKCS8_PREFIX, seed]),
      format: "der",
      type: "pkcs8",
    });
    const pubDer = crypto.createPublicKey(privKey).export({ type: "spki", format: "der" });
    const derivedPub = pubDer.subarray(pubDer.length - 32);
    if (!derivedPub.equals(expectedPub)) {
      return { ok: false, message: "EXNESS_SECRET_HEX checksum mismatch: public key half does not match Ed25519 seed." };
    }
    return { ok: true, privateKey: privKey };
  } catch {
    return { ok: false, message: "EXNESS_SECRET_HEX could not be parsed as a valid Ed25519 key pair." };
  }
}

function signExnessRequest({ apiKey, secretHex, method, pathAndQuery, bodyBytes = Buffer.alloc(0), idempotencyKey = "", timestampMs = Date.now() }) {
  const cleanKey = String(apiKey || "").trim();
  const cleanHex = String(secretHex || "").trim().toLowerCase();
  const cleanMethod = String(method || "GET").trim().toUpperCase();
  const cleanPath = pathAndQuery.startsWith("/") ? pathAndQuery : `/${pathAndQuery}`;

  if (!cleanKey) throw new Error("EXNESS_API_KEY must not be empty.");
  const validated = validateSecretKeyHex128(cleanHex);
  if (!validated.ok) throw new Error(validated.message);

  if (cleanMethod === "GET" || cleanMethod === "HEAD") {
    if (idempotencyKey !== "") throw new Error(`EXN-IDEMPOTENCY-KEY must be empty for ${cleanMethod} requests.`);
  } else if (!IDEMPOTENCY_RE.test(idempotencyKey)) {
    throw new Error(`EXN-IDEMPOTENCY-KEY must match [A-Za-z0-9._~-]{5,128} for ${cleanMethod} requests.`);
  }

  const payloadJson = JSON.stringify({
    api_key: cleanKey,
    idempotency_key: idempotencyKey,
    timestamp: Math.trunc(timestampMs),
    sign_version: SIGN_VERSION,
    method: cleanMethod,
    path: cleanPath,
    body_hash: sha256B64Url(bodyBytes),
  });
  const payloadBytes = Buffer.from(payloadJson, "utf8");
  const sig = crypto.sign(null, payloadBytes, validated.privateKey);

  return {
    headers: {
      "EXN-API-KEY": cleanKey,
      "EXN-IDEMPOTENCY-KEY": idempotencyKey,
      "EXN-TIMESTAMP": String(Math.trunc(timestampMs)),
      "EXN-SIGN-VERSION": String(SIGN_VERSION),
      "EXN-DATA": b64urlEncode(payloadBytes),
      "EXN-SIGN": b64urlEncode(sig),
    },
    payloadJson,
  };
}

// ── HS256 JWT helpers ─────────────────────────────────────────────────────────

function signJwtHs256(claims, secret) {
  const header = b64urlEncode(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = b64urlEncode(JSON.stringify(claims));
  const data = `${header}.${payload}`;
  const sig = b64urlEncode(crypto.createHmac("sha256", secret).update(data).digest());
  return `${data}.${sig}`;
}

function verifyJwtHs256(token, secret, expectedType) {
  const parts = String(token || "").trim().split(".");
  if (parts.length !== 3) throw Object.assign(new Error("Invalid JWT format."), { statusCode: 401 });
  const [headerB64, payloadB64, sigB64] = parts;
  const header = JSON.parse(b64urlDecode(headerB64).toString("utf8"));
  if (header.alg !== "HS256") throw Object.assign(new Error("Unsupported JWT algorithm."), { statusCode: 401 });
  const expectedSig = b64urlEncode(crypto.createHmac("sha256", secret).update(`${headerB64}.${payloadB64}`).digest());
  const a = Buffer.from(sigB64);
  const b = Buffer.from(expectedSig);
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) {
    throw Object.assign(new Error("Invalid token signature. Please sign in again."), { statusCode: 401 });
  }
  const claims = JSON.parse(b64urlDecode(payloadB64).toString("utf8"));
  const nowSec = Math.floor(Date.now() / 1000);
  if (claims.type !== expectedType) throw Object.assign(new Error(`Expected a ${expectedType} token.`), { statusCode: 401 });
  if (!claims.exp || nowSec >= Number(claims.exp)) {
    throw Object.assign(new Error("Token expired. Please sign in again."), { statusCode: 401 });
  }
  if (!claims.sub || !claims.email) throw Object.assign(new Error("Malformed token claims."), { statusCode: 401 });
  return claims;
}

function issueTokenPair(user, cfg) {
  const nowSec = Math.floor(Date.now() / 1000);
  const accessTtl = Math.max(300, cfg.accessTokenExpireMinutes * 60);
  const refreshTtl = Math.max(86400, cfg.refreshTokenExpireDays * 86400);
  const accessToken = signJwtHs256(
    {
      sub: user.id,
      email: user.email,
      name: user.full_name,
      type: "access",
      jti: crypto.randomBytes(16).toString("hex"),
      iat: nowSec,
      exp: nowSec + accessTtl,
    },
    cfg.jwtSecretKey
  );
  const refreshToken = signJwtHs256(
    {
      sub: user.id,
      email: user.email,
      name: user.full_name,
      type: "refresh",
      jti: crypto.randomBytes(16).toString("hex"),
      iat: nowSec,
      exp: nowSec + refreshTtl,
    },
    cfg.jwtSecretKey
  );
  return {
    access_token: accessToken,
    refresh_token: refreshToken,
    token_type: "bearer",
    expires_in_seconds: accessTtl,
    refresh_expires_in_seconds: refreshTtl,
    user: { id: user.id, email: user.email, full_name: user.full_name || "" },
  };
}

// ── Firebase ID Token RS256 verification ──────────────────────────────────────

function createFirebaseVerifier(fetchImpl = fetch) {
  let cachedCerts = {};
  let expiresAtMs = 0;
  let lastFetchMs = 0;

  async function getCert(kid) {
    const now = Date.now();
    if (cachedCerts[kid] && now < expiresAtMs) return cachedCerts[kid];
    const shouldRefresh = !Object.keys(cachedCerts).length || now >= expiresAtMs || now - lastFetchMs >= 60_000;
    if (!shouldRefresh) return cachedCerts[kid] || null;

    const res = await fetchImpl(FIREBASE_CERTS_URL, { headers: { Accept: "application/json" } });
    if (!res.ok) throw Object.assign(new Error("Unable to verify Google Sign-In right now."), { statusCode: 503 });
    const data = await res.json();
    if (!data || typeof data !== "object") {
      throw Object.assign(new Error("Google public certificate response was invalid."), { statusCode: 503 });
    }
    const maxAgeMatch = String(res.headers.get("cache-control") || "").match(/max-age=(\d+)/);
    const ttlSec = maxAgeMatch ? Math.max(300, Math.min(86400, Number(maxAgeMatch[1]))) : 3600;
    cachedCerts = data;
    lastFetchMs = now;
    expiresAtMs = now + ttlSec * 1000;
    return cachedCerts[kid] || null;
  }

  return async function verifyFirebaseIdToken(rawToken, projectId) {
    const expectedProject = String(projectId || "").trim();
    if (!expectedProject) {
      throw Object.assign(new Error("Server FIREBASE_PROJECT_ID is not configured in Netlify environment variables."), { statusCode: 503 });
    }
    const parts = String(rawToken || "").trim().split(".");
    if (parts.length !== 3) throw Object.assign(new Error("Malformed Firebase ID token."), { statusCode: 401 });
    const [headerB64, payloadB64, sigB64] = parts;
    let header;
    let claims;
    try {
      header = JSON.parse(b64urlDecode(headerB64).toString("utf8"));
      claims = JSON.parse(b64urlDecode(payloadB64).toString("utf8"));
    } catch {
      throw Object.assign(new Error("Malformed Firebase ID token JSON."), { statusCode: 401 });
    }
    if (header.alg !== "RS256" || !header.kid) {
      throw Object.assign(new Error("Invalid Firebase ID token algorithm or key ID."), { statusCode: 401 });
    }
    const certPem = await getCert(String(header.kid));
    if (!certPem) throw Object.assign(new Error("Firebase ID token key ID is not recognized."), { statusCode: 401 });

    const verifier = crypto.createVerify("RSA-SHA256");
    verifier.update(`${headerB64}.${payloadB64}`);
    verifier.end();
    const validSig = verifier.verify(certPem, b64urlDecode(sigB64));
    if (!validSig) throw Object.assign(new Error("Firebase ID token signature verification failed."), { statusCode: 401 });

    const nowSec = Math.floor(Date.now() / 1000);
    if (claims.aud !== expectedProject || claims.iss !== `https://securetoken.google.com/${expectedProject}`) {
      throw Object.assign(new Error("Firebase ID token audience or issuer mismatch."), { statusCode: 401 });
    }
    if (!claims.exp || nowSec >= Number(claims.exp) + 30) {
      throw Object.assign(new Error("Firebase ID token expired. Please sign in with Google again."), { statusCode: 401 });
    }
    if (!claims.iat || Number(claims.iat) > nowSec + 60) {
      throw Object.assign(new Error("Firebase ID token issued-at claim is invalid."), { statusCode: 401 });
    }
    if (claims.auth_time !== undefined && Number(claims.auth_time) > nowSec + 60) {
      throw Object.assign(new Error("Firebase ID token auth_time is in the future."), { statusCode: 401 });
    }
    const uid = String(claims.sub || "").trim();
    if (!uid || uid.length > 128) throw Object.assign(new Error("Invalid Firebase ID token subject."), { statusCode: 401 });
    const email = String(claims.email || "").trim().toLowerCase();
    if (!email || !EMAIL_RE.test(email) || claims.email_verified !== true) {
      throw Object.assign(new Error("A verified Google email address is required to sign in."), { statusCode: 403 });
    }
    return {
      id: uid,
      email,
      full_name: String(claims.name || "").trim().slice(0, 120),
    };
  };
}

// ── Response & config helpers ─────────────────────────────────────────────────

function loadConfig(env) {
  const allowRaw = String(env.ALLOWED_USER_EMAILS || "");
  const allowedEmails = new Set(
    allowRaw.split(",").map((s) => s.trim().toLowerCase()).filter(Boolean)
  );
  return {
    exnessApiKey: String(env.EXNESS_API_KEY || "").trim(),
    exnessSecretHex: String(env.EXNESS_SECRET_HEX || "").trim().toLowerCase(),
    exnessAccountId: String(env.EXNESS_ACCOUNT_ID || "").trim(),
    primaryGateway: String(env.EXNESS_PRIMARY_GATEWAY || "api.exness.com").trim(),
    fallbackGateway: String(env.EXNESS_FALLBACK_GATEWAY || "api.exness-api.com").trim(),
    jwtSecretKey: String(env.JWT_SECRET_KEY || "").trim(),
    firebaseProjectId: String(env.FIREBASE_PROJECT_ID || "").trim(),
    allowedEmails,
    accessTokenExpireMinutes: Number(env.ACCESS_TOKEN_EXPIRE_MINUTES || 15) || 15,
    refreshTokenExpireDays: Number(env.REFRESH_TOKEN_EXPIRE_DAYS || 30) || 30,
  };
}

function jsonResponse(statusCode, bodyObj) {
  return {
    statusCode,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
    body: JSON.stringify(bodyObj),
  };
}

function normalizePath(rawPath) {
  let p = String(rawPath || "/");
  p = p.replace(/^\/\.netlify\/functions\/api(?=\/|$)/, "") || "/";
  if (!p.startsWith("/")) p = `/${p}`;
  if (p.length > 1) p = p.replace(/\/+$/, "");
  return p;
}

function maskAccountId(acctId) {
  if (!acctId) return "";
  return acctId.length <= 4 ? "****" : `${"*".repeat(acctId.length - 4)}${acctId.slice(-4)}`;
}

function maskApiKey(key) {
  if (!key) return "not_set";
  return key.length <= 12 ? "****" : `${key.slice(0, 8)}****${key.slice(-4)}`;
}

function checkAllowlist(email, cfg) {
  if (cfg.allowedEmails.size > 0 && !cfg.allowedEmails.has(String(email || "").toLowerCase())) {
    throw Object.assign(new Error("This email is not authorized to access this backend."), { statusCode: 403 });
  }
}

function decimalStr(val) {
  if (val === null || val === undefined) return "0";
  const s = String(val).trim();
  return s || "0";
}

// ── Main handler factory (supports env & fetch injection for unit tests) ──────

function createHandler({ env = process.env, fetchImpl = fetch, firebaseVerifier } = {}) {
  const verifyFirebase = firebaseVerifier || createFirebaseVerifier(fetchImpl);
  let cachedApUrl = "";
  let cachedGatewayHost = "";
  let cachedApAtMs = 0;

  async function exnessSignedRequest(cfg, baseUrl, method, pathAndQuery, bodyObj = null, idempotencyKey = "") {
    const safeBase = validateRemoteHttpsUrl(baseUrl);
    const bodyBytes = bodyObj !== null ? Buffer.from(JSON.stringify(bodyObj), "utf8") : Buffer.alloc(0);
    const signed = signExnessRequest({
      apiKey: cfg.exnessApiKey,
      secretHex: cfg.exnessSecretHex,
      method,
      pathAndQuery,
      bodyBytes,
      idempotencyKey,
    });
    const headers = { ...signed.headers, Accept: "application/json" };
    if (bodyBytes.length > 0) headers["Content-Type"] = "application/json";

    const res = await fetchImpl(`${safeBase}${pathAndQuery}`, {
      method,
      headers,
      body: bodyBytes.length > 0 ? bodyBytes : undefined,
      redirect: "manual",
    });
    const raw = await res.text();
    let parsed = null;
    try {
      parsed = raw ? JSON.parse(raw) : {};
    } catch {
      parsed = null;
    }
    if (!res.ok) {
      const detail = scrubSecrets(
        (parsed && (parsed.detail || parsed.message || parsed.error)) || raw.slice(0, 240) || `HTTP ${res.status}`
      );
      throw Object.assign(new Error(`Exness upstream returned HTTP ${res.status}: ${detail}`), {
        statusCode: [400, 401, 403, 404, 429, 502, 503].includes(res.status) ? res.status : 502,
      });
    }
    return parsed ?? {};
  }

  async function discoverAccessPoint(cfg, force = false) {
    const configured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
    if (!configured) {
      throw Object.assign(new Error("Server missing EXNESS_API_KEY, EXNESS_SECRET_HEX, or EXNESS_ACCOUNT_ID."), { statusCode: 503 });
    }
    if (!NUMERIC_ID_RE.test(cfg.exnessAccountId)) {
      throw Object.assign(new Error("EXNESS_ACCOUNT_ID must be 1-20 decimal digits."), { statusCode: 503 });
    }
    const keyCheck = validateSecretKeyHex128(cfg.exnessSecretHex);
    if (!keyCheck.ok) throw Object.assign(new Error(keyCheck.message), { statusCode: 503 });

    if (!force && cachedApUrl && Date.now() - cachedApAtMs < 43_200_000) {
      return { apUrl: cachedApUrl, gatewayHost: cachedGatewayHost };
    }
    const gateways = [cfg.primaryGateway, cfg.fallbackGateway].filter(Boolean);
    let lastErr = null;
    for (const gw of gateways) {
      try {
        const gwUrl = validateRemoteHttpsUrl(gw);
        const data = await exnessSignedRequest(
          cfg,
          gwUrl,
          "GET",
          `/v1/trading/access-point?account_id=${encodeURIComponent(cfg.exnessAccountId)}`
        );
        const rawAp = data.access_point || data.url || data.endpoint || (data.data && data.data.access_point) || "";
        if (!rawAp) throw new Error("Access point response did not contain a URL.");
        cachedApUrl = validateRemoteHttpsUrl(rawAp);
        cachedGatewayHost = new URL(gwUrl).hostname;
        cachedApAtMs = Date.now();
        return { apUrl: cachedApUrl, gatewayHost: cachedGatewayHost };
      } catch (err) {
        lastErr = err;
      }
    }
    throw lastErr || Object.assign(new Error("Could not discover Exness access point."), { statusCode: 502 });
  }

  function mapBalance(acct, snap, cfg) {
    const rawPositions = snap.open_positions || snap.positions || [];
    const rawOrders = snap.active_orders || snap.orders || [];
    return {
      connected: true,
      account_id: cfg.exnessAccountId,
      currency: String(acct.currency || snap.currency || "USD"),
      leverage: String(acct.leverage || snap.leverage || ""),
      balance: decimalStr(snap.balance),
      equity: decimalStr(snap.equity || snap.balance),
      used_margin: decimalStr(snap.used_margin || snap.margin),
      free_margin: decimalStr(snap.free_margin),
      unrealized_pnl: decimalStr(snap.unrealized_pnl || snap.profit),
      open_positions: (Array.isArray(rawPositions) ? rawPositions : []).map((p) => ({
        position_id: String(p.position_id || p.id || ""),
        instrument: String(p.instrument || p.symbol || ""),
        direction: String(p.direction || p.side || "").toLowerCase(),
        volume: decimalStr(p.volume),
        initial_volume: decimalStr(p.initial_volume || p.volume),
        open_price: decimalStr(p.open_price || p.price_open),
        current_price: decimalStr(p.current_price || p.price_current),
        stop_loss_price: String(p.stop_loss_price || p.sl || ""),
        take_profit_price: String(p.take_profit_price || p.tp || ""),
        profit: decimalStr(p.profit || p.unrealized_pnl),
        state: String(p.state || "open"),
        create_time: String(p.create_time || ""),
        comment: String(p.comment || ""),
      })),
      active_orders: (Array.isArray(rawOrders) ? rawOrders : []).map((o) => ({
        order_id: String(o.order_id || o.id || ""),
        instrument: String(o.instrument || o.symbol || ""),
        order_type: String(o.order_type || o.type || ""),
        side: String(o.side || ""),
        volume: decimalStr(o.volume),
        price: decimalStr(o.price),
        state: String(o.state || ""),
        create_time: String(o.create_time || ""),
      })),
      synced_at_ms: Date.now(),
    };
  }

  function requireBearerUser(event, cfg) {
    if (!cfg.jwtSecretKey || cfg.jwtSecretKey.length < 32) {
      throw Object.assign(new Error("Server JWT_SECRET_KEY (32+ chars) is not configured in Netlify environment variables."), { statusCode: 503 });
    }
    const headers = event.headers || {};
    const authHeader = headers.authorization || headers.Authorization || "";
    const match = String(authHeader).match(/^Bearer\s+(.+)$/i);
    if (!match) {
      throw Object.assign(new Error("Missing Authorization: Bearer <JWT Access Token> header."), { statusCode: 401 });
    }
    const claims = verifyJwtHs256(match[1], cfg.jwtSecretKey, "access");
    checkAllowlist(claims.email, cfg);
    return { id: claims.sub, email: claims.email, full_name: claims.name || "" };
  }

  return async function handler(event) {
    const cfg = loadConfig(env);
    const method = String(event.httpMethod || "GET").toUpperCase();
    const path = normalizePath(event.path);
    const query = event.queryStringParameters || {};

    try {
      let body = {};
      if (event.body) {
        try {
          body = JSON.parse(event.isBase64Encoded ? Buffer.from(event.body, "base64").toString("utf8") : event.body);
        } catch {
          return jsonResponse(400, { detail: "Invalid JSON request body." });
        }
      }

      // ── Public system routes ───────────────────────────────────────────────
      if (method === "GET" && path === "/") {
        return jsonResponse(200, {
          status: "ok",
          service: "Side Candle Netlify API",
          version: "2.0.0",
          health_url: "/health",
        });
      }

      if (method === "GET" && path === "/health") {
        const exnessConfigured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
        return jsonResponse(200, {
          status: "ok",
          service: "Side Candle Netlify API",
          database: "stateless",
          database_ok: true,
          auth_mode: cfg.firebaseProjectId ? "firebase_jwt" : "jwt",
          exness_configured: exnessConfigured,
          account_id_masked: maskAccountId(cfg.exnessAccountId),
          version: "2.0.0",
        });
      }

      // ── Auth routes ────────────────────────────────────────────────────────
      if (method === "POST" && path === "/api/v1/auth/firebase") {
        if (!cfg.jwtSecretKey || cfg.jwtSecretKey.length < 32) {
          return jsonResponse(503, { detail: "Server JWT_SECRET_KEY (32+ chars) is not configured in Netlify environment variables." });
        }
        const identity = await verifyFirebase(body.id_token, cfg.firebaseProjectId);
        checkAllowlist(identity.email, cfg);
        return jsonResponse(200, issueTokenPair(identity, cfg));
      }

      if (method === "POST" && path === "/api/v1/auth/refresh") {
        if (!cfg.jwtSecretKey || cfg.jwtSecretKey.length < 32) {
          return jsonResponse(503, { detail: "Server JWT_SECRET_KEY (32+ chars) is not configured in Netlify environment variables." });
        }
        const claims = verifyJwtHs256(body.refresh_token, cfg.jwtSecretKey, "refresh");
        checkAllowlist(claims.email, cfg);
        return jsonResponse(200, issueTokenPair({ id: claims.sub, email: claims.email, full_name: claims.name || "" }, cfg));
      }

      if (method === "POST" && path === "/api/v1/auth/logout") {
        requireBearerUser(event, cfg);
        return jsonResponse(200, { ok: true, message: "Signed out." });
      }

      if (method === "GET" && path === "/api/v1/auth/me") {
        return jsonResponse(200, requireBearerUser(event, cfg));
      }

      if (path === "/api/v1/exness/ws/quotes") {
        return jsonResponse(501, {
          detail: "WebSocket streaming is not supported on Netlify Functions. Use GET /api/v1/exness/quotes polling.",
        });
      }

      // ── Protected Exness API routes ────────────────────────────────────────
      if (path.startsWith("/api/v1/exness/")) {
        requireBearerUser(event, cfg);
        const startMs = Date.now();

        if (method === "POST" && path === "/api/v1/exness/connect") {
          const { apUrl, gatewayHost } = await discoverAccessPoint(cfg, true);
          const acct = await exnessSignedRequest(cfg, apUrl, "GET", `/v1/configuration/accounts/${cfg.exnessAccountId}/account`);
          return jsonResponse(200, {
            connected: true,
            configured: true,
            exness_authenticated: true,
            account_id: cfg.exnessAccountId,
            masked_api_key: maskApiKey(cfg.exnessApiKey),
            gateway_host: gatewayHost,
            access_point_url: apUrl,
            latency_ms: Date.now() - startMs,
            message: "Connected via Netlify serverless gateway.",
            account: acct,
          });
        }

        if (method === "GET" && path === "/api/v1/exness/status") {
          const configured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
          return jsonResponse(200, {
            connected: Boolean(cachedApUrl),
            configured,
            exness_authenticated: Boolean(cachedApUrl),
            account_id: cfg.exnessAccountId,
            masked_api_key: maskApiKey(cfg.exnessApiKey),
            gateway_host: cachedGatewayHost,
            message: configured ? "Netlify gateway configured." : "Missing Exness environment variables on Netlify.",
          });
        }

        if (method === "GET" && path === "/api/v1/exness/balance") {
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const [acct, snap] = await Promise.all([
            exnessSignedRequest(cfg, apUrl, "GET", `/v1/configuration/accounts/${cfg.exnessAccountId}/account`),
            exnessSignedRequest(cfg, apUrl, "GET", `/v1/trading/accounts/${cfg.exnessAccountId}/snapshot`),
          ]);
          return jsonResponse(200, mapBalance(acct, snap, cfg));
        }

        if (method === "GET" && path === "/api/v1/exness/quotes") {
          const rawInst = String(query.instruments || "").trim();
          if (!rawInst) return jsonResponse(400, { detail: "instruments query parameter is required." });
          const syms = [...new Set(rawInst.split(",").map((s) => s.trim()).filter(Boolean))].slice(0, 25);
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const joined = encodeURIComponent(syms.join(",")).replace(/%2C/g, ",");
          let data;
          try {
            data = await exnessSignedRequest(cfg, apUrl, "GET", `/v1/market-data/accounts/${cfg.exnessAccountId}/quotes?instruments=${joined}`);
          } catch (err) {
            if (err.statusCode !== 404) throw err;
            data = await exnessSignedRequest(cfg, apUrl, "GET", `/v1/trading/accounts/${cfg.exnessAccountId}/quotes?instruments=${joined}`);
          }
          const rawItems = Array.isArray(data) ? data : (data.quotes || data.items || []);
          const nowMs = Date.now();
          const items = (Array.isArray(rawItems) ? rawItems : [])
            .filter((item) => item && item.bid !== undefined && item.ask !== undefined)
            .map((item) => ({
              instrument: String(item.instrument || item.symbol || ""),
              bid: String(item.bid),
              ask: String(item.ask),
              spread_points: String(item.spread_points || item.spread || "0"),
              timestamp_ms: Number(item.timestamp_ms || nowMs),
            }));
          return jsonResponse(200, { items, count: items.length, synced_at_ms: nowMs });
        }

        if (method === "GET" && path === "/api/v1/exness/deals") {
          const limit = Math.max(1, Math.min(200, Number(query.limit || 50) || 50));
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const data = await exnessSignedRequest(cfg, apUrl, "GET", `/v1/history/accounts/${cfg.exnessAccountId}/deals?limit=${limit}`);
          const rawItems = Array.isArray(data) ? data : (data.items || data.deals || []);
          return jsonResponse(200, { items: rawItems, count: rawItems.length });
        }

        if (method === "GET" && path === "/api/v1/exness/diagnostics") {
          const keyCheck = validateSecretKeyHex128(cfg.exnessSecretHex);
          const exnessConfigured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
          return jsonResponse(200, {
            ok: exnessConfigured && keyCheck.ok && Boolean(cfg.firebaseProjectId) && cfg.jwtSecretKey.length >= 32,
            configured: exnessConfigured,
            key_valid: keyCheck.ok,
            firebase_configured: Boolean(cfg.firebaseProjectId),
            platform: "netlify",
            message: exnessConfigured && keyCheck.ok ? "Ready." : keyCheck.message,
          });
        }

        if (method === "POST" && (path === "/api/v1/exness/orders/buy" || path === "/api/v1/exness/orders/sell")) {
          const side = path.endsWith("/buy") ? "buy" : "sell";
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const key = body.idempotency_key && IDEMPOTENCY_RE.test(body.idempotency_key)
            ? body.idempotency_key
            : generateIdempotencyKey(side);
          const payload = {
            instrument: String(body.instrument || "").trim(),
            side,
            volume: decimalStr(body.volume),
          };
          if (body.stop_loss_price !== undefined && body.stop_loss_price !== null) {
            payload.stop_loss_price = decimalStr(body.stop_loss_price);
          }
          if (body.take_profit_price !== undefined && body.take_profit_price !== null) {
            payload.take_profit_price = decimalStr(body.take_profit_price);
          }
          if (body.comment) payload.comment = String(body.comment).slice(0, 31);
          const ack = await exnessSignedRequest(cfg, apUrl, "POST", `/v1/trading/accounts/${cfg.exnessAccountId}/positions`, payload, key);
          return jsonResponse(200, {
            status: ack.operation_id ? "pending" : "confirmed",
            operation_id: String(ack.operation_id || ""),
            idempotency_key: key,
            message: "Order submitted via Netlify gateway.",
          });
        }

        const closeMatch = path.match(/^\/api\/v1\/exness\/positions\/([0-9]{1,20})\/close$/);
        if (method === "POST" && closeMatch) {
          const pid = closeMatch[1];
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const key = body.idempotency_key && IDEMPOTENCY_RE.test(body.idempotency_key)
            ? body.idempotency_key
            : generateIdempotencyKey("cls");
          const q = body.volume !== undefined && body.volume !== null ? `?volume=${encodeURIComponent(decimalStr(body.volume))}` : "";
          const ack = await exnessSignedRequest(cfg, apUrl, "DELETE", `/v1/trading/accounts/${cfg.exnessAccountId}/positions/${pid}${q}`, null, key);
          return jsonResponse(200, {
            status: ack.operation_id ? "pending" : "confirmed",
            operation_id: String(ack.operation_id || ""),
            idempotency_key: key,
            message: "Close order submitted via Netlify gateway.",
          });
        }

        const modMatch = path.match(/^\/api\/v1\/exness\/positions\/([0-9]{1,20})$/);
        if (method === "PATCH" && modMatch) {
          const pid = modMatch[1];
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const key = body.idempotency_key && IDEMPOTENCY_RE.test(body.idempotency_key)
            ? body.idempotency_key
            : generateIdempotencyKey("mod");
          const payload = {};
          if (body.stop_loss_price !== undefined && body.stop_loss_price !== null) {
            payload.stop_loss_price = Number(body.stop_loss_price) > 0 ? decimalStr(body.stop_loss_price) : "0";
          }
          if (body.take_profit_price !== undefined && body.take_profit_price !== null) {
            payload.take_profit_price = Number(body.take_profit_price) > 0 ? decimalStr(body.take_profit_price) : "0";
          }
          const ack = await exnessSignedRequest(cfg, apUrl, "PATCH", `/v1/trading/accounts/${cfg.exnessAccountId}/positions/${pid}`, payload, key);
          return jsonResponse(200, {
            status: ack.operation_id ? "pending" : "confirmed",
            operation_id: String(ack.operation_id || ""),
            idempotency_key: key,
            message: "Position SL/TP updated via Netlify gateway.",
          });
        }
      }

      return jsonResponse(404, { detail: `Route not found: ${method} ${path}` });
    } catch (err) {
      const code = Number(err.statusCode) || 500;
      return jsonResponse(code, { detail: scrubSecrets(err.message || "Internal server error.") });
    }
  };
}

module.exports = {
  handler: createHandler(),
  createHandler,
  signExnessRequest,
  validateSecretKeyHex128,
  validateRemoteHttpsUrl,
  scrubSecrets,
  createFirebaseVerifier,
};
