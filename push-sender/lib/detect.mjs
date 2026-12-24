// Gateway の出来事から、端末に知らせるものを見つける（spec 011 research R4）。
// 判定はアプリの core/notify（Notifier・ReplyCompletion・AutomationRun・ApprovalsRepository）と同じ。
// アプリの一覧に出さない自動化の会話（作業用）の応答は知らせない。自動化は実行の終わりを全部流し、出すかはアプリが決める（2026-12-15）。

/** 自動化の会話（`agent:<id>:cron:<ジョブの id>…`）のジョブの id。自動化でなければ null（アプリの isAutomationSessionKey と同じ）。 */
export function automationJobId(key) {
  const parts = typeof key === 'string' ? key.split(':') : [];
  return parts.length >= 4 && parts[0] === 'agent' && parts[2] === 'cron' && parts[3] ? parts[3] : null;
}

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
    // アプリの SessionSummary.isAutomation と同じ見分け方
    automation: row.createdVia === 'cron' || automationJobId(key) !== null,
  };
}

/**
 * 会話ごとの「実行中か」を覚え、実行中 → 止まった を応答の完了として返す（アプリの Notifier.onSession と同じ）。
 * 初めて見た会話と、自動化の会話（作業用）では返さない。自動化の結果は `cron` の終了の知らせで扱う（[automationRun]）。
 */
export class SessionTracker {
  #running = new Map();

  /** @returns 完了なら true */
  observe(session, { notify = true } = {}) {
    if (session.automation) return false;
    const was = this.#running.get(session.key);
    this.#running.set(session.key, session.running);
    return notify && was === true && !session.running;
  }

  get size() { return this.#running.size; }
}

/**
 * `cron` の出来事が実行の終わりなら、その中身（アプリの automationRun と同じ）。終わりでなければ null。
 * 送り手は判定せずに全部端末へ流し、出すかどうかはアプリが決める（マスター指定 2026-12-15）。
 * delivered: Gateway が結果を届けたか（報告なし・失敗・届け方 none は false）
 */
export function automationRun(payload) {
  if (!payload || payload.action !== 'finished') return null;
  const job = payload.job;
  const jobId = payload.jobId ?? job?.id;
  if (typeof jobId !== 'string' || !jobId) return null;
  const runAt = [payload.runAtMs, job?.state?.lastRunAtMs].find((v) => typeof v === 'number') ?? null;
  return {
    jobId,
    name: typeof job?.name === 'string' ? job.name : null,
    agentId: typeof job?.agentId === 'string' ? job.agentId : null,
    runAt,
    delivered: payload.delivered === true || payload.deliveryStatus === 'delivered',
  };
}

/** ジョブの結果の届け先の会話（`cron.get` の job。作った会話）。無ければ null（アプリの automationDestination と同じ）。 */
export function automationDestination(job) {
  const key = job?.owner?.sessionKey ?? job?.sessionKey;
  return typeof key === 'string' && key ? key : null;
}

/** 会話のキー（`agent:<id>:…`）のエージェントの id。 */
export function agentIdOfKey(key) {
  const parts = typeof key === 'string' ? key.split(':') : [];
  return parts[0] === 'agent' && parts[1] ? parts[1] : null;
}

const APPROVAL_KINDS = { 'exec.approval': 'exec', 'plugin.approval': 'plugin', 'openclaw.approval': 'system-agent' };
/** 種類ごとの、本文と警告に使う項目。設定変更は題がいつも同じなので、変更の中身（description）を本文にする。 */
const APPROVAL_TEXT = {
  exec: { detail: 'command', warning: 'warningText' },
  plugin: { detail: 'title', warning: 'description' },
  'system-agent': { detail: 'description', warning: null },
};
const DECISIONS = { 'allow-once': 'once', 'allow-always': 'always', deny: 'deny' };

/** `exec.approval.*` / `plugin.approval.*` / `openclaw.approval.*` なら種類と requested / resolved。 */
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
  const text = APPROVAL_TEXT[kind];
  const detail = request[text.detail];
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
  const warning = text.warning ? request[text.warning] : null;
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

/** `agents.list` の応答から id → 名前。 */
export function agentNames(root) {
  const names = new Map();
  for (const agent of root?.agents ?? []) {
    if (typeof agent?.id !== 'string') continue;
    names.set(agent.id, agent.identity?.name ?? agent.name ?? agent.id);
  }
  return names;
}
