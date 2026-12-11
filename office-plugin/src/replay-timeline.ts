// 行動記録: 記録から、指定した日のオフィスの 1 日（朝 7 時から 24 時間）を作り直すための状態の並びを読む。
// 読むのは各エージェントの DB（openclaw-agent.sqlite）の時刻と種類だけ。本文は返事の有無（NO_REPLY などでないか）を見るのに読むだけで、返さない。
// DB の表は OpenClaw の内部の形（trajectory_runtime_events・transcript_events）で、公開の口ではない。OpenClaw を更新して形が変わったら
// ここだけを直す（読めなければ例外にし、ページに「この日は作れません」と出す）。
// Gateway の処理を止めないよう、worker（replay-worker.ts）の中で動かす。
import { DatabaseSync } from "node:sqlite";
import { brotliDecompressSync, zstdDecompressSync } from "node:zlib";

/** [title] はログの行に出す会話・ジョブの名前（ページのアクティビティと同じ。中身は返さない）。 */
/** [jobId] はジョブの実行だけ（ページが自動化の登録名を引いて、名前の無い行を補う）。 */
export type ReplayRun = { agentId: string; kind: "session" | "job"; title: string; jobId?: string; start: number; end: number };
export type ReplaySpan = { agentId: string; start: number; end: number };
export type ReplayTimeline = { start: number; end: number; runs: ReplayRun[]; unread: ReplaySpan[] };

/** 1 日の始まり（時）。動画は朝 7 時から 24 時間（マスター指定 2026-12-10）。 */
export const DAY_START_HOUR = 7;
/** 未読のままにする長さの上限（既読の時刻は記録に無いので、利用者が次に頼むまで、長くてもこの時間で既読とみなす）。 */
export const UNREAD_MAX_MS = 3 * 3_600_000;
const SILENT = new Set(["NO_REPLY", "HEARTBEAT_OK", ""]);

/** 'YYYY-MM-DD' とその土地の時差（分）から、朝 7 時と翌朝 7 時のミリ秒。 */
export function dayWindow(date: string, tzOffsetMinutes: number, days = 1): { start: number; end: number } {
  const [y, m, d] = date.split("-").map(Number);
  const start = Date.UTC(y, m - 1, d, DAY_START_HOUR) - tzOffsetMinutes * 60_000;
  return { start, end: start + 86_400_000 * days };
}

const decode = (json: unknown, blob: unknown, codec?: unknown): string | null => {
  if (typeof json === "string" && json) return json;
  if (!(blob instanceof Uint8Array)) return null;
  try {
    return (codec === "br" ? brotliDecompressSync(blob) : zstdDecompressSync(blob)).toString("utf8");
  } catch {
    return null;
  }
};
const textOf = (message: { content?: unknown }): string => {
  const c = message?.content;
  if (typeof c === "string") return c.trim();
  return Array.isArray(c) ? c.filter((p) => p?.type === "text").map((p) => p.text ?? "").join("").trim() : "";
};
const isJob = (key: string | undefined) => key?.split(":")[2] === "cron";
type Row = Record<string, unknown>;

