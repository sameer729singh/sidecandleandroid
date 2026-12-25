/**
 * Side Candle Exness Supabase Edge Function — Zero-dependency Web-Standard ESM gateway.
 * Runs natively on Supabase Edge Functions (Deno 2) and is unit-testable on Node 22+.
 *
 * Implements:
 *   - GET   / and GET /health
 *   - POST  /api/v1/auth/firebase   (verifies Firebase RS256 ID token via JWK -> HS256 JWT pair)
 *   - POST  /api/v1/auth/refresh    (validates refresh JWT -> fresh HS256 JWT pair)
 *   - POST  /api/v1/auth/logout
 *   - GET   /api/v1/auth/me
 *   - POST  /api/v1/exness/connect
 *   - GET   /api/v1/exness/status
 *   - GET   /api/v1/exness/balance
 *   - GET   /api/v1/exness/quotes
 *   - GET   /api/v1/exness/deals
 *   - GET   /api/v1/exness/diagnostics
 *   - POST  /api/v1/exness/orders/buy
 *   - POST  /api/v1/exness/orders/sell
 *   - POST  /api/v1/exness/positions/{position_id}/close
 *   - PATCH /api/v1/exness/positions/{position_id}
 *
 * Note: Supabase Edge Functions are short-lived HTTPS endpoints and do not expose a
 * persistent Exness broker WebSocket proxy here (/api/v1/exness/ws/quotes returns 501).
 * The Android app automatically falls back to fast REST /quotes polling.
 */

const SIGN_VERSION = 1;
const EMPTY_BODY_SHA256_B64URL = "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU";
const FIREBASE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const ED25519_PKCS8_PREFIX = hexToBytes("302e020100300506032b657004220420");
const HEX128_RE = /^[0-9a-fA-F]{128}$/;
const NUMERIC_ID_RE = /^[0-9]{1,20}$/;
const IDEMPOTENCY_RE = /^[A-Za-z0-9._~-]{5,128}$/;
const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

const encoder = new TextEncoder();
const decoder = new TextDecoder();

// ── Byte, encoding & secret redaction helpers ─────────────────────────────────

export function scrubSecrets(raw) {
  if (!raw) return "";
  return String(raw)
    .replace(/exnsk-[A-Za-z0-9_-]{6,}/gi, "exnsk-[REDACTED]")
    .replace(/sb_secret_[A-Za-z0-9_-]{6,}/gi, "sb_secret_[REDACTED]")
    .replace(/\b[0-9a-fA-F]{64,128}\b/g, "[SECRET_REDACTED]")
    .replace(/(EXN-(?:API-KEY|SIGN|DATA)|Authorization|apikey)\s*[:=]\s*(?:Bearer\s+)?[^\s,;]+/gi, "$1=[REDACTED]");
}

function bytesToHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

