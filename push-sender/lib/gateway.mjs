// Gateway への operator の接続（spec 011 research R3）。アプリの core/gateway/GatewayClient.kt と同じ手順:
// connect.challenge を待つ → 機器の鍵で v3 の文に署名して connect → hello-ok。tick が途絶えたら閉じてつなぎ直す。
import { EventEmitter } from 'node:events';
import { createHash, createPrivateKey, generateKeyPairSync, sign } from 'node:crypto';
import { hostname } from 'node:os';

export const PROTOCOL_VERSION = 4;
export const ROLE = 'operator';
/** 読むだけと、承認の出来事を受けるだけ（書き込み・管理の権限は持たない）。 */
export const SCOPES = ['operator.read', 'operator.approvals'];
/** 名乗らないと、Gateway は承認のイベントを（コマンドの分も）送ってこない。 */
export const CAPS = ['approvals'];
const CLIENT = { id: 'cli', mode: 'cli', platform: 'linux', deviceFamily: 'server' };
const HANDSHAKE_TIMEOUT_MS = 30_000;
const REQUEST_TIMEOUT_MS = 30_000;
const DEFAULT_TICK_MS = 30_000;
const MIN_RETRY_MS = 1_000;
const MAX_RETRY_MS = 30_000;

// ---- 機器の鍵（Ed25519） ----

/** 新しい機器の鍵。deviceId は公開鍵（生の 32 バイト）の SHA-256 の 16 進（アプリと同じ）。 */
export function createDeviceIdentity() {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  const raw = Buffer.from(publicKey.export({ format: 'jwk' }).x, 'base64url');
  return {
    deviceId: createHash('sha256').update(raw).digest('hex'),
    publicKey: raw.toString('base64url'),
    privateKeyPem: privateKey.export({ format: 'pem', type: 'pkcs8' }).toString(),
    deviceToken: null,
  };
}

/** ASCII の A–Z だけを小文字にする（アプリの normalizeMetadataField と同じ）。 */
export const normalizeMetadataField = (value) => (value ?? '').trim().replace(/[A-Z]/g, (c) => c.toLowerCase());

/** 署名する文（v3。アプリの DeviceAuthPayload.buildV3 と同じ並び）。 */
export function buildV3({ deviceId, clientId, clientMode, role, scopes, signedAtMs, token, nonce, platform, deviceFamily }) {
  return ['v3', deviceId, clientId, clientMode, role, scopes.join(','), String(signedAtMs), token ?? '', nonce,
    normalizeMetadataField(platform), normalizeMetadataField(deviceFamily)].join('|');
}

export const signText = (privateKeyPem, text) =>
  sign(null, Buffer.from(text, 'utf8'), createPrivateKey(privateKeyPem)).toString('base64url');

// ---- 接続 ----

/**
 * 出来事: `state`（connecting / connected / paired-wait / error）、`event`（name, payload）、`hello`、`deviceToken`。
 */
export class GatewayConnection extends EventEmitter {
  #url;
  #token;
  #identity;
  #version;
  #log;
  #ws = null;
  #pending = new Map();
  #counter = 0;
  #stopped = false;
  #retryMs = MIN_RETRY_MS;
  #tickTimer = null;
  state = 'connecting';
  lastEventAt = null;

  constructor({ url, token, identity, version, log = () => {} }) {
    super();
    this.#url = url;
    this.#token = token ?? null;
    this.#identity = identity;
    this.#version = version;
    this.#log = log;
  }

  start() {
    this.#stopped = false;
    this.#open();
  }

