import assert from 'node:assert/strict';
import { test } from 'node:test';
import { agentNames, approvalEvent, automationFailure, automationJobId, isSilentJob, readApproval, readSession, RunTracker } from '../lib/detect.mjs';

test('RunTracker reports running -> stopped, not first sight', () => {
  const tracker = new RunTracker();
  const s = (running) => readSession({ key: 'k', agentId: 'a', hasActiveRun: running });
  assert.equal(tracker.observe(s(false)), false);
  assert.equal(tracker.observe(s(true)), false);
  assert.equal(tracker.observe(s(false)), true);
  assert.equal(tracker.observe(s(false)), false);
  const fresh = new RunTracker();
  assert.equal(fresh.observe(readSession({ key: 'x', status: 'idle' })), false);
  assert.equal(readSession({ key: 'q', status: 'queued' }).running, true);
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

test('automationFailure only for finished errors', () => {
  assert.equal(automationFailure({ action: 'finished', status: 'ok', jobId: 'j' }), null);
  assert.equal(automationFailure({ action: 'started', status: 'error', jobId: 'j' }), null);
  const failure = automationFailure({ action: 'finished', jobId: 'j', error: '\n  boom\nmore', job: { name: '朝', agentId: 'a', state: { lastRunStatus: 'error', lastRunAtMs: 9 } } });
  assert.deepEqual(failure, { jobId: 'j', name: '朝', agentId: 'a', error: 'boom', runAt: 9 });
});

test('agentNames prefers identity name', () => {
  const names = agentNames({ agents: [{ id: 'a', identity: { name: 'キノ' } }, { id: 'b', name: 'B' }, { id: 'c' }] });
  assert.equal(names.get('a'), 'キノ');
  assert.equal(names.get('b'), 'B');
  assert.equal(names.get('c'), 'c');
});

test('jobs that deliver nowhere are silent', () => {
  assert.equal(automationJobId('agent:oracle:cron:e9efcedd'), 'e9efcedd');
  assert.equal(automationJobId('agent:oracle:cron:e9efcedd:run:1'), 'e9efcedd');
  assert.equal(automationJobId('agent:oracle:main'), null);
  assert.equal(automationJobId('agent:oracle:cron:'), null);
  assert.equal(isSilentJob({ delivery: { mode: 'none', channel: 'last' } }), true);
  assert.equal(isSilentJob({ delivery: { mode: 'announce' } }), false);
  assert.equal(isSilentJob({}), false);
});
