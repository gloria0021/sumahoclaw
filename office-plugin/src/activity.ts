// オフィスの上の帯の「ログ」: コンソールのログのように、誰がどのセッション・ジョブで何をしたかを 1 行ずつ足していく（マスター指定 2026-12-09）。
// Gateway には問い合わせず、ページが受け取っているセッション一覧（host.sessions.observe）の移り変わりから作る。
import { agentIdOfKey, isAutomationSessionKey, type SessionLike } from "./office-state.ts";

/**
 * 行の種類。start = 動き始めた、progress = 動いているあいだに中身が進んだ、done = 終わった、failed = 失敗で終わった、
 * info = 動いていないセッションの更新（届いたメッセージなど）・開いたときに見えた最近の更新。
 */
export type LogLevel = "start" | "progress" | "done" | "failed" | "info";

export type LogLine = {
  readonly id: string;
  readonly sessionKey: string;
  readonly agentId: string;
  /** セッションの題・ジョブ名（無ければ空。画面で「会話」「ジョブ」にする）。 */
  readonly title: string;
  readonly kind: "session" | "job";
  readonly level: LogLevel;
  /** 1 行の中身（改行・連続する空白は詰める。無ければ空）。 */
  readonly text: string;
  readonly at: number;
};

/** 題と中身に使う欄を持つセッションの行（Control UI の ControlUiSession の一部）。 */
export type ActivitySession = SessionLike & {
  readonly label?: string;
  readonly displayName?: string;
  readonly derivedTitle?: string;
  readonly autoLabel?: string;
  readonly lastMessagePreview?: string;
  readonly activitySummary?: { readonly text?: string };
  readonly lastAssistantMessage?: { readonly text: string; readonly timestamp?: number };
};

/** 残す行の数。 */
export const MAX_LINES = 200;
/** 開いたときに出す、最近の更新の数。 */
export const INITIAL_RECENT = 6;
/** 1 行の中身の長さの上限（画面ではさらに省略記号で切る）。 */
const MAX_TEXT = 240;

const FAILED = new Set(["failed", "timeout", "killed", "interrupted"]);
const isRunning = (s: SessionLike) => s.hasActiveRun === true || s.status === "running" || s.status === "queued";

function titleOf(s: ActivitySession): string {
  for (const v of [s.label, s.displayName, s.derivedTitle, s.autoLabel]) {
    const t = v?.trim();
    if (t) return t;
  }
  return "";
}

function oneLine(text: string | undefined): string {
  const t = (text ?? "").replace(/\s+/g, " ").trim();
  return t.length > MAX_TEXT ? `${t.slice(0, MAX_TEXT - 1)}…` : t;
}

/** いま見せたい中身: 動いているあいだは作業の要約 → 最後のメッセージ、止まっていれば最後の返事 → 最後のメッセージ。 */
function textOf(s: ActivitySession, running: boolean): string {
  const summary = oneLine(s.activitySummary?.text);
  const preview = oneLine(s.lastMessagePreview);
  const reply = oneLine(s.lastAssistantMessage?.text);
  return running ? summary || preview : reply || preview || summary;
}

/**
 * セッション一覧を受け取るたびに、変わったところを行にして足す。古い順（下が新しい）に [MAX_LINES] 行まで。
 * [agents] に無いエージェント（オフィスにいない人）のセッションは出さない。
 */
export class ActivityLog {
  private lines: LogLine[] = [];
  private readonly last = new Map<string, { running: boolean; text: string }>();
  private first = true;
  private serial = 0;

  observe(sessions: readonly ActivitySession[], agents: ReadonlySet<string>, now: number): readonly LogLine[] {
    const add: LogLine[] = [];
    const seen = new Set<string>();
    const line = (s: ActivitySession, agentId: string, level: LogLevel, text: string, at: number): LogLine => ({
      id: `${++this.serial}`,
      sessionKey: s.key,
      agentId,
      title: titleOf(s),
      kind: s.createdVia === "cron" || isAutomationSessionKey(s.key) ? "job" : "session",
      level,
      text,
      at,
    });

    if (this.first) {
      // 開いた最初: 最近の更新を少しと、動いているものを出す（空のログにしない）
      const mine = sessions.filter((s) => !s.archived && agents.has(s.agentId ?? agentIdOfKey(s.key) ?? ""));
      const recent = mine
        .filter((s) => !isRunning(s))
        .map((s) => ({ s, at: s.lastActivityAt ?? s.updatedAt ?? 0 }))
        .filter((x) => x.at > 0)
        .sort((a, b) => b.at - a.at)
        .slice(0, INITIAL_RECENT);
      for (const { s, at } of recent) add.push(line(s, s.agentId ?? agentIdOfKey(s.key)!, "info", textOf(s, false), at));
      for (const s of mine.filter(isRunning)) add.push(line(s, s.agentId ?? agentIdOfKey(s.key)!, "start", textOf(s, true), s.lastActivityAt ?? s.updatedAt ?? now));
    }

    for (const s of sessions) {
      if (s.archived) continue;
      const agentId = s.agentId ?? agentIdOfKey(s.key);
      if (!agentId || !agents.has(agentId)) continue;
      seen.add(s.key);
      const running = isRunning(s);
      const text = textOf(s, running);
      const before = this.last.get(s.key);
      this.last.set(s.key, { running, text });
      if (this.first || !before) continue;
      if (running && !before.running) add.push(line(s, agentId, "start", text, now));
      else if (!running && before.running) add.push(line(s, agentId, s.status && FAILED.has(s.status) ? "failed" : "done", text, now));
      else if (text && text !== before.text) add.push(line(s, agentId, running ? "progress" : "info", text, now));
    }
    // 一覧から消えた（アーカイブ・削除・オフィスから外れた）セッションは忘れる。動いていたものは終わったことにする
    for (const [key, state] of [...this.last]) {
      if (seen.has(key)) continue;
      this.last.delete(key);
      if (state.running) {
        const agentId = agentIdOfKey(key);
        if (agentId) add.push({ id: `${++this.serial}`, sessionKey: key, agentId, title: "", kind: isAutomationSessionKey(key) ? "job" : "session", level: "done", text: "", at: now });
      }
    }
    this.first = false;
    if (add.length) this.lines = [...this.lines, ...add.sort((a, b) => a.at - b.at)].slice(-MAX_LINES);
    return this.lines;
  }
}
