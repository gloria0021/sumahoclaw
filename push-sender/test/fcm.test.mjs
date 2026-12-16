import assert from 'node:assert/strict';
import { generateKeyPairSync, createVerify } from 'node:crypto';
import { test } from 'node:test';
import { buildJwt, buildMessage, classifyResponse, dataBytes, FcmClient } from '../lib/fcm.mjs';

const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const account = {
  project_id: 'demo', client_email: 'sender@demo.iam.gserviceaccount.com',
  private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }).toString(),
  token_uri: 'https://oauth2.googleapis.com/token',
};

test('buildJwt is a verifiable RS256 token', () => {
  const [header, claims, signature] = buildJwt(account, 1000).split('.');
  assert.equal(JSON.parse(Buffer.from(header, 'base64url')).alg, 'RS256');
  assert.equal(JSON.parse(Buffer.from(claims, 'base64url')).exp, 4600);
  assert.ok(createVerify('RSA-SHA256').update(`${header}.${claims}`).verify(publicKey, Buffer.from(signature, 'base64url')));
});

test('classifyResponse', () => {
  assert.equal(classifyResponse(200, {}), 'ok');
  assert.equal(classifyResponse(404, {}), 'failed');
  assert.equal(classifyResponse(404, { error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } }), 'invalid');
  // 中身の誤り・送り手の設定の誤りでは宛先を捨てない
  assert.equal(classifyResponse(400, { error: { status: 'INVALID_ARGUMENT' } }), 'failed');
  assert.equal(classifyResponse(403, { error: { status: 'PERMISSION_DENIED', details: [{ errorCode: 'SENDER_ID_MISMATCH' }] } }), 'failed');
  assert.equal(classifyResponse(400, { error: { details: [{ errorCode: 'UNREGISTERED' }] } }), 'invalid');
  assert.equal(classifyResponse(429, {}), 'retry');
  assert.equal(classifyResponse(503, {}), 'retry');
  assert.equal(classifyResponse(403, {}), 'failed');
});

function fakeFetch(statuses) {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push(url);
    if (url.includes('oauth2')) return { ok: true, status: 200, json: async () => ({ access_token: 'at' }), headers: new Headers() };
    const status = statuses.shift();
    return { ok: status < 300, status, json: async () => ({}), headers: new Headers() };
  };
  return { fetchImpl, calls };
}

test('send retries 5xx and reuses the access token', async () => {
  const { fetchImpl, calls } = fakeFetch([503, 200, 200]);
  const client = new FcmClient(account, { fetchImpl, sleep: async () => {} });
  assert.equal(await client.send(buildMessage({ token: 't', data: { v: 1 }, ttlSeconds: 60, collapseKey: 'c' })), 'ok');
  assert.equal(await client.send({ token: 't' }), 'ok');
  assert.equal(calls.filter((u) => u.includes('oauth2')).length, 1);
});

test('send gives up after 3 attempts and reports invalid tokens', async () => {
  const failing = new FcmClient(account, { fetchImpl: fakeFetch([500, 500, 500]).fetchImpl, sleep: async () => {} });
  assert.equal(await failing.send({}), 'failed');
  const missing = new FcmClient(account, { fetchImpl: fakeFetch([404]).fetchImpl, sleep: async () => {} });
  assert.equal(await missing.send({}), 'failed');
});

test('dataBytes counts keys and values in UTF-8', () => {
  assert.equal(dataBytes({ a: 'あ', bb: 1 }), 1 + 3 + 2 + 1);
});

test('buildMessage stringifies data and drops nulls', () => {
  const message = buildMessage({ token: 't', data: { v: 1, a: null, b: 'x' }, ttlSeconds: 59.6, collapseKey: 'k' });
  assert.deepEqual(message.data, { v: '1', b: 'x' });
  assert.equal(message.android.ttl, '60s');
  assert.equal(message.android.priority, 'HIGH');
  // 通知を出さないものは通常の優先度（高優先度を後回しにされないよう）
  assert.equal(buildMessage({ token: 't', data: {}, ttlSeconds: 1, collapseKey: 'k', urgent: false }).android.priority, 'NORMAL');
});
