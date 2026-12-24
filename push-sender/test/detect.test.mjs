import assert from 'node:assert/strict';
import { test } from 'node:test';
import { agentIdOfKey, agentNames, approvalEvent, automationDestination, automationJobId, automationRun, readApproval, readSession, SessionTracker } from '../lib/detect.mjs';

test('SessionTracker reports run completion, not first sight', () => {
  const tracker = new SessionTracker();
  const s = (running) => readSession({ key: 'k', agentId: 'a', hasActiveRun: running });
  assert.equal(tracker.observe(s(false)), false);
  assert.equal(tracker.observe(s(true)), false);
  assert.equal(tracker.observe(s(false)), true);
  assert.equal(tracker.observe(s(false)), false);
  assert.equal(tracker.observe(s(true)), false);
  assert.equal(tracker.observe(s(false), { notify: false }), false);
  const fresh = new SessionTracker();
  assert.equal(fresh.observe(readSession({ key: 'x', status: 'idle' })), false);
  assert.equal(readSession({ key: 'q', status: 'queued' }).running, true);
});

test('SessionTracker ignores automation work sessions (not shown as conversations)', () => {
  const tracker = new SessionTracker();
  const job = (running) => readSession({ key: 'agent:oracle:cron:j:run:1', agentId: 'oracle', hasActiveRun: running });
  assert.equal(job(false).automation, true);
  assert.equal(readSession({ key: 'agent:a:dashboard:x', createdVia: 'cron' }).automation, true);
  assert.equal(readSession({ key: 'agent:a:main' }).automation, false);
  assert.equal(tracker.observe(job(true)), false);
  assert.equal(tracker.observe(job(false)), false);
});

test('automationRun reads every finished run, delivered or not', () => {
  const finished = { action: 'finished', jobId: 'j', status: 'ok', delivered: true, deliveryStatus: 'delivered', runAtMs: 100, job: { id: 'j', name: '朝の予定', agentId: 'oracle' } };
  assert.deepEqual(automationRun(finished), { jobId: 'j', name: '朝の予定', agentId: 'oracle', runAt: 100, delivered: true });
  // 報告なし・失敗・届け方 none も流す（出すかはアプリが決める）
  assert.equal(automationRun({ ...finished, delivered: false, deliveryStatus: 'not-delivered' }).delivered, false);
  assert.equal(automationRun({ action: 'finished', job: { id: 'k', state: { lastRunAtMs: 7 } }, status: 'error' }).runAt, 7);
  assert.equal(automationRun({ action: 'started', jobId: 'j' }), null);
  assert.equal(automationRun({ action: 'finished' }), null);
  assert.equal(automationRun(null), null);
});

test('automationDestination and agentIdOfKey', () => {
  assert.equal(automationDestination({ owner: { sessionKey: 'agent:oracle:main' }, sessionKey: 'agent:x:main' }), 'agent:oracle:main');
  assert.equal(automationDestination({ sessionKey: 'agent:x:main' }), 'agent:x:main');
  assert.equal(automationDestination({}), null);
  assert.equal(agentIdOfKey('agent:oracle:main'), 'oracle');
  assert.equal(agentIdOfKey('global'), null);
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

test('system-agent approvals carry the change itself, not a warning', () => {
  assert.deepEqual(approvalEvent('openclaw.approval.requested'), { kind: 'system-agent', resolved: false });
  assert.deepEqual(approvalEvent('openclaw.approval.resolved'), { kind: 'system-agent', resolved: true });
  const row = {
    approvalKind: 'system-agent', id: 'system-agent:u-1', createdAtMs: 1, expiresAtMs: 100,
    request: { title: 'OpenClaw change', description: 'Set tools.exec.reviewer.model', agentId: 'architect', sessionKey: 's', allowedDecisions: ['allow-once', 'deny'] },
  };
  const item = readApproval('system-agent', row);
  assert.equal(item.id, 'system-agent:u-1');
  assert.equal(item.kind, 'system-agent');
  assert.equal(item.detail, 'Set tools.exec.reviewer.model');
  assert.equal(item.warning, null);
  assert.deepEqual(item.decisions, ['once', 'deny']);
  assert.equal(readApproval('system-agent', { ...row, request: { title: 'OpenClaw change' } }), null);
  // これまでの種類は変えない
  assert.equal(readApproval('plugin', { ...row, request: { title: 'T', description: 'D' } }).warning, 'D');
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
