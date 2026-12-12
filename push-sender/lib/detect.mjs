// Gateway の出来事から、端末に知らせるものを見つける（spec 011 research R4）。
// 判定はアプリの core/notify（Notifier・ReplyCompletion・ApprovalsRepository）と同じ。
// 知らせるのは「会話に出たメッセージ」だけ。アプリの一覧に出さない自動化の会話（作業用）は見ない（マスター指摘 2026-12-13）。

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
  const updatedAt = [row.lastActivityAt, row.updatedAt].find((v) => typeof v === 'number') ?? null;
  return {
    key,
    agentId: typeof row.agentId === 'string' ? row.agentId : null,
    title,
    running: row.hasActiveRun === true || row.status === 'running' || row.status === 'queued',
    updatedAt,
    // アプリの SessionSummary.isAutomation と同じ見分け方
    automation: row.createdVia === 'cron' || automationJobId(key) !== null,
  };
}

/**
 * 会話ごとの「実行中か」と最後の動きの時刻を覚え、知らせる契機を返す（アプリの Notifier.onSession と同じ）。
 * - `{ kind: 'completed' }`: 実行中 → 止まった（応答の完了）
 * - `{ kind: 'committed', since }`: 止まったまま新しい動きがあった（自動化の結果が会話に届いたかもしれない。since より新しいものだけ）
 * 初めて見た会話と、自動化の会話では何も返さない。
 */
export class SessionTracker {
  #seen = new Map();

  observe(session, { notify = true } = {}) {
    if (session.automation) return null;
    const prev = this.#seen.get(session.key);
    // 行に時刻が無ければ変わっていない（差分の行は省いた項目を「変化なし」とする）
    const updatedAt = session.updatedAt ?? prev?.updatedAt ?? null;
    this.#seen.set(session.key, { running: session.running, updatedAt });
    if (!notify || !prev || session.running) return null;
    if (prev.running) return { kind: 'completed' };
    if (updatedAt !== null && prev.updatedAt !== null && updatedAt > prev.updatedAt) return { kind: 'committed', since: prev.updatedAt };
    return null;
  }

  get size() { return this.#seen.size; }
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

/** `agents.list` の応答から id → 名前。 */
export function agentNames(root) {
  const names = new Map();
  for (const agent of root?.agents ?? []) {
    if (typeof agent?.id !== 'string') continue;
    names.set(agent.id, agent.identity?.name ?? agent.name ?? agent.id);
  }
  return names;
}
