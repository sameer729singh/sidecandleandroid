// Read-only Exness backend. Needs Node 18+. No packages to install.
const http = require('node:http');
const crypto = require('node:crypto');

const { EXNESS_API_KEY, EXNESS_SECRET, EXNESS_ACCOUNT_ID, APP_TOKEN,
  EXNESS_GATEWAY_HOST = 'api.exness.com', PORT = 3000 } = process.env;

const b64 = (x) => Buffer.from(x).toString('base64url');

function sign(method, path, apiKey, secretHex, now = Date.now()) {
  const data = Buffer.from(JSON.stringify({
    api_key: apiKey, idempotency_key: '', timestamp: now, sign_version: '1',
    method, path, body_hash: crypto.createHash('sha256').update('').digest('base64url'),
  }));
  const key = crypto.createPrivateKey({
    key: Buffer.from('302e020100300506032b657004220420' + secretHex.slice(0, 64), 'hex'),
    format: 'der', type: 'pkcs8',
  });
  return {
    'EXN-API-KEY': apiKey, 'EXN-TIMESTAMP': String(now), 'EXN-SIGN-VERSION': '1',
    'EXN-IDEMPOTENCY-KEY': '', 'EXN-DATA': b64(data),
    'EXN-SIGN': b64(crypto.sign(null, data, key)),
  };
}

async function exness(base, path) {
  const res = await fetch(base + path, {
    headers: sign('GET', path, EXNESS_API_KEY, EXNESS_SECRET),
    signal: AbortSignal.timeout(10000),
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw Object.assign(new Error('Exness error'), { status: res.status, body });
  return body;
}

let accessPoint;
async function account(path) {
  if (!accessPoint) {
    const r = await exness(`https://${EXNESS_GATEWAY_HOST}`,
      `/v1/trading/access-point?account_id=${EXNESS_ACCOUNT_ID}`);
    accessPoint = r.access_point.replace(/\/$/, '');
    if (!accessPoint.startsWith('http')) accessPoint = 'https://' + accessPoint;
  }
  return exness(accessPoint, path);
}

const authorized = (header = '') => {
  const h = (s) => crypto.createHash('sha256').update(s).digest();
  return crypto.timingSafeEqual(h(header), h(`Bearer ${APP_TOKEN}`));
};

async function handle(req, res) {
  const send = (code, obj) => {
    res.writeHead(code, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(obj));
  };
  if (req.method !== 'GET') return send(405, { error: 'read-only' });
  if (!authorized(req.headers.authorization)) return send(401, { error: 'unauthorized' });

  const url = new URL(req.url, 'http://localhost');
  const id = EXNESS_ACCOUNT_ID;
  try {
    if (url.pathname === '/account')
      return send(200, await account(`/v1/configuration/accounts/${id}/account`));
    if (url.pathname === '/instruments')
      return send(200, await account(`/v1/configuration/accounts/${id}/instruments`));
    if (url.pathname === '/candles') {
      const q = new URLSearchParams({
        instrument: url.searchParams.get('instrument') || '',
        timeframe: url.searchParams.get('timeframe') || 'M5',
        from: new Date().toISOString(),
        count: '-100',
      });
      return send(200, await account(`/v1/market-data/accounts/${id}/candles?${q}`));
    }
    send(404, { error: 'not found' });
  } catch (e) {
    console.error(e.status || '', e.body || e.message);
    send(e.status === 429 ? 429 : 502, { error: 'exness request failed', detail: e.body });
  }
}

if (require.main === module) {
  if (!EXNESS_API_KEY || !/^[0-9a-f]{128}$/i.test(EXNESS_SECRET || '') ||
      !/^\d+$/.test(EXNESS_ACCOUNT_ID || '') || (APP_TOKEN || '').length < 24) {
    console.error('Set EXNESS_API_KEY, EXNESS_SECRET (128 hex), EXNESS_ACCOUNT_ID, APP_TOKEN (24+ chars)');
    process.exit(1);
  }
  http.createServer(handle).listen(PORT, () => console.log('Running on port ' + PORT));
}
module.exports = { sign };
