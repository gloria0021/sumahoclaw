import assert from 'node:assert/strict';
import { test } from 'node:test';
import { aadOf, automationResultFor, BODY_LIMIT_BYTES, decryptBody, encryptBody, fitApproval, plainText, refOf, replyBody, replyToNotify } from '../lib/content.mjs';

// アプリの PushCryptoTest と同じ試験の値（送り手で作ったものを端末で解けることを、両方のテストで確かめる）
export const VECTOR = {
  key: 'AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8',
  nonce: Buffer.from('000102030405060708090a0b', 'hex'),
  aad: aadOf('reply', '1796513583849', 'agent:kino:main'),
  body: { agentName: 'キノ', sessionTitle: '朝の予定', text: '今日は晴れ。', replyId: 'm1' },
  sealed: 'AAECAwQFBgcICQoLPCC3fKCLtlXsLPKpi8ub7y41BLrSV30PXRSW7HIHVNt1fMveleP0BOlH_kNsPaDdQMNCoXiixqJLtRA7_Fh_CGeZJft8N7_V_9YmjW8NLMQa-KwSGhoaDN_HvKFJ0sTnujeFq4B91jKZW6LVKA4U',
};

test('encrypt and decrypt round trip with AAD', () => {
  const sealed = encryptBody(VECTOR.key, VECTOR.aad, VECTOR.body, VECTOR.nonce);
  assert.deepEqual(decryptBody(VECTOR.key, VECTOR.aad, sealed), VECTOR.body);
  assert.throws(() => decryptBody(VECTOR.key, aadOf('reply', '1796513583849', 'agent:kino:other'), sealed));
});

test('test vector is stable (shared with the app)', () => {
  assert.equal(encryptBody(VECTOR.key, VECTOR.aad, VECTOR.body, VECTOR.nonce), VECTOR.sealed);
});

test('refOf matches per kind', () => {
  assert.equal(refOf('reply', { sessionKey: 's' }), 's');
  assert.equal(refOf('approval', { approvalKind: 'exec', approvalId: 'a' }), 'exec:a');
  assert.equal(refOf('approval-resolved', { approvalKind: 'exec', approvalId: 'a' }), 'exec:a');
  assert.equal(refOf('automation', { jobId: 'j', runAt: 5 }), 'j:5');
  assert.equal(refOf('test', {}), '');
});

test('plainText strips markdown like the app', () => {
  assert.equal(plainText('# 見出し\n**太字** と `code` と [リンク](https://x)\n- 項目'), '見出し\n太字 と code と リンク\n項目');
  assert.equal(plainText('  a \t b  \r\n\n\n\n- c '), 'a b\n\nc');
  assert.equal(plainText('```kotlin\nval a = 1\n```'), 'val a = 1');
});

test('replyToNotify picks the last assistant reply after the last user message', () => {
  const messages = [
    { role: 'user', content: '前の依頼' },
    { role: 'assistant', content: '前の答え', __openclaw: { id: 'old' } },
    { role: 'user', content: '今の依頼' },
    { role: 'assistant', content: [{ type: 'text', text: '途中' }], __openclaw: { id: 'a1' } },
    { role: 'assistant', content: [{ type: 'text', text: '最後の答え\nMEDIA:/tmp/a.png' }], __openclaw: { id: 'a2' } },
    { role: 'assistant', content: 'エラー', isError: true },
  ];
  const reply = replyToNotify(messages);
  assert.equal(reply.id, 'a2');
  assert.equal(reply.markdown, '最後の答え');
  assert.equal(reply.image, true);
  assert.equal(replyToNotify([{ role: 'user', content: 'だけ' }]), null);
  assert.equal(replyToNotify([{ role: 'user', content: 'q' }, { role: 'assistant', content: 'x', timestamp: 5 }]).id, 'i1-5');
  assert.equal(reply.automation, false);
});

test('replyToNotify marks automation results delivered into a conversation', () => {
  const reply = replyToNotify([
    { role: 'assistant', content: '前の答え', timestamp: 1 },
    { role: 'assistant', content: [{ type: 'text', text: '今日の予定' }], timestamp: 9, model: 'automation-result', openclawAutomation: { kind: 'cron', jobId: 'j', runId: 'cron:j:8' }, __openclaw: { id: 'r1' } },
  ]);
  assert.equal(reply.id, 'r1');
  assert.equal(reply.automation, true);
});

test('automationResultFor picks the result of that job and run', () => {
  const result = (id, jobId, ts, text = '結果') => ({ role: 'assistant', content: [{ type: 'text', text }], timestamp: ts, openclawAutomation: { kind: 'cron', jobId }, __openclaw: { id } });
  const messages = [result('old', 'j', 50), { role: 'user', content: 'q', timestamp: 120 }, result('new', 'j', 150, '今日'), result('other', 'k', 160)];
  const found = automationResultFor(messages, 'j', 100);
  assert.equal(found.id, 'new');
  assert.equal(found.markdown, '今日');
  assert.equal(found.automation, true);
  // 実行の始まりより前の結果・別のジョブ・ふつうの応答は選ばない
  assert.equal(automationResultFor([result('old', 'j', 50)], 'j', 100), null);
  assert.equal(automationResultFor([{ role: 'assistant', content: 'x', timestamp: 200 }], 'j', 100), null);
  assert.equal(automationResultFor(messages, 'z', 0), null);
});

test('replyBody clips to 300 chars and marks image-only replies', () => {
  const long = replyBody({ id: 'r', markdown: 'あ'.repeat(400), image: false }, { agentName: 'A', sessionTitle: null });
  assert.equal(Array.from(long.text).length, 301);
  assert.ok(long.text.endsWith('…'));
  const image = replyBody({ id: 'r', markdown: '', image: true }, { agentName: 'A', sessionTitle: 'S' });
  assert.equal(image.text, '');
  assert.equal(image.image, true);
});

test('fitApproval keeps small bodies and clips large ones under the limit', () => {
  const small = { detail: 'ls -la', target: ['/home'], warning: null, decisions: ['once'] };
  assert.deepEqual(fitApproval(small), small);
  const big = fitApproval({ detail: 'コ'.repeat(3000), target: ['/home'], warning: '危ない', decisions: ['once', 'deny'] });
  assert.equal(big.truncated, true);
  assert.ok(big.detail.endsWith('…'));
  assert.ok(Buffer.byteLength(JSON.stringify(big)) <= BODY_LIMIT_BYTES);
  assert.deepEqual(big.target, ['/home']);
});
