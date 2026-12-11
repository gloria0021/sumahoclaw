import assert from 'node:assert/strict';
import { mkdtemp, rm, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, test } from 'node:test';
import { createDeviceIdentity, signText } from '../lib/gateway.mjs';
import { checkSignature, createHandler, listen, presenceHasOperator, signedText } from '../lib/http.mjs';
import { Registry } from '../lib/registry.mjs';

const dir = await mkdtemp(join(tmpdir(), 'push-sender-'));
after(() => rm(dir, { recursive: true, force: true }));

const device = createDeviceIdentity();
const KEY = Buffer.alloc(32, 7).toString('base64url');

function signed(action, fields = {}) {
  const body = { v: 1, deviceId: device.deviceId, publicKey: device.publicKey, fcmToken: 'tok', contentKey: KEY, label: 'Pixel', signedAt: Date.now(), ...fields };
  body.signature = signText(device.privateKeyPem, signedText({ ...body, action }));
  return body;
}

test('checkSignature accepts a good signature and rejects tampering', () => {
  assert.equal(checkSignature(signed('register'), 'register'), null);
  assert.equal(checkSignature(signed('register'), 'unregister'), 'signature');
  assert.equal(checkSignature({ ...signed('register'), contentKey: Buffer.alloc(32, 8).toString('base64url') }, 'register'), 'signature');
  assert.equal(checkSignature({ ...signed('register'), deviceId: 'f'.repeat(64) }, 'register'), 'device');
  assert.equal(checkSignature(signed('register', { signedAt: Date.now() - 10 * 60_000 }), 'register'), 'clock');
});

test('presenceHasOperator', () => {
  assert.equal(presenceHasOperator([{ deviceId: 'd', roles: ['operator'] }], 'd'), true);
  assert.equal(presenceHasOperator([{ deviceId: 'd', roles: ['node'] }], 'd'), false);
  assert.equal(presenceHasOperator({ presence: [{ deviceId: 'd', role: 'operator' }] }, 'd'), true);
});

test('register, test and unregister over HTTP', async () => {
  const registry = await Registry.open(dir);
  let connected = [{ deviceId: device.deviceId, roles: ['operator'] }];
  let allow = false;
  const sent = [];
  const server = await listen(createHandler({
    allowed: (id) => allow && id === device.deviceId,
    presence: async () => connected,
    registry,
    sendTest: async (entry) => (sent.push(entry.fcmToken), 'ok'),
    status: () => ({ gateway: 'connected', devices: registry.devices.length }),
  }), '127.0.0.1:0');
  const base = `http://127.0.0.1:${server.address().port}`;
  const post = (path, body) => fetch(base + path, { method: 'POST', body: JSON.stringify(body) });
  try {
    // 許していない端末は、署名が正しく Gateway につながっていても登録できない
    assert.equal((await post('/register', signed('register'))).status, 403);
    allow = true;
    assert.equal((await post('/register', signed('register'))).status, 200);
    assert.equal(registry.find(device.deviceId).contentKey, KEY);
    assert.equal((await stat(join(dir, 'devices.json'))).mode & 0o777, 0o600);
    // Tailscale serve の道が付いたままでも受ける
    assert.equal((await post('/sumahoclaw-push/test', signed('test', { contentKey: undefined }))).status, 200);
    assert.deepEqual(sent, ['tok']);
    assert.equal((await (await fetch(`${base}/status`)).json()).devices, 1);
    assert.equal((await post('/register', { ...signed('register'), signature: 'AAAA' })).status, 403);
    connected = [];
    assert.equal((await post('/register', signed('register'))).status, 403);
    // 外すのは Gateway につながっていなくても（別の Gateway に移った・Gateway が止まった端末）、署名だけで受ける
    assert.equal((await post('/unregister', signed('unregister', { fcmToken: '', contentKey: undefined }))).status, 200);
    assert.equal(registry.devices.length, 0);
    // 何度送っても同じ結果
    assert.equal((await post('/unregister', signed('unregister', { fcmToken: '', contentKey: undefined }))).status, 200);
    assert.equal((await post('/unregister', { ...signed('unregister', { fcmToken: '', contentKey: undefined }), signature: 'AAAA' })).status, 403);
    connected = [{ deviceId: device.deviceId, roles: ['operator'] }];
    assert.equal((await post('/nope', {})).status, 404);
  } finally {
    server.close();
  }
});
