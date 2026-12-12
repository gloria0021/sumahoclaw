// Gateway の出来事から、端末に知らせるものを見つける（spec 011 research R4）。
// 判定はアプリの core/notify（Notifier・ReplyCompletion・AutomationFailure・ApprovalsRepository）と同じ。

/** 会話の行（`sessions.changed` の session、`sessions.list` の行）を読む。 */
export function readSession(row) {
  if (!row || typeof row !== 'object') return null;
  const key = row.key ?? row.sessionKey;
  if (typeof key !== 'string') return null;
  const title = ['label', 'displayName', 'derivedTitle', 'autoLabel']
    .map((k) => (typeof row[k] === 'string' ? row[k].trim() : ''))
    .find(Boolean) ?? null;
  return {
    key,
    agentId: typeof row.agentId === 'string' ? row.agentId : null,
    title,
    running: row.hasActiveRun === true || row.status === 'running' || row.status === 'queued',
  };
}

/** 会話ごとの「実行中か」を覚え、実行中 → 止まった を完了として返す。初めて見た行では完了としない。 */
export class RunTracker {
  #running = new Map();

  /** @returns 完了なら true */
  observe(session, { notify = true } = {}) {
    const was = this.#running.get(session.key);
    this.#running.set(session.key, session.running);
    return notify && was === true && !session.running;
  }

  get size() { return this.#running.size; }
}

/** 自動化の会話（`agent:<id>:cron:<ジョブの id>…`）のジョブの id。自動化でなければ null（アプリの automationJobId と同じ）。 */
export function automationJobId(key) {
  const parts = typeof key === 'string' ? key.split(':') : [];
  return parts.length >= 4 && parts[0] === 'agent' && parts[2] === 'cron' && parts[3] ? parts[3] : null;
}

/** ジョブの届け方が none（結果をどこにも届けない）か。会話に出ないジョブは通知もしない（アプリの isSilentDelivery と同じ）。 */
export function isSilentJob(job) {
  return job?.delivery?.mode === 'none';
}

const APPROVAL_KINDS = { 'exec.approval': 'exec', 'plugin.approval': 'plugin' };
const DECISIONS = { 'allow-once': 'once', 'allow-always': 'always', deny: 'deny' };

/** `exec.approval.*` / `plugin.approval.*` なら種類と requested / resolved。 */
export function approvalEvent(name) {
  for (const [prefix, kind] of Object.entries(APPROVAL_KINDS)) {
    if (name === `${prefix}.requested`) return { kind, resolved: false };
    if (name === `${prefix}.resolved`) return { kind, resolved: true };
  }
  return null;
}

/** 承認待ちの行を読む（アプリの parsePendingApproval と同じ）。 */
export function readApproval(kind, row) {
  const request = row?.request;
  if (!request || typeof row.id !== 'string' || !row.id.trim()) return null;
  const detail = request[kind === 'exec' ? 'command' : 'title'];
  if (typeof detail !== 'string' || !detail.trim()) return null;
  const created = row.createdAtMs;
  const expires = row.expiresAtMs;
  if (typeof created !== 'number' || typeof expires !== 'number' || expires <= created) return null;
  const advertised = request.allowedDecisions;
  const decisions = advertised === undefined
    ? ['deny', 'once']
    : Array.isArray(advertised) ? advertised.map((d) => DECISIONS[d]).filter(Boolean) : [];
  const target = [request.host, request.nodeId, request.cwd, request.resolvedPath, request.pluginId]
    .filter((v) => typeof v === 'string' && v);
  const warning = request[kind === 'exec' ? 'warningText' : 'description'];
  return {
    id: row.id,
    kind,
    detail,
    warning: typeof warning === 'string' && warning.trim() ? warning : null,
    agentId: typeof request.agentId === 'string' ? request.agentId : null,
    sessionKey: typeof request.sessionKey === 'string' ? request.sessionKey : null,
    target: [...new Set(target)],
    createdAtMs: created,
    expiresAtMs: expires,
    decisions,
  };
}

/** `cron` の出来事が「実行が終わって失敗した」ものなら、その中身（アプリの automationFailure と同じ）。 */
export function automationFailure(payload) {
  if (!payload || payload.action !== 'finished') return null;
  const job = payload.job;
  const state = job?.state;
  const status = payload.status ?? state?.lastRunStatus ?? state?.lastStatus;
  if (status !== 'error') return null;
  const jobId = payload.jobId ?? job?.id;
  if (typeof jobId !== 'string') return null;
  const error = typeof payload.error === 'string'
    ? payload.error.split('\n').find((line) => line.trim())?.trim() ?? null
    : null;
  return {
    jobId,
    name: typeof job?.name === 'string' ? job.name : null,
    agentId: typeof job?.agentId === 'string' ? job.agentId : null,
    error,
    runAt: payload.runAtMs ?? state?.lastRunAtMs ?? null,
  };
}

/** `agents.list` の応答から id → 名前。 */
export function agentNames(root) {
  const names = new Map();
  for (const agent of root?.agents ?? []) {
    if (typeof agent?.id !== 'string') continue;
    names.set(agent.id, agent.identity?.name ?? agent.name ?? agent.id);
  }
  return names;
}
