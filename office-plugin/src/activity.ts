// オフィスの右上の「アクティビティ」: どのセッション・ジョブで誰が動いたかを、セッション一覧の移り変わりから作る。
// Gateway には問い合わせず、ページが受け取っている一覧（host.sessions.observe）の差分だけで作る。
import { agentIdOfKey, isAutomationSessionKey, type SessionLike } from "./office-state.ts";

/** 行の状態。running = 動いている、done = 終わった、failed = 失敗で終わった、recent = 開いたときに見えた最近の更新。 */
export type ActivityState = "running" | "done" | "failed" | "recent";

export type ActivityEntry = {
  /** 行の識別子（同じ実行の始まりと終わりで同じ）。 */
  readonly id: string;
  readonly sessionKey: string;
  readonly agentId: string;
  /** セッションの題（無ければ空。画面で「会話」「ジョブ」にする）。 */
  readonly title: string;
  readonly kind: "session" | "job";
  readonly state: ActivityState;
  /** 始まった・終わった・更新された時刻（ms）。 */
  readonly at: number;
};

/** 題に使う欄を持つセッションの行。 */
export type ActivitySession = SessionLike & {
  readonly label?: string;
  readonly displayName?: string;
  readonly derivedTitle?: string;
  readonly autoLabel?: string;
};

/** 残す行の数。 */
export const MAX_ENTRIES = 40;
/** 開いたときに出す、最近の更新の数。 */
export const INITIAL_RECENT = 6;

const FAILED = new Set(["failed", "timeout", "killed", "interrupted"]);
const isRunning = (s: SessionLike) => s.hasActiveRun === true || s.status === "running" || s.status === "queued";

function titleOf(s: ActivitySession): string {
  for (const v of [s.label, s.displayName, s.derivedTitle, s.autoLabel]) {
    const t = v?.trim();
    if (t) return t;
  }
  return "";
}

/**
 * セッション一覧を受け取るたびに、動き始めた・終わったセッションを行にする。新しい順に [MAX_ENTRIES] 件まで。
 * [agents] に無いエージェント（オフィスにいない人）のセッションは出さない。
 */
export class ActivityLog {
  private entries: ActivityEntry[] = [];
  private readonly running = new Map<string, string>();
  private first = true;
  private serial = 0;

  observe(sessions: readonly ActivitySession[], agents: ReadonlySet<string>, now: number): readonly ActivityEntry[] {
    const seen = new Set<string>();
    const add: ActivityEntry[] = [];
    for (const s of sessions) {
      if (s.archived) continue;
      const agentId = s.agentId ?? agentIdOfKey(s.key);
      if (!agentId || !agents.has(agentId)) continue;
      seen.add(s.key);
      const base = {
        sessionKey: s.key,
        agentId,
        title: titleOf(s),
        kind: s.createdVia === "cron" || isAutomationSessionKey(s.key) ? ("job" as const) : ("session" as const),
      };
      const at = s.lastActivityAt ?? s.updatedAt ?? now;
      const wasRunning = this.running.get(s.key);
      if (isRunning(s)) {
        if (wasRunning === undefined) {
          const id = `${s.key}#${++this.serial}`;
          this.running.set(s.key, id);
          add.push({ id, ...base, state: "running", at: this.first ? at : now });
        } else {
          this.update(wasRunning, { title: base.title });
        }
      } else if (wasRunning !== undefined) {
        this.running.delete(s.key);
        this.update(wasRunning, { state: s.status && FAILED.has(s.status) ? "failed" : "done", at: now, title: base.title });
      }
    }
    // 一覧から消えた（アーカイブ・削除・オフィスから外れた）実行は、終わったことにする
    for (const [key, id] of [...this.running]) {
      if (seen.has(key)) continue;
      this.running.delete(key);
      this.update(id, { state: "done", at: now });
    }
    if (this.first) {
      // 開いた最初: 動いているものに加えて、最近の更新を少し出す（空の窓にしない）
      const recent = sessions
        .filter((s) => !s.archived && !isRunning(s) && agents.has(s.agentId ?? agentIdOfKey(s.key) ?? ""))
        .map((s) => ({ s, at: s.lastActivityAt ?? s.updatedAt ?? 0 }))
        .filter((x) => x.at > 0)
        .sort((a, b) => b.at - a.at)
        .slice(0, INITIAL_RECENT);
      for (const { s, at } of recent) {
        add.push({
          id: `${s.key}#${++this.serial}`,
          sessionKey: s.key,
          agentId: s.agentId ?? agentIdOfKey(s.key)!,
          title: titleOf(s),
          kind: s.createdVia === "cron" || isAutomationSessionKey(s.key) ? "job" : "session",
          state: "recent",
          at,
        });
      }
      this.first = false;
    }
    if (add.length) this.entries = [...add, ...this.entries];
    this.entries = [...this.entries].sort((a, b) => b.at - a.at).slice(0, MAX_ENTRIES);
    return this.entries;
  }

  private update(id: string, patch: Partial<Pick<ActivityEntry, "state" | "at" | "title">>): void {
    this.entries = this.entries.map((e) => (e.id === id ? { ...e, ...patch, title: patch.title || e.title } : e));
  }
}