/** [databases] はエージェントの id → DB のパス。 */
export function readTimeline(databases: Record<string, string>, start: number, end: number): ReplayTimeline {
  const runs: (ReplayRun & { user: boolean })[] = [];
  const unreadStarts: { agentId: string; at: number }[] = [];
  for (const [agentId, file] of Object.entries(databases)) {
    const db = new DatabaseSync(file, { readOnly: true });
    try {
      // 実行の始まりと終わり（前後に 1 時間の余裕を見て読み、またぐ実行も拾う）
      type Run = { key?: string; sessionId?: string; start?: number; end?: number; trigger?: string };
      const byRun = new Map<string, Run>();
      const events = db.prepare("select event_json, event_payload, event_codec from trajectory_runtime_events where created_at between ? and ?").all(start - 3_600_000, end + 3_600_000) as Row[];
      for (const r of events) {
        const text = decode(r.event_json, r.event_payload, r.event_codec);
        if (!text || !text.includes('"session.')) continue;
        const e = JSON.parse(text);
        if (e.type !== "session.started" && e.type !== "session.ended") continue;
        const id = String(e.runId ?? e.traceId);
        const run: Run = byRun.get(id) ?? { key: e.sessionKey, sessionId: e.sessionId };
        if (e.type === "session.started") { run.start = Date.parse(e.ts); run.trigger = e.data?.trigger; } else run.end = Date.parse(e.ts);
        byRun.set(id, run);
      }
      // 会話・ジョブの名前（ページのアクティビティと同じ順: label・displayName・derivedTitle・autoLabel）。ジョブは「Automation: 」を外す
      const titles = new Map<string, string>();
      for (const row of db.prepare("select session_key, entry_json from session_nodes").all() as Row[]) {
        try {
          const e = JSON.parse(String(row.entry_json ?? "{}"));
          const key = String(row.session_key);
          const job = isJob(key);
          const label = typeof e.label === "string" ? e.label.replace(/^Automation:\s*/, "").trim() : "";
          const title = job ? (label && label !== "main" ? label : "") : [e.label, e.displayName, e.derivedTitle, e.autoLabel].find((v) => typeof v === "string" && v.trim())?.trim() ?? "";
          if (title) titles.set(key, title.slice(0, 200));
        } catch { /* 読めない行は名前なし */ }
      }
      /** 実行の会話のキー（ジョブは agent:<id>:cron:<jobId>:run:<runId>）から名前。 */
      const titleOf = (key: string | undefined) => (key ? titles.get(key) ?? titles.get(key.replace(/:run:.*$/, "")) ?? "" : "");
      const replies = db.prepare("select event_json, event_zstd from transcript_events where session_id = ? and message_role = 'assistant' and created_at between ? and ?");
      const prompt = db.prepare("select event_json, event_zstd from transcript_events where session_id = ? and message_role = 'user' and created_at between ? and ? order by created_at desc limit 1");
      // 利用者が起こした実行か（チャンネルから届いた利用者の発言には trigger が付かないので、起こした発言の印で見分ける）
      const byUser = (r: { trigger?: string; sessionId?: string; start: number }) => {
        if (r.trigger === "user") return true;
        const row = prompt.get(r.sessionId ?? "", r.start - 120_000, r.start + 2_000) as Row | undefined;
        const text = row && decode(row.event_json, row.event_zstd);
        if (!text) return false;
        const m = JSON.parse(text);
        return ((m.message ?? m).provenance?.kind ?? "external_user") === "external_user";
      };
      for (const r of byRun.values()) {
        if (!r.start || !r.end || r.end < start || r.start >= end) continue;
        const job = isJob(r.key);
        const user = !job && byUser({ trigger: r.trigger, sessionId: r.sessionId, start: r.start });
        const jobId = job ? r.key?.split(":")[3] : undefined;
        runs.push({ agentId, kind: job ? "job" : "session", title: titleOf(r.key), ...(jobId ? { jobId } : {}), start: r.start, end: r.end, user });
        if (job || user) continue;
        // 利用者が起こしたものでない実行（ほかの会話からの依頼など）が返事を残したら、未読ができる
        const said = (replies.all(r.sessionId ?? "", r.start, r.end + 5_000) as Row[]).some((m) => {
          const text = decode(m.event_json, m.event_zstd);
          if (!text) return false;
          const parsed = JSON.parse(text);
          const msg = parsed.message ?? parsed;
          return msg.stopReason === "stop" && !SILENT.has(textOf(msg));
        });
        if (said) unreadStarts.push({ agentId, at: r.end });
      }
      // 自動化の結果が会話に直接届いたもの（announce）も未読
      const results = db.prepare("select created_at from transcript_events where message_role = 'assistant' and created_at between ? and ? and event_json like '%\"automation-result\"%'").all(start, end) as Row[];
      for (const m of results) unreadStarts.push({ agentId, at: Number(m.created_at) });
    } finally {
      db.close();
    }
  }
  const unread = unreadStarts.map((u) => {
    const next = runs.filter((r) => r.agentId === u.agentId && r.user && r.start > u.at).map((r) => r.start).sort((a, b) => a - b)[0];
    return { agentId: u.agentId, start: u.at, end: Math.min(next ?? Infinity, u.at + UNREAD_MAX_MS, end) };
  }).filter((u) => u.end > u.start);
  runs.sort((a, b) => a.start - b.start);
  return { start, end, runs: runs.map(({ user: _user, ...run }) => run), unread };
}