  stop() {
    this.#stopped = true;
    clearTimeout(this.#tickTimer);
    this.#ws?.close();
  }

  /** 要求を送って応答を待つ。つながっていなければ失敗する。 */
  request(method, params = {}, timeoutMs = REQUEST_TIMEOUT_MS) {
    const ws = this.#ws;
    if (!ws || this.state !== 'connected') return Promise.reject(new Error('gateway not connected'));
    const id = `r${++this.#counter}`;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.#pending.delete(id);
        reject(new Error(`${method} timed out`));
      }, timeoutMs);
      this.#pending.set(id, { resolve, reject, timer });
      ws.send(JSON.stringify({ type: 'req', id, method, params }));
    });
  }

  #setState(state) {
    if (this.state === state) return;
    this.state = state;
    this.emit('state', state);
  }

  #open() {
    if (this.#stopped) return;
    this.#setState(this.state === 'paired-wait' ? 'paired-wait' : 'connecting');
    let ws;
    try {
      ws = new WebSocket(this.#url);
    } catch (error) {
      this.#log(`gateway: cannot open ${error.message}`);
      this.#retry();
      return;
    }
    this.#ws = ws;
    let handshake = 'challenge';
    const connectId = `connect-${++this.#counter}`;
    const handshakeTimer = setTimeout(() => ws.close(), HANDSHAKE_TIMEOUT_MS);

    ws.addEventListener('message', (message) => {
      let frame;
      try {
        frame = JSON.parse(String(message.data));
      } catch {
        return;
      }
      if (handshake === 'challenge') {
        if (frame.type === 'event' && frame.event === 'connect.challenge') {
          handshake = 'connect';
          ws.send(JSON.stringify({ type: 'req', id: connectId, method: 'connect', params: this.#connectParams(frame.payload) }));
        }
        return;
      }
      if (handshake === 'connect') {
        if (frame.type !== 'res' || frame.id !== connectId) return;
        clearTimeout(handshakeTimer);
        if (!frame.ok) {
          this.#onConnectError(frame.error);
          ws.close();
          return;
        }
        handshake = 'done';
        this.#onHello(frame.payload ?? {});
        return;
      }
      this.#armTick();
      if (frame.type === 'res') {
        const waiter = this.#pending.get(frame.id);
        if (!waiter) return;
        this.#pending.delete(frame.id);
        clearTimeout(waiter.timer);
        if (frame.ok) waiter.resolve(frame.payload);
        else waiter.reject(Object.assign(new Error(frame.error?.message ?? 'request failed'), { gateway: frame.error }));
      } else if (frame.type === 'event' && frame.event !== 'tick') {
        this.lastEventAt = Date.now();
        this.emit('event', frame.event, frame.payload);
      }
    });
    ws.addEventListener('close', () => {
      clearTimeout(handshakeTimer);
      clearTimeout(this.#tickTimer);
      for (const waiter of this.#pending.values()) {
        clearTimeout(waiter.timer);
        waiter.reject(new Error('gateway connection closed'));
      }
      this.#pending.clear();
      if (this.#ws === ws) this.#ws = null;
      if (this.state === 'connected') this.#setState('connecting');
      this.#retry();
    });
    ws.addEventListener('error', () => {});
  }

  #retry() {
    if (this.#stopped) return;
    const wait = this.state === 'paired-wait' ? 3_000 : this.#retryMs;
    this.#retryMs = Math.min(this.#retryMs * 2, MAX_RETRY_MS);
    setTimeout(() => this.#open(), wait).unref?.();
  }

  #connectParams(challenge) {
    const nonce = challenge?.nonce;
    const signedAt = challenge?.ts ?? Date.now();
    const identity = this.#identity;
    const signature = signText(identity.privateKeyPem, buildV3({
      deviceId: identity.deviceId,
      clientId: CLIENT.id,
      clientMode: CLIENT.mode,
      role: ROLE,
      scopes: SCOPES,
      signedAtMs: signedAt,
      token: this.#token,
      nonce,
      platform: CLIENT.platform,
      deviceFamily: CLIENT.deviceFamily,
    }));
    return {
      minProtocol: PROTOCOL_VERSION,
      maxProtocol: PROTOCOL_VERSION,
      client: {
        id: CLIENT.id,
        displayName: `SumahoClaw push sender (${hostname()})`,
        version: this.#version,
        platform: CLIENT.platform,
        deviceFamily: CLIENT.deviceFamily,
        mode: CLIENT.mode,
        instanceId: identity.deviceId.slice(0, 16),
      },
      caps: CAPS,
      role: ROLE,
      scopes: SCOPES,
      auth: { ...(this.#token ? { token: this.#token } : {}), ...(identity.deviceToken ? { deviceToken: identity.deviceToken } : {}) },
      device: { id: identity.deviceId, publicKey: identity.publicKey, signature, signedAt, nonce },
      locale: 'ja-JP',
      userAgent: `sumahoclaw-push-sender/${this.#version} (node)`,
    };
  }

  #onConnectError(error) {
    const code = error?.details?.code ?? error?.code;
    if (code === 'PAIRING_REQUIRED' || error?.code === 'NOT_PAIRED') {
      this.#log(`gateway: waiting for pairing approval of device ${this.#identity.deviceId.slice(0, 8)} (approve it in the Control UI)`);
      this.#setState('paired-wait');
      return;
    }
    if (code === 'AUTH_DEVICE_TOKEN_MISMATCH' && this.#identity.deviceToken) {
      this.#identity.deviceToken = null;
      this.emit('deviceToken', null);
      return;
    }
    this.#log(`gateway: connect refused ${error?.code ?? ''} ${code ?? ''} ${error?.message ?? ''}`.trim());
    this.#setState('error');
  }

  #onHello(hello) {
    const token = hello.auth?.deviceToken;
    if (token && token !== this.#identity.deviceToken) {
      this.#identity.deviceToken = token;
      this.emit('deviceToken', token);
    }
    this.#tickMs = hello.policy?.tickIntervalMs ?? DEFAULT_TICK_MS;
    this.#retryMs = MIN_RETRY_MS;
    this.#setState('connected');
    this.#armTick();
    this.emit('hello', hello);
  }

  #tickMs = DEFAULT_TICK_MS;

  /** tick が tickIntervalMs × 2 途絶えたら閉じる（アプリと同じ判定）。 */
  #armTick() {
    clearTimeout(this.#tickTimer);
    const ws = this.#ws;
    this.#tickTimer = setTimeout(() => {
      this.#log('gateway: no frame, reconnecting');
      ws?.close();
    }, this.#tickMs * 2);
    this.#tickTimer.unref?.();
  }
}
