import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { dayWindow, readTimeline } from "../src/replay-timeline.ts";

const TZ = 9 * 60;
const at = (date: string, hm: string) => Date.parse(`${date}T${hm}:00+09:00`);

/** 実行の始まり・終わりと会話の発言だけを持つ、エージェントの DB の写し。 */
function agentDb(dir: string, runs: { id: string; session: string; start: number; end: number; trigger?: string; reply?: boolean }[]): string {
  const file = join(dir, "agent.sqlite");
  const db = new DatabaseSync(file);
  db.exec(`
    create table trajectory_runtime_events (event_json text, event_payload blob, event_codec text, created_at integer);
    create table session_nodes (session_key text, entry_json text);
    create table transcript_events (session_id text, message_role text, event_json text, event_zstd blob, created_at integer);
  `);
  const event = db.prepare("insert into trajectory_runtime_events (event_json, created_at) values (?, ?)");
  const said = db.prepare("insert into transcript_events (session_id, message_role, event_json, created_at) values (?, ?, ?, ?)");
  for (const r of runs) {
    const base = { runId: r.id, sessionKey: `agent:a:${r.session}`, sessionId: r.session };
    event.run(JSON.stringify({ ...base, type: "session.started", ts: new Date(r.start).toISOString(), data: { trigger: r.trigger } }), r.start);
    event.run(JSON.stringify({ ...base, type: "session.ended", ts: new Date(r.end).toISOString() }), r.end);
    if (r.reply) said.run(r.session, "assistant", JSON.stringify({ message: { role: "assistant", stopReason: "stop", content: [{ type: "text", text: "done" }] } }), r.end);
  }
  db.close();
  return file;
}

test("翌朝 7 時をまたぐ未読は、2 日分を読めば 7 時で切れず、利用者が次に頼むまで続く", () => {
  const dir = mkdtempSync(join(tmpdir(), "replay-timeline-"));
  try {
    const file = agentDb(dir, [
      // 06:50〜06:55 にほかの会話からの依頼で動き、返事を残した（未読ができる）
      { id: "r1", session: "s1", start: at("2026-12-11", "06:50"), end: at("2026-12-11", "06:55"), reply: true },
      // 07:30 に利用者が頼んだ（ここで読んだとみなす）
      { id: "r2", session: "s2", start: at("2026-12-11", "07:30"), end: at("2026-12-11", "07:40"), trigger: "user" },
    ]);
    const one = dayWindow("2026-12-10", TZ, 1);
    const cut = readTimeline({ a: file }, one.start, one.end);
    assert.equal(cut.unread[0].end, at("2026-12-11", "07:00"));
    const two = dayWindow("2026-12-10", TZ, 2);
    const whole = readTimeline({ a: file }, two.start, two.end);
    assert.equal(whole.end - whole.start, 2 * 86_400_000);
    assert.deepEqual(whole.unread.map((u) => [u.start, u.end]), [[at("2026-12-11", "06:55"), at("2026-12-11", "07:30")]]);
    assert.equal(whole.runs.length, 2);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
