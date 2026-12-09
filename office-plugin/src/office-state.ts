// Control UI のセッション一覧から、オフィスの 1 人ずつの状態を作る。
// アプリの AgentOffice.kt（officeAgents・DeskTracker・setAgents に渡す中身）と同じ決まり。どちらかを変えたら両方を直す。

/** オフィスの座席の数（office.js の SEATS と同じ）。 */
export const SEATS = 4;

/** 動き終わってからデスクに残る時間（AgentOffice.kt の DESK_LINGER_MS と同じ）。 */
export const DESK_LINGER_MS = 20_000;

/** 使う欄だけを持つセッションの行（Control UI の ControlUiSession の一部）。 */
export type SessionLike = {
  readonly key: string;
  readonly agentId?: string;
  readonly hasActiveRun?: boolean;
  readonly status?: string;
  readonly unread?: boolean;
  readonly createdVia?: string;
  readonly archived?: boolean;
  readonly lastActivityAt?: number;
  readonly updatedAt?: number | null;
};

/** 使う欄だけを持つエージェント（Control UI の ControlUiAgent の一部）。 */
export type AgentLike = {
  readonly id: string;
  readonly name?: string;
  /** Control UI だけが持つ、Gateway が自分で使うエージェント（OpenClaw に質問 など）は "system"。 */
  readonly kind?: string;
};

/** チームのエージェント（Control UI の一覧から、システムのエージェントを除く。アプリの agents.list と同じ顔ぶれ）。 */
export function teamAgents<A extends AgentLike>(agents: readonly A[]): A[] {
  return agents.filter((a) => a.kind !== "system");
}

export type OfficeAgent = {
  id: string;
  name: string;
  /** 会話かジョブが 1 つでも動いている。 */
  running: boolean;
  /** セッションのいちばん新しい更新（ms）。 */
  updatedAt: number | null;
  /** 未読の会話が 1 つでもある。 */
  unread: boolean;
  /** 会話（自動化ではないセッション）が動いている。PC の上にコードの吹き出し。 */
  sessionRunning: boolean;
  /** 自動化（ジョブ）が動いている。PC の上に時計の吹き出し。 */
  jobRunning: boolean;
};

/** office.setAgents に渡す 1 人分。 */
export type OfficePayload = {
  id: string;
  name: string;
  /** キャラクターの番号。選んでいなければ入れない（office.js がエージェントの id から決める）。 */
  preset?: number;
  working: boolean;
  busy: boolean;
  roam: boolean;
  session: boolean;
  job: boolean;
};

/** タブとオフィスの席に出すエージェントの並び（アプリの AgentLayout と同じ形）。 */
export type Layout = { readonly order: readonly string[]; readonly hidden: readonly string[] };

/** 並びの順のすべてのエージェント。order に無いものは Gateway の並びのまま後ろに付ける（AgentLayout.ordered と同じ）。 */
export function orderedAgents<A extends AgentLike>(agents: readonly A[], layout: Layout | null): A[] {
  const order = layout?.order ?? [];
  const rank = new Map(order.map((id, index) => [id, index]));
  return agents
    .map((agent, index) => ({ agent, key: rank.get(agent.id) ?? order.length + index }))
    .sort((a, b) => a.key - b.key)
    .map((x) => x.agent);
}

/** 出すエージェント（並びの先頭から最大 4 体）。すべて隠れていたら先頭から出す（AgentLayout.visible と同じ）。 */
export function visibleAgents<A extends AgentLike>(agents: readonly A[], layout: Layout | null): A[] {
  const ordered = orderedAgents(agents, layout);
  const hidden = new Set(layout?.hidden ?? []);
  const shown = ordered.filter((a) => !hidden.has(a.id));
  return (shown.length ? shown : ordered).slice(0, SEATS);
}

/**
 * 出す・出さないを切り替えた並び（AgentLayout.withVisibility と同じ）。切り替えたあとは「いま出ている以外はすべて隠す」形にする
 * （1 体隠したときに、上限で隠れていた別のエージェントが代わりに出てこないように）。0 体・4 体を超える変更は null。
 */
export function withVisibility(layout: Layout | null, id: string, visible: boolean, agents: readonly AgentLike[]): Layout | null {
  const shown = visibleAgents(agents, layout).map((a) => a.id);
  const next = visible ? [...shown, id] : shown.filter((x) => x !== id);
  if (!next.length || new Set(next).size > SEATS) return null;
  const keep = new Set(next);
  return { order: orderedAgents(agents, layout).map((a) => a.id), hidden: agents.map((a) => a.id).filter((x) => !keep.has(x)) };
}

/** 1 つ上・下へ動かした並び（隠しているものも含めて並びを保存する）。 */
export function moved(layout: Layout | null, id: string, delta: -1 | 1, agents: readonly AgentLike[]): Layout {
  const ids = orderedAgents(agents, layout).map((a) => a.id);
  const from = ids.indexOf(id), to = from + delta;
  if (from >= 0 && to >= 0 && to < ids.length) [ids[from], ids[to]] = [ids[to], ids[from]];
  return { order: ids, hidden: [...(layout?.hidden ?? [])] };
}

