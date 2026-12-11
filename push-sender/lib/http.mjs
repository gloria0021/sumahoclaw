// 端末からの登録の受け口（spec 011 research R7、contracts/sender-http.md）。
// 登録は、Gateway への接続に使っている機器の鍵で署名させ、今 Gateway につながっている operator の機器かを確かめる。
import { createHash, createPublicKey, verify } from 'node:crypto';
import { createServer } from 'node:http';
import { PROTOCOL, sha256hex } from './content.mjs';

const MAX_BODY_BYTES = 8 * 1024;
const CLOCK_SKEW_MS = 5 * 60_000;
const RATE_WINDOW_MS = 60_000;
const RATE_LIMIT = 10;
const ACTIONS = new Set(['register', 'unregister', 'test']);

/** 署名する文。鍵は中身ではなく SHA-256 を入れる（鍵の差し替えを防ぐ）。 */
export function signedText({ action, deviceId, fcmToken, contentKey, signedAt }) {
  return [PROTOCOL, action, deviceId, fcmToken ?? '', contentKey ? sha256hex(contentKey) : '', String(signedAt)].join('|');
}

/** 署名・時刻・機器の id を確かめる。だめなら理由（ログ用。端末には返さない）。 */
export function checkSignature(body, action, now = Date.now()) {
  if (body?.v !== 1) return 'version';
  const { deviceId, publicKey, signature, signedAt } = body;
  if (typeof deviceId !== 'string' || typeof publicKey !== 'string' || typeof signature !== 'string' || typeof signedAt !== 'number') return 'fields';
  if (Math.abs(now - signedAt) > CLOCK_SKEW_MS) return 'clock';
  const raw = Buffer.from(publicKey, 'base64url');
  if (raw.length !== 32) return 'key';
  if (createHash('sha256').update(raw).digest('hex') !== deviceId) return 'device';
  try {
    const key = createPublicKey({ key: { kty: 'OKP', crv: 'Ed25519', x: publicKey }, format: 'jwk' });
    const ok = verify(null, Buffer.from(signedText({ ...body, action }), 'utf8'), key, Buffer.from(signature, 'base64url'));
    return ok ? null : 'signature';
  } catch {
    return 'signature';
  }
}

/** `system-presence` の行に、その機器の operator の接続があるか。 */
export function presenceHasOperator(rows, deviceId) {
  const list = Array.isArray(rows) ? rows : Array.isArray(rows?.presence) ? rows.presence : [];
  return list.some((row) => row?.deviceId === deviceId && (row.roles ?? (row.role ? [row.role] : [])).includes('operator'));
}

/**
 * @param deps.allowed   (deviceId) => boolean。登録を許す端末（設定の allowedDevices）。operator の権限を絞った端末に本文を届けないため
 * @param deps.presence  () => Promise<rows>（Gateway の system-presence）。つながっていなければ投げる
 * @param deps.registry  Registry
 * @param deps.sendTest  (entry) => Promise<string>
 * @param deps.status    () => object
 */
export function createHandler({ allowed = () => false, presence, registry, sendTest, status, log = () => {} }) {
  const hits = new Map();
  const limited = (deviceId) => {
    const now = Date.now();
    const recent = (hits.get(deviceId) ?? []).filter((t) => now - t < RATE_WINDOW_MS);
    recent.push(now);
    hits.set(deviceId, recent);
    return recent.length > RATE_LIMIT;
  };

  return async function handle(request, response) {
    const reply = (code, value) => {
      response.writeHead(code, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
      response.end(JSON.stringify(value));
    };
    // Tailscale serve が道の先頭を付けたまま渡しても受ける
    const path = new URL(request.url ?? '/', 'http://local').pathname.replace(/^\/sumahoclaw-push(?=\/|$)/, '') || '/';
    if (request.method === 'GET' && (path === '/status' || path === '/')) return reply(200, { ok: true, ...status() });
    const action = path.slice(1);
    if (request.method !== 'POST' || !ACTIONS.has(action)) return reply(404, { ok: false, error: 'not-found' });

    let size = 0;
    const chunks = [];
    for await (const chunk of request) {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) return reply(413, { ok: false, error: 'too-large' });
      chunks.push(chunk);
    }
    let body;
    try {
      body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    } catch {
      return reply(400, { ok: false, error: 'bad-request' });
    }
    const problem = checkSignature(body, action);
    const who = typeof body?.deviceId === 'string' ? body.deviceId.slice(0, 8) : '?';
    if (problem) {
      log(`http: ${action} refused for ${who} (${problem})`);
      return reply(403, { ok: false, error: 'forbidden' });
    }
    if (limited(body.deviceId)) return reply(429, { ok: false, error: 'rate-limited' });
    // 外すのはいつでも受ける（自分の登録を消すだけ）。登録とテストは、許した端末だけ（CJ レビュー 2026-12-06）
    if (action !== 'unregister' && !allowed(body.deviceId)) {
      log(`http: ${action} refused for ${who} (not in allowedDevices; add "${body.deviceId}" to the config to allow it)`);
      return reply(403, { ok: false, error: 'forbidden' });
    }
    // 外すのは、その機器の鍵の署名だけで受ける（機器の id は公開鍵の SHA-256 なので、ほかの機器の登録は消せない）。
    // Gateway へのつながりを求めると、別の Gateway に移った端末・止まった Gateway からは外せなくなる（コードレビュー 2026-12-11）
    if (action === 'unregister') {
      await registry.remove(body.deviceId);
      log(`http: unregistered ${who}`);
      return reply(200, { ok: true });
    }
    let rows;
    try {
      rows = await presence();
    } catch {
      return reply(503, { ok: false, error: 'gateway-unavailable' });
    }
    if (!presenceHasOperator(rows, body.deviceId)) {
      log(`http: ${action} refused for ${who} (not connected to the gateway)`);
      return reply(403, { ok: false, error: 'forbidden' });
    }

    if (action === 'register') {
      if (typeof body.fcmToken !== 'string' || !body.fcmToken || typeof body.contentKey !== 'string' || Buffer.from(body.contentKey, 'base64url').length !== 32) {
        return reply(400, { ok: false, error: 'bad-request' });
      }
      await registry.upsert({ deviceId: body.deviceId, fcmToken: body.fcmToken, contentKey: body.contentKey, label: typeof body.label === 'string' ? body.label.slice(0, 80) : null });
      log(`http: registered ${who}`);
      return reply(200, { ok: true });
    }
    const entry = registry.find(body.deviceId);
    if (!entry) return reply(404, { ok: false, error: 'not-registered' });
    const result = await sendTest(entry);
    return reply(result === 'ok' ? 200 : 502, { ok: result === 'ok', result });
  };
}

export function listen(handler, listenAddress) {
  const [host, port] = listenAddress.includes(':') ? [listenAddress.slice(0, listenAddress.lastIndexOf(':')), listenAddress.slice(listenAddress.lastIndexOf(':') + 1)] : ['127.0.0.1', listenAddress];
  const server = createServer((request, response) => {
    handler(request, response).catch(() => {
      if (!response.headersSent) response.writeHead(500, { 'content-type': 'application/json' });
      response.end('{"ok":false,"error":"internal"}');
    });
  });
  return new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(Number(port), host, () => resolve(server));
  });
}
