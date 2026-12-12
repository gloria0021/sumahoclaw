import assert from 'node:assert/strict';
import { test } from 'node:test';
import { agentNames, approvalEvent, automationJobId, readApproval, readSession, SessionTracker } from '../lib/detect.mjs';

test('SessionTracker reports run completion, not first sight', () => {
  const tracker = new SessionTracker();
  const s = (running) => readSession({ key: 'k', agentId: 'a', hasActiveRun: running });
  assert.equal(tracker.observe(s(false)), null);
  assert.equal(tracker.observe(s(true)), null);
  assert.deepEqual(tracker.observe(s(false)), { kind: 'completed' });
  assert.equal(tracker.observe(s(false)), null);
  const fresh = new SessionTracker();
  assert.equal(fresh.observe(readSession({ key: 'x', status: 'idle' })), null);
  assert.equal(readSession({ key: 'q', status: 'queued' }).running, true);
});

test('SessionTracker reports new activity while idle with the previous time', () => {
  const tracker = new SessionTracker();
  const s = (at) => readSession({ key: 'agent:a:main', agentId: 'a', lastActivityAt: at, updatedAt: 1 });
  assert.equal(tracker.observe(s(10)), null);
  assert.deepEqual(tracker.observe(s(20)), { kind: 'committed', since: 10 });
  assert.equal(tracker.observe(s(20)), null);
  // 差分の行で時刻が省かれていれば、変わっていないとみなす
  assert.equal(tracker.observe(readSession({ key: 'agent:a:main', agentId: 'a' })), null);
  assert.deepEqual(tracker.observe(s(30)), { kind: 'committed', since: 20 });
  assert.equal(tracker.observe(s(40), { notify: false }), null);
});

test('SessionTracker ignores automation work sessions (not shown as conversations)', () => {
  const tracker = new SessionTracker();
  const job = (running) => readSession({ key: 'agent:oracle:cron:j:run:1', agentId: 'oracle', hasActiveRun: running });
  assert.equal(job(false).automation, true);
  assert.equal(readSession({ key: 'agent:a:dashboard:x', createdVia: 'cron' }).automation, true);
  assert.equal(readSession({ key: 'agent:a:main' }).automation, false);
  assert.equal(tracker.observe(job(true)), null);
  assert.equal(tracker.observe(job(false)), null);
});

test('readSession takes the first non-empty title', () => {
  assert.equal(readSession({ key: 'k', label: ' ', displayName: '表示名' }).title, '表示名');
  assert.equal(readSession({}), null);
});

test('approval events and rows', () => {
  assert.deepEqual(approvalEvent('exec.approval.requested'), { kind: 'exec', resolved: false });
  assert.deepEqual(approvalEvent('plugin.approval.resolved'), { kind: 'plugin', resolved: true });
  assert.equal(approvalEvent('cron'), null);
  const row = {
    id: 'ap1', createdAtMs: 1, expiresAtMs: 100,
    request: { command: 'rm -rf build', warningText: '消します', agentId: 'kino', sessionKey: 's', cwd: '/w', host: 'h', allowedDecisions: ['allow-once', 'deny'] },
  };
  const item = readApproval('exec', row);
  assert.equal(item.detail, 'rm -rf build');
  assert.deepEqual(item.decisions, ['once', 'deny']);
  assert.deepEqual(item.target, ['h', '/w']);
  assert.deepEqual(readApproval('exec', { ...row, request: { command: 'x' } }).decisions, ['deny', 'once']);
  assert.equal(readApproval('exec', { ...row, expiresAtMs: 1 }), null);
  assert.equal(readApproval('plugin', row), null);
});

test('agentNames prefers identity name', () => {
  const names = agentNames({ agents: [{ id: 'a', identity: { name: 'キノ' } }, { id: 'b', name: 'B' }, { id: 'c' }] });
  assert.equal(names.get('a'), 'キノ');
  assert.equal(names.get('b'), 'B');
  assert.equal(names.get('c'), 'c');
});

test('automationJobId reads the job id from the key', () => {
  assert.equal(automationJobId('agent:oracle:cron:e9efcedd'), 'e9efcedd');
  assert.equal(automationJobId('agent:oracle:cron:e9efcedd:run:1'), 'e9efcedd');
  assert.equal(automationJobId('agent:oracle:main'), null);
  assert.equal(automationJobId('agent:oracle:cron:'), null);
});