function hexToBytes(hex) {
  const clean = String(hex || "").trim();
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

function concatBytes(a, b) {
  const out = new Uint8Array(a.length + b.length);
  out.set(a, 0);
  out.set(b, a.length);
  return out;
}

function bytesEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

function b64urlEncode(input) {
  const bytes = input instanceof Uint8Array
    ? input
    : input instanceof ArrayBuffer
      ? new Uint8Array(input)
      : encoder.encode(String(input));
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function b64urlDecode(str) {
  const normalized = String(str).replace(/-/g, "+").replace(/_/g, "/");
  const pad = "=".repeat((4 - (normalized.length % 4)) % 4);
  const binary = atob(normalized + pad);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
  return out;
}

async function sha256B64Url(bodyBytes) {
  if (!bodyBytes || bodyBytes.length === 0) return EMPTY_BODY_SHA256_B64URL;
  const digest = await crypto.subtle.digest("SHA-256", bodyBytes);
  return b64urlEncode(new Uint8Array(digest));
}

function randomHex(byteCount) {
  const buf = new Uint8Array(byteCount);
  crypto.getRandomValues(buf);
  return bytesToHex(buf);
}

function generateIdempotencyKey(prefix = "sc") {
  const cleanPrefix = String(prefix).replace(/[^A-Za-z0-9._~-]/g, "").slice(0, 16) || "sc";
  return `${cleanPrefix}-${Date.now()}-${randomHex(8)}`.slice(0, 128);
}

function httpError(statusCode, message) {
  const err = new Error(message);
  err.statusCode = statusCode;
  return err;
}

// ── SSRF-safe HTTPS URL validation ────────────────────────────────────────────

function isPrivateOrLoopbackHost(hostname) {
  const host = String(hostname || "").toLowerCase();
  if (!host || host === "localhost" || host.endsWith(".local") || host.endsWith(".localhost") || host === "::1" || host === "[::1]") {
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

export function validateRemoteHttpsUrl(rawUrl) {
  const trimmed = String(rawUrl || "").trim().replace(/\/+$/, "");
  if (!trimmed) throw new Error("URL must not be empty.");
  const withScheme = /^https?:\/\//i.test(trimmed) ? trimmed : `https://${trimmed}`;
  const parsed = new URL(withScheme);
  if (parsed.protocol !== "https:") {
    throw new Error("Only HTTPS URLs are permitted for Exness upstream requests.");
  }
  if (isPrivateOrLoopbackHost(parsed.hostname)) {
    throw new Error("Private or loopback hosts are not permitted for Exness upstream requests.");
  }
  const portPart = parsed.port && parsed.port !== "443" ? `:${parsed.port}` : "";
  return `https://${parsed.hostname.toLowerCase()}${portPart}`;
}

// ── Exness v1.0.2 Ed25519 validation & signing (pure Web Crypto) ──────────────

export async function validateSecretKeyHex128(secretHex) {
  const clean = String(secretHex || "").trim();
  if (!HEX128_RE.test(clean)) {
    return {
      ok: false,
      message: `EXNESS_SECRET_HEX must be exactly 128 hexadecimal characters (got ${clean.length}).`,
    };
  }
  try {
    const raw = hexToBytes(clean);
    const seed = raw.subarray(0, 32);
    const expectedPub = raw.subarray(32);
    const pkcs8 = concatBytes(ED25519_PKCS8_PREFIX, seed);
    const privateKey = await crypto.subtle.importKey("pkcs8", pkcs8, { name: "Ed25519" }, true, ["sign"]);
    const jwk = await crypto.subtle.exportKey("jwk", privateKey);
    if (!jwk.x) {
      return { ok: false, message: "EXNESS_SECRET_HEX could not derive an Ed25519 public key." };
    }
    const derivedPub = b64urlDecode(jwk.x);
    if (!bytesEqual(derivedPub, expectedPub)) {
      return {
        ok: false,
        message: "EXNESS_SECRET_HEX checksum mismatch: public key half does not match Ed25519 seed.",
      };
    }
    return { ok: true, privateKey };
  } catch {
    return { ok: false, message: "EXNESS_SECRET_HEX could not be parsed as a valid Ed25519 key pair." };
  }
}

export async function signExnessRequest({
  apiKey,
  secretHex,
  method,
  pathAndQuery,
  bodyBytes = new Uint8Array(0),
  idempotencyKey = "",
  timestampMs = Date.now(),
}) {
  const cleanKey = String(apiKey || "").trim();
  const cleanHex = String(secretHex || "").trim().toLowerCase();
  const cleanMethod = String(method || "GET").trim().toUpperCase();
  const cleanPath = pathAndQuery.startsWith("/") ? pathAndQuery : `/${pathAndQuery}`;

  if (!cleanKey) throw new Error("EXNESS_API_KEY must not be empty.");
  const validated = await validateSecretKeyHex128(cleanHex);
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
    body_hash: await sha256B64Url(bodyBytes),
  });
  const payloadBytes = encoder.encode(payloadJson);
  const sigBuf = await crypto.subtle.sign({ name: "Ed25519" }, validated.privateKey, payloadBytes);

  return {
    headers: {
      "EXN-API-KEY": cleanKey,
      "EXN-IDEMPOTENCY-KEY": idempotencyKey,
      "EXN-TIMESTAMP": String(Math.trunc(timestampMs)),
      "EXN-SIGN-VERSION": String(SIGN_VERSION),
      "EXN-DATA": b64urlEncode(payloadBytes),
      "EXN-SIGN": b64urlEncode(new Uint8Array(sigBuf)),
    },
    payloadJson,
  };
}

// ── HS256 JWT helpers (pure Web Crypto) ───────────────────────────────────────

async function importHmacKey(secret, usage) {
  return crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    [usage],
  );
}

async function signJwtHs256(claims, secret) {
  const header = b64urlEncode(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = b64urlEncode(JSON.stringify(claims));
  const data = `${header}.${payload}`;
  const key = await importHmacKey(secret, "sign");
  const sig = await crypto.subtle.sign("HMAC", key, encoder.encode(data));
  return `${data}.${b64urlEncode(new Uint8Array(sig))}`;
}

async function verifyJwtHs256(token, secret, expectedType) {
  const parts = String(token || "").trim().split(".");
  if (parts.length !== 3) throw httpError(401, "Invalid JWT format.");
  const [headerB64, payloadB64, sigB64] = parts;
  let header;
  let claims;
  try {
    header = JSON.parse(decoder.decode(b64urlDecode(headerB64)));
    claims = JSON.parse(decoder.decode(b64urlDecode(payloadB64)));
  } catch {
    throw httpError(401, "Malformed JWT payload.");
  }
  if (header.alg !== "HS256") throw httpError(401, "Unsupported JWT algorithm.");

  const key = await importHmacKey(secret, "sign");
  const expectedSigBuf = await crypto.subtle.sign("HMAC", key, encoder.encode(`${headerB64}.${payloadB64}`));
  const actualSig = encoder.encode(sigB64);
  const expectedSig = encoder.encode(b64urlEncode(new Uint8Array(expectedSigBuf)));
  if (!bytesEqual(actualSig, expectedSig)) {
    throw httpError(401, "Invalid token signature. Please sign in again.");
  }
  const nowSec = Math.floor(Date.now() / 1000);
  if (claims.type !== expectedType) throw httpError(401, `Expected a ${expectedType} token.`);
  if (!claims.exp || nowSec >= Number(claims.exp)) {
    throw httpError(401, "Token expired. Please sign in again.");
  }
  if (!claims.sub || !claims.email) throw httpError(401, "Malformed token claims.");
  return claims;
}

async function issueTokenPair(user, cfg) {
  const nowSec = Math.floor(Date.now() / 1000);
  const accessTtl = Math.max(300, cfg.accessTokenExpireMinutes * 60);
  const refreshTtl = Math.max(86400, cfg.refreshTokenExpireDays * 86400);
  const accessToken = await signJwtHs256(
    {
      sub: user.id,
      email: user.email,
      name: user.full_name,
      type: "access",
      jti: randomHex(16),
      iat: nowSec,
      exp: nowSec + accessTtl,
    },
    cfg.jwtSecretKey,
  );
  const refreshToken = await signJwtHs256(
    {
      sub: user.id,
      email: user.email,
      name: user.full_name,
      type: "refresh",
      jti: randomHex(16),
      iat: nowSec,
      exp: nowSec + refreshTtl,
    },
    cfg.jwtSecretKey,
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

// ── Firebase ID Token RS256 verification via Google JWKs (pure Web Crypto) ────

export function createFirebaseVerifier(fetchImpl = fetch) {
  let cachedKeys = {};
  let expiresAtMs = 0;
  let lastFetchMs = 0;

  async function getJwk(kid) {
    const now = Date.now();
    if (cachedKeys[kid] && now < expiresAtMs) return cachedKeys[kid];
    const shouldRefresh =
      !Object.keys(cachedKeys).length || now >= expiresAtMs || now - lastFetchMs >= 60_000;
    if (!shouldRefresh) return cachedKeys[kid] || null;

    const res = await fetchImpl(FIREBASE_JWKS_URL, { headers: { Accept: "application/json" } });
    if (!res.ok) throw httpError(503, "Unable to verify Google Sign-In right now.");
    const data = await res.json();
    if (!data || !Array.isArray(data.keys)) {
      throw httpError(503, "Google public JWK response was invalid.");
    }
    const maxAgeMatch = String(res.headers.get("cache-control") || "").match(/max-age=(\d+)/);
    const ttlSec = maxAgeMatch ? Math.max(300, Math.min(86400, Number(maxAgeMatch[1]))) : 3600;
    const next = {};
    for (const jwk of data.keys) {
      if (jwk && jwk.kid) next[String(jwk.kid)] = jwk;
    }
    cachedKeys = next;
    lastFetchMs = now;
    expiresAtMs = now + ttlSec * 1000;
    return cachedKeys[kid] || null;
  }

  return async function verifyFirebaseIdToken(rawToken, projectId) {
    const expectedProject = String(projectId || "").trim();
    if (!expectedProject) {
      throw httpError(503, "Server FIREBASE_PROJECT_ID is not configured in Supabase secrets.");
    }
    const parts = String(rawToken || "").trim().split(".");
    if (parts.length !== 3) throw httpError(401, "Malformed Firebase ID token.");
    const [headerB64, payloadB64, sigB64] = parts;
    let header;
    let claims;
    try {
      header = JSON.parse(decoder.decode(b64urlDecode(headerB64)));
      claims = JSON.parse(decoder.decode(b64urlDecode(payloadB64)));
    } catch {
      throw httpError(401, "Malformed Firebase ID token JSON.");
    }
    if (header.alg !== "RS256" || !header.kid) {
      throw httpError(401, "Invalid Firebase ID token algorithm or key ID.");
    }
    const jwk = await getJwk(String(header.kid));
    if (!jwk) throw httpError(401, "Firebase ID token key ID is not recognized.");

    const rsaKey = await crypto.subtle.importKey(
      "jwk",
      jwk,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"],
    );
    const validSig = await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5",
      rsaKey,
      b64urlDecode(sigB64),
      encoder.encode(`${headerB64}.${payloadB64}`),
    );
    if (!validSig) throw httpError(401, "Firebase ID token signature verification failed.");

    const nowSec = Math.floor(Date.now() / 1000);
    if (claims.aud !== expectedProject || claims.iss !== `https://securetoken.google.com/${expectedProject}`) {
      throw httpError(401, "Firebase ID token audience or issuer mismatch.");
    }
    if (!claims.exp || nowSec >= Number(claims.exp) + 30) {
      throw httpError(401, "Firebase ID token expired. Please sign in with Google again.");
    }
    if (!claims.iat || Number(claims.iat) > nowSec + 60) {
      throw httpError(401, "Firebase ID token issued-at claim is invalid.");
    }
    if (claims.auth_time !== undefined && Number(claims.auth_time) > nowSec + 60) {
      throw httpError(401, "Firebase ID token auth_time is in the future.");
    }
    const uid = String(claims.sub || "").trim();
    if (!uid || uid.length > 128) throw httpError(401, "Invalid Firebase ID token subject.");
    const email = String(claims.email || "").trim().toLowerCase();
    if (!email || !EMAIL_RE.test(email) || claims.email_verified !== true) {
      throw httpError(403, "A verified Google email address is required to sign in.");
    }
    return {
      id: uid,
      email,
      full_name: String(claims.name || "").trim().slice(0, 120),
    };
  };
}

// ── Optional Supabase Postgres REST sync (service role only) ──────────────────

function buildSupabaseAdminHeaders(adminKey, prefer) {
  const headers = {
    apikey: adminKey,
    "Content-Type": "application/json",
    Prefer: prefer,
  };
  // New opaque sb_secret_ keys are sent via apikey only; legacy JWT service_role keys use Bearer too.
  if (!adminKey.startsWith("sb_secret_")) {
    headers.Authorization = `Bearer ${adminKey}`;
  }
  return headers;
}

async function persistUserBestEffort(fetchImpl, cfg, user) {
  if (!cfg.supabaseUrl || !cfg.supabaseServiceRoleKey) return;
  try {
    const safeUrl = validateRemoteHttpsUrl(cfg.supabaseUrl);
    await fetchImpl(`${safeUrl}/rest/v1/sidecandle_users?on_conflict=id`, {
      method: "POST",
      headers: buildSupabaseAdminHeaders(cfg.supabaseServiceRoleKey, "resolution=merge-duplicates,return=minimal"),
      body: JSON.stringify({
        id: user.id,
        email: user.email,
        full_name: user.full_name || "",
        provider: "firebase_google",
        is_active: true,
        last_login_at: new Date().toISOString(),
      }),
    });
  } catch {
    // Non-fatal: keep sign-in working even if optional table migration has not run yet.
  }
}

async function logAuditBestEffort(fetchImpl, cfg, userId, action, instrument = null, operationId = null, status = "ok") {
  if (!cfg.supabaseUrl || !cfg.supabaseServiceRoleKey) return;
  try {
    const safeUrl = validateRemoteHttpsUrl(cfg.supabaseUrl);
    await fetchImpl(`${safeUrl}/rest/v1/sidecandle_audit_logs`, {
      method: "POST",
      headers: buildSupabaseAdminHeaders(cfg.supabaseServiceRoleKey, "return=minimal"),
      body: JSON.stringify({
        user_id: userId,
        action,
        instrument,
        operation_id: operationId || null,
        status,
      }),
    });
  } catch {
    // Non-fatal audit write.
  }
}

// ── Config, response & mapping helpers ────────────────────────────────────────

function loadConfig(getEnv) {
  const allowRaw = String(getEnv("ALLOWED_USER_EMAILS") || "");
  const allowedEmails = new Set(
    allowRaw.split(",").map((s) => s.trim().toLowerCase()).filter(Boolean),
  );
  return {
    exnessApiKey: String(getEnv("EXNESS_API_KEY") || "").trim(),
    exnessSecretHex: String(getEnv("EXNESS_SECRET_HEX") || "").trim().toLowerCase(),
    exnessAccountId: String(getEnv("EXNESS_ACCOUNT_ID") || "").trim(),
    primaryGateway: String(getEnv("EXNESS_PRIMARY_GATEWAY") || "api.exness.com").trim(),
    fallbackGateway: String(getEnv("EXNESS_FALLBACK_GATEWAY") || "api.exness-api.com").trim(),
    jwtSecretKey: String(getEnv("JWT_SECRET_KEY") || "").trim(),
    firebaseProjectId: String(getEnv("FIREBASE_PROJECT_ID") || "").trim(),
    supabaseUrl: String(getEnv("SUPABASE_URL") || "").trim(),
    supabaseServiceRoleKey: String(
      getEnv("SUPABASE_SECRET_KEY") || getEnv("SUPABASE_SERVICE_ROLE_KEY") || "",
    ).trim(),
    allowedEmails,
    accessTokenExpireMinutes: Number(getEnv("ACCESS_TOKEN_EXPIRE_MINUTES") || 15) || 15,
    refreshTokenExpireDays: Number(getEnv("REFRESH_TOKEN_EXPIRE_DAYS") || 30) || 30,
  };
}

function jsonResponse(status, bodyObj) {
  return new Response(JSON.stringify(bodyObj), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      "Referrer-Policy": "no-referrer",
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Headers": "authorization, content-type, accept",
      "Access-Control-Allow-Methods": "GET, POST, PATCH, DELETE, OPTIONS",
    },
  });
}

function normalizePath(rawPath) {
  let p = String(rawPath || "/");
  // Strip Supabase Edge Function mount prefix: /functions/v1/<fn> or /<fn>
  p = p.replace(/^\/functions\/v1\/[^/]+(?=\/|$)/, "") || "/";
  p = p.replace(/^\/api(?=\/(?:health$|api\/|$))/, "") || "/";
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
    throw httpError(403, "This email is not authorized to access this backend.");
  }
}