/** 自動化の実行のセッションキー（agent:<id>:cron:...）。アプリの isAutomationSessionKey と同じ。 */
export function isAutomationSessionKey(key: string): boolean {
  const parts = key.split(":");
  return parts.length >= 4 && parts[0] === "agent" && parts[2] === "cron";
}

/** セッションキーの持ち主のエージェント（agent:<id>:...）。 */
export function agentIdOfKey(key: string): string | undefined {
  const parts = key.split(":");
  return parts.length >= 2 && parts[0] === "agent" ? parts[1] : undefined;
}

const isRunning = (s: SessionLike) => s.hasActiveRun === true || s.status === "running" || s.status === "queued";
const isAutomation = (s: SessionLike) => s.createdVia === "cron" || isAutomationSessionKey(s.key);

/** エージェントの並び（先頭から [SEATS] 人）と、そのセッションから 1 人ずつの状態を作る。 */
export function officeAgents(agents: readonly AgentLike[], sessions: readonly SessionLike[]): OfficeAgent[] {
  const byAgent = new Map<string, SessionLike[]>();
  for (const s of sessions) {
    if (s.archived) continue;
    const id = s.agentId ?? agentIdOfKey(s.key);
    if (!id) continue;
    const list = byAgent.get(id);
    if (list) list.push(s);
    else byAgent.set(id, [s]);
  }
  return agents.slice(0, SEATS).map((agent) => {
    const all = byAgent.get(agent.id) ?? [];
    // 自動化の実行中も作業中（デスクで仕事）にする（マスター指定 2026-12-06）
    const sessionRunning = all.some((s) => isRunning(s) && !isAutomation(s));
    const jobRunning = all.some((s) => isRunning(s) && isAutomation(s));
    const times = all.map((s) => s.lastActivityAt ?? s.updatedAt).filter((t): t is number => typeof t === "number");
    return {
      id: agent.id,
      name: agent.name?.trim() || agent.id,
      running: sessionRunning || jobRunning,
      updatedAt: times.length ? Math.max(...times) : null,
      unread: all.some((s) => s.unread === true),
      sessionRunning,
      jobRunning,
    };
  });
}

/**
 * 動き始めた・セッションが更新されたらデスクへ向かい、動き終わってからも最低 [DESK_LINGER_MS] はデスクに残る。
 * 時刻はこの画面の経過時間で測る（Gateway の時計とずれていても狂わない）。最初に見た更新時刻は基準にするだけで、動きとみなさない。
 */
export class DeskTracker {
  private readonly until = new Map<string, number>();
  private readonly lastUpdate = new Map<string, number>();
  private readonly wasRunning = new Map<string, boolean>();

  observe(agents: readonly OfficeAgent[], now: number): void {
    for (const a of agents) {
      const prev = this.lastUpdate.get(a.id);
      const updated = prev !== undefined && a.updatedAt !== null && a.updatedAt > prev;
      if (a.running || this.wasRunning.get(a.id) === true || updated) this.until.set(a.id, now + DESK_LINGER_MS);
      if (a.updatedAt !== null) this.lastUpdate.set(a.id, Math.max(prev ?? a.updatedAt, a.updatedAt));
      this.wasRunning.set(a.id, a.running);
    }
  }

  atDesk(a: OfficeAgent, now: number): boolean {
    return a.running || (this.until.get(a.id) ?? 0) > now;
  }

  /** 次にデスクを離れる人が出る時刻（無ければ null）。 */
  nextExpiry(now: number): number | null {
    let next: number | null = null;
    for (const t of this.until.values()) if (t > now && (next === null || t < next)) next = t;
    return next;
  }
}

/**
 * office.setAgents に渡す中身（AgentOffice.kt の payload と同じ）。[avatars] は Gateway に保存したキャラクターの選択で、
 * 選んでいないエージェントは office.js の既定（エージェントの id から決まる）に任せる。
 */
export function officePayload(
  agents: readonly OfficeAgent[],
  tracker: DeskTracker,
  now: number,
  avatars: Readonly<Record<string, number>> = {},
): OfficePayload[] {
  return agents.map((a) => ({
    id: a.id,
    name: a.name,
    ...(Number.isInteger(avatars[a.id]) ? { preset: avatars[a.id] } : {}),
    working: tracker.atDesk(a, now),
    // 動いているあいだだけ、頭の上に作業中の記号（終わって 20 秒デスクで待つあいだは出さない）
    busy: a.running,
    // 手が空いているとき: 未読があれば起きて主にデスクで過ごし、無ければ寝る
    roam: a.unread,
    session: a.sessionRunning,
    job: a.jobRunning,
  }));
}
