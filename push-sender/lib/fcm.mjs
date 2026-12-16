// FCM HTTP v1 で送る（spec 011 research R6）。アクセストークンはサービスアカウントの鍵で署名した JWT（RS256）と引き換える。
import { createSign } from 'node:crypto';

const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
/** アクセストークンは 1 時間有効。55 分まで使い回す。 */
const TOKEN_REUSE_MS = 55 * 60_000;
const MAX_ATTEMPTS = 3;

const b64url = (value) => Buffer.from(typeof value === 'string' ? value : JSON.stringify(value)).toString('base64url');

export function buildJwt(account, nowSec = Math.floor(Date.now() / 1000)) {
  const header = { alg: 'RS256', typ: 'JWT' };
  const claims = { iss: account.client_email, scope: SCOPE, aud: account.token_uri ?? TOKEN_URL, iat: nowSec, exp: nowSec + 3600 };
  const unsigned = `${b64url(header)}.${b64url(claims)}`;
  const signature = createSign('RSA-SHA256').update(unsigned).sign(account.private_key).toString('base64url');
  return `${unsigned}.${signature}`;
}

/**
 * 送った結果の分け方。`invalid` は宛先を捨てる、`retry` は待って送り直す、`failed` は諦める（宛先は残す）。
 * 宛先を捨てるのは、宛先の失効が確定した応答（詳細が `UNREGISTERED`）だけ。詳細の無い 404 はプロジェクトなどの設定の誤りかもしれないので捨てない。一般の `INVALID_ARGUMENT`（中身が大きすぎる・形が違う）や
 * 送り手の設定の誤り（`SENDER_ID_MISMATCH`）で端末の登録を消すと、それ以降の通知がすべて止まる（CJ レビュー 2026-12-06）。
 */
export function classifyResponse(status, body) {
  if (status >= 200 && status < 300) return 'ok';
  const codes = [body?.error?.status, ...(Array.isArray(body?.error?.details) ? body.error.details.map((d) => d?.errorCode) : [])];
  if (codes.includes('UNREGISTERED')) return 'invalid';
  if (status === 429 || status >= 500) return 'retry';
  return 'failed';
}

/** FCM の data の上限（キーと値の合計のバイト数）。 */
export const DATA_LIMIT_BYTES = 4096;

export const dataBytes = (data) => Object.entries(data).reduce((n, [k, v]) => n + Buffer.byteLength(k) + Buffer.byteLength(String(v)), 0);

export class FcmClient {
  #account;
  #fetch;
  #sleep;
  #accessToken = null;
  #tokenAt = 0;

  constructor(account, { fetchImpl = fetch, sleep = (ms) => new Promise((r) => setTimeout(r, ms)) } = {}) {
    if (!account?.client_email || !account?.private_key || !account?.project_id) throw new Error('service account file is missing client_email, private_key or project_id');
    this.#account = account;
    this.#fetch = fetchImpl;
    this.#sleep = sleep;
  }

  get projectId() { return this.#account.project_id; }

  async #token() {
    if (this.#accessToken && Date.now() - this.#tokenAt < TOKEN_REUSE_MS) return this.#accessToken;
    const response = await this.#fetch(this.#account.token_uri ?? TOKEN_URL, {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: buildJwt(this.#account) }),
    });
    const body = await response.json().catch(() => ({}));
    if (!response.ok || !body.access_token) throw new Error(`FCM auth failed (${response.status})`);
    this.#accessToken = body.access_token;
    this.#tokenAt = Date.now();
    return this.#accessToken;
  }

  /** @returns 'ok' | 'invalid' | 'failed' */
  async send(message) {
    const url = `https://fcm.googleapis.com/v1/projects/${this.#account.project_id}/messages:send`;
    for (let attempt = 1; ; attempt++) {
      let status = 0;
      let body = {};
      let retryAfter = 0;
      try {
        const response = await this.#fetch(url, {
          method: 'POST',
          headers: { authorization: `Bearer ${await this.#token()}`, 'content-type': 'application/json' },
          body: JSON.stringify({ message }),
        });
        status = response.status;
        body = await response.json().catch(() => ({}));
        retryAfter = Number(response.headers?.get?.('retry-after')) || 0;
        if (status === 401) this.#accessToken = null;
      } catch {
        status = 503;
      }
      const result = status === 401 && attempt < MAX_ATTEMPTS ? 'retry' : classifyResponse(status, body);
      if (result !== 'retry') return result;
      if (attempt >= MAX_ATTEMPTS) return 'failed';
      await this.#sleep(Math.max(retryAfter * 1000, 1000 * 2 ** (attempt - 1)));
    }
  }
}

/**
 * 端末へのメッセージ（contracts/fcm-message.md）。値はすべて文字列。
 * urgent でないものは通常の優先度にする（高優先度で受けて通知を出さないことが続くと、端末がそのアプリの高優先度を後回しにする）。
 */
export function buildMessage({ token, data, ttlSeconds, collapseKey, urgent = true }) {
  const strings = Object.fromEntries(Object.entries(data).filter(([, v]) => v !== undefined && v !== null).map(([k, v]) => [k, String(v)]));
  return { token, data: strings, android: { priority: urgent ? 'HIGH' : 'NORMAL', ttl: `${Math.max(1, Math.round(ttlSeconds))}s`, collapse_key: collapseKey } };
}