function decimalStr(val) {
  if (val === null || val === undefined) return "0";
  const s = String(val).trim();
  return s || "0";
}

// ── Main Web-Standard Request Handler factory ─────────────────────────────────

export function createHandler({
  getEnv = () => "",
  fetchImpl = fetch,
  firebaseVerifier,
} = {}) {
  const verifyFirebase = firebaseVerifier || createFirebaseVerifier(fetchImpl);
  let cachedApUrl = "";
  let cachedGatewayHost = "";
  let cachedApAtMs = 0;

  async function exnessSignedRequest(cfg, baseUrl, method, pathAndQuery, bodyObj = null, idempotencyKey = "") {
    const safeBase = validateRemoteHttpsUrl(baseUrl);
    const bodyBytes = bodyObj !== null ? encoder.encode(JSON.stringify(bodyObj)) : new Uint8Array(0);
    const signed = await signExnessRequest({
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
        (parsed && (parsed.detail || parsed.message || parsed.error)) || raw.slice(0, 240) || `HTTP ${res.status}`,
      );
      const status = [400, 401, 403, 404, 429, 502, 503].includes(res.status) ? res.status : 502;
      throw httpError(status, `Exness upstream returned HTTP ${res.status}: ${detail}`);
    }
    return parsed ?? {};
  }

  async function discoverAccessPoint(cfg, force = false) {
    const configured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
    if (!configured) {
      throw httpError(503, "Server missing EXNESS_API_KEY, EXNESS_SECRET_HEX, or EXNESS_ACCOUNT_ID.");
    }
    if (!NUMERIC_ID_RE.test(cfg.exnessAccountId)) {
      throw httpError(503, "EXNESS_ACCOUNT_ID must be 1-20 decimal digits.");
    }
    const keyCheck = await validateSecretKeyHex128(cfg.exnessSecretHex);
    if (!keyCheck.ok) throw httpError(503, keyCheck.message);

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
          `/v1/trading/access-point?account_id=${encodeURIComponent(cfg.exnessAccountId)}`,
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
    throw lastErr || httpError(502, "Could not discover Exness access point.");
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

  async function requireBearerUser(req, cfg) {
    if (!cfg.jwtSecretKey || cfg.jwtSecretKey.length < 32) {
      throw httpError(503, "Server JWT_SECRET_KEY (32+ chars) is not configured in Supabase secrets.");
    }
    const authHeader = req.headers.get("authorization") || "";
    const match = authHeader.match(/^Bearer\s+(.+)$/i);
    if (!match) {
      throw httpError(401, "Missing Authorization: Bearer <JWT Access Token> header.");
    }
    const claims = await verifyJwtHs256(match[1], cfg.jwtSecretKey, "access");
    checkAllowlist(claims.email, cfg);
    return { id: claims.sub, email: claims.email, full_name: claims.name || "" };
  }

  return async function handle(req) {
    const cfg = loadConfig(getEnv);
    const method = req.method.toUpperCase();
    if (method === "OPTIONS") return jsonResponse(204, {});

    const url = new URL(req.url);
    const path = normalizePath(url.pathname);

    try {
      let body = {};
      if (method === "POST" || method === "PATCH" || method === "PUT") {
        const rawBody = await req.text();
        if (rawBody.trim()) {
          try {
            body = JSON.parse(rawBody);
          } catch {
            return jsonResponse(400, { detail: "Invalid JSON request body." });
          }
        }
      }

      // ── Public system routes ───────────────────────────────────────────────
      if (method === "GET" && path === "/") {
        return jsonResponse(200, {
          status: "ok",
          service: "Side Candle Supabase Edge API",
          version: "3.0.0",
          health_url: "/health",
        });
      }

      if (method === "GET" && path === "/health") {
        const exnessConfigured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
        const hasPostgres = Boolean(cfg.supabaseUrl && cfg.supabaseServiceRoleKey);
        return jsonResponse(200, {
          status: "ok",
          service: "Side Candle Supabase Edge API",
          database: hasPostgres ? "connected" : "stateless",
          database_ok: true,
          auth_mode: cfg.firebaseProjectId ? "firebase_jwt" : "jwt",
          exness_configured: exnessConfigured,
          account_id_masked: maskAccountId(cfg.exnessAccountId),
          version: "3.0.0",
        });
      }

      // ── Auth routes ────────────────────────────────────────────────────────
      if (method === "POST" && path === "/api/v1/auth/firebase") {
        if (!cfg.jwtSecretKey || cfg.jwtSecretKey.length < 32) {
          return jsonResponse(503, { detail: "Server JWT_SECRET_KEY (32+ chars) is not configured in Supabase secrets." });
        }
        const identity = await verifyFirebase(body.id_token, cfg.firebaseProjectId);
        checkAllowlist(identity.email, cfg);
        await persistUserBestEffort(fetchImpl, cfg, identity);
        return jsonResponse(200, await issueTokenPair(identity, cfg));
      }

      if (method === "POST" && path === "/api/v1/auth/refresh") {
        if (!cfg.jwtSecretKey || cfg.jwtSecretKey.length < 32) {
          return jsonResponse(503, { detail: "Server JWT_SECRET_KEY (32+ chars) is not configured in Supabase secrets." });
        }
        const claims = await verifyJwtHs256(body.refresh_token, cfg.jwtSecretKey, "refresh");
        checkAllowlist(claims.email, cfg);
        return jsonResponse(200, await issueTokenPair({ id: claims.sub, email: claims.email, full_name: claims.name || "" }, cfg));
      }

      if (method === "POST" && path === "/api/v1/auth/logout") {
        await requireBearerUser(req, cfg);
        return jsonResponse(200, { ok: true, message: "Signed out." });
      }

      if (method === "GET" && path === "/api/v1/auth/me") {
        return jsonResponse(200, await requireBearerUser(req, cfg));
      }

      if (path === "/api/v1/exness/ws/quotes") {
        return jsonResponse(501, {
          detail: "Persistent Exness WebSocket streaming is not configured on this Supabase Edge Function. Use GET /api/v1/exness/quotes polling.",
        });
      }

      // ── Protected Exness API routes ────────────────────────────────────────
      if (path.startsWith("/api/v1/exness/")) {
        const user = await requireBearerUser(req, cfg);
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
            message: "Connected via Supabase Edge Function.",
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
            message: configured ? "Supabase Edge Function configured." : "Missing Exness secrets in Supabase.",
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
          const rawInst = String(url.searchParams.get("instruments") || "").trim();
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
          const limit = Math.max(1, Math.min(200, Number(url.searchParams.get("limit") || 50) || 50));
          const { apUrl } = await discoverAccessPoint(cfg, false);
          const data = await exnessSignedRequest(cfg, apUrl, "GET", `/v1/history/accounts/${cfg.exnessAccountId}/deals?limit=${limit}`);
          const rawItems = Array.isArray(data) ? data : (data.items || data.deals || []);
          return jsonResponse(200, { items: rawItems, count: rawItems.length });
        }

        if (method === "GET" && path === "/api/v1/exness/diagnostics") {
          const keyCheck = await validateSecretKeyHex128(cfg.exnessSecretHex);
          const exnessConfigured = Boolean(cfg.exnessApiKey && cfg.exnessSecretHex && cfg.exnessAccountId);
          return jsonResponse(200, {
            ok: exnessConfigured && keyCheck.ok && Boolean(cfg.firebaseProjectId) && cfg.jwtSecretKey.length >= 32,
            configured: exnessConfigured,
            key_valid: keyCheck.ok,
            firebase_configured: Boolean(cfg.firebaseProjectId),
            postgres_configured: Boolean(cfg.supabaseUrl && cfg.supabaseServiceRoleKey),
            platform: "supabase",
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
          await logAuditBestEffort(fetchImpl, cfg, user.id, `order_${side}`, payload.instrument, ack.operation_id || "");
          return jsonResponse(200, {
            status: ack.operation_id ? "pending" : "confirmed",
            operation_id: String(ack.operation_id || ""),
            idempotency_key: key,
            message: "Order submitted via Supabase Edge Function.",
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
          await logAuditBestEffort(fetchImpl, cfg, user.id, "position_close", pid, ack.operation_id || "");
          return jsonResponse(200, {
            status: ack.operation_id ? "pending" : "confirmed",
            operation_id: String(ack.operation_id || ""),
            idempotency_key: key,
            message: "Close order submitted via Supabase Edge Function.",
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
          await logAuditBestEffort(fetchImpl, cfg, user.id, "position_modify", pid, ack.operation_id || "");
          return jsonResponse(200, {
            status: ack.operation_id ? "pending" : "confirmed",
            operation_id: String(ack.operation_id || ""),
            idempotency_key: key,
            message: "Position SL/TP updated via Supabase Edge Function.",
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
