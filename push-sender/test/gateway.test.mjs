import assert from 'node:assert/strict';
import { createHash, createPublicKey, verify } from 'node:crypto';
import { test } from 'node:test';
import { buildV3, createDeviceIdentity, GatewayConnection, normalizeMetadataField, SCOPES } from '../lib/gateway.mjs';

test('device identity: deviceId is sha256 of the raw public key, signatures verify', () => {
  const identity = createDeviceIdentity();
  const raw = Buffer.from(identity.publicKey, 'base64url');
  assert.equal(raw.length, 32);
  assert.equal(identity.deviceId, createHash('sha256').update(raw).digest('hex'));
});

test('buildV3 matches the app layout', () => {
  assert.equal(
    buildV3({ deviceId: 'd', clientId: 'cli', clientMode: 'cli', role: 'operator', scopes: SCOPES, signedAtMs: 5, token: null, nonce: 'n', platform: 'Linux', deviceFamily: 'Server' }),
    'v3|d|cli|cli|operator|operator.read,operator.approvals|5||n|linux|server',
  );
  assert.equal(normalizeMetadataField(' ÄBc '), 'Äbc');
});

// 偽の Gateway: challenge → connect の署名を確かめて hello → 要求に答え、出来事を流す
test('connects, signs the challenge, requests and receives events', async () => {
  const identity = createDeviceIdentity();
  let connectParams;
  // Node には WebSocket のサーバーが組み込まれていないので、HTTP の upgrade を自前で受ける小さな偽物を使う
  const { createServer } = await import('node:http');
  const { createHash: hash } = await import('node:crypto');
  const frames = [];
  const http = createServer();
  const sockets = new Set();
  http.on('upgrade', (req, socket) => {
    sockets.add(socket);
    const accept = hash('sha1').update(req.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
    socket.write(`HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${accept}\r\n\r\n`);
    const send = (obj) => {
      const data = Buffer.from(JSON.stringify(obj));
      const header = data.length < 126 ? Buffer.from([0x81, data.length]) : Buffer.from([0x81, 126, data.length >> 8, data.length & 0xff]);
      socket.write(Buffer.concat([header, data]));
    };
    let buffer = Buffer.alloc(0);
    socket.on('data', (chunk) => {
      buffer = Buffer.concat([buffer, chunk]);
      while (buffer.length >= 2) {
        let length = buffer[1] & 0x7f;
        let offset = 2;
        if (length === 126) { length = buffer.readUInt16BE(2); offset = 4; }
        if (buffer.length < offset + 4 + length) return;
        const mask = buffer.subarray(offset, offset + 4);
        const payload = Buffer.from(buffer.subarray(offset + 4, offset + 4 + length).map((b, i) => b ^ mask[i % 4]));
        const opcode = buffer[0] & 0x0f;
        buffer = buffer.subarray(offset + 4 + length);
        if (opcode !== 1) continue;
        const frame = JSON.parse(payload.toString());
        frames.push(frame);
        if (frame.method === 'connect') {
          connectParams = frame.params;
          send({ type: 'res', id: frame.id, ok: true, payload: { auth: { deviceToken: 'dt' }, policy: { tickIntervalMs: 30000 } } });
          send({ type: 'event', event: 'sessions.changed', payload: { session: { key: 'k' } } });
        } else {
          send({ type: 'res', id: frame.id, ok: true, payload: { echo: frame.method } });
        }
      }
    });
    send({ type: 'event', event: 'connect.challenge', payload: { nonce: 'abc', ts: 1234 } });
  });
  await new Promise((r) => http.listen(0, '127.0.0.1', r));
  const gateway = new GatewayConnection({ url: `ws://127.0.0.1:${http.address().port}`, token: 'gt', identity, version: 'test' });
  const events = [];
  gateway.on('event', (name) => events.push(name));
  const hello = new Promise((r) => gateway.once('hello', r));
  gateway.start();
  await hello;
  // 名乗らないと Gateway は承認のイベントを送ってこない
  assert.deepEqual(connectParams.caps, ['approvals']);
  assert.equal(identity.deviceToken, 'dt');
  assert.deepEqual(connectParams.scopes, SCOPES);
  assert.equal(connectParams.auth.token, 'gt');
  const key = createPublicKey({ key: { kty: 'OKP', crv: 'Ed25519', x: identity.publicKey }, format: 'jwk' });
  const text = buildV3({ deviceId: identity.deviceId, clientId: 'cli', clientMode: 'cli', role: 'operator', scopes: SCOPES, signedAtMs: 1234, token: 'gt', nonce: 'abc', platform: 'linux', deviceFamily: 'server' });
  assert.ok(verify(null, Buffer.from(text), key, Buffer.from(connectParams.device.signature, 'base64url')));
  assert.deepEqual(await gateway.request('system-presence', {}), { echo: 'system-presence' });
  await new Promise((r) => setTimeout(r, 20));
  assert.deepEqual(events, ['sessions.changed']);
  gateway.stop();
  // 偽物は閉じる手順を返さないので、upgrade したソケットを自分で閉じる
  for (const socket of sockets) socket.destroy();
  http.close();
});
