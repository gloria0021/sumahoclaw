import assert from "node:assert/strict";
import { test } from "node:test";
import { ActivityLog, INITIAL_RECENT } from "../src/activity.ts";

const team = new Set(["oracle", "architect"]);

test("開いた最初は、最近の更新と動いているものを古い順に出し、オフィスにいない人は出さない", () => {
  const log = new ActivityLog();
  const out = log.observe(
    [
      { key: "agent:oracle:main", status: "running", lastActivityAt: 500, label: "予定", activitySummary: { text: "カレンダーを\n読んでいる" } },
      { key: "agent:architect:dashboard:a", lastActivityAt: 400, derivedTitle: "オフィス", lastAssistantMessage: { text: "作りました", timestamp: 1 } },
      { key: "agent:architect:cron:job:run:1", lastActivityAt: 300, lastMessagePreview: "提案しました" },
      { key: "agent:blue:main", status: "running", lastActivityAt: 900 },
      ...Array.from({ length: 10 }, (_, i) => ({ key: `agent:oracle:x${i}`, lastActivityAt: 10 + i })),
    ],
    team,
    1000,
  );
  assert.equal(out.length, INITIAL_RECENT + 1);
  const last = out[out.length - 1];
  assert.deepEqual([last.level, last.title, last.text], ["start", "予定", "カレンダーを 読んでいる"]);
  assert.deepEqual(out.slice(-3, -1).map((l) => [l.level, l.kind, l.text]), [["info", "job", "提案しました"], ["info", "session", "作りました"]]);
  assert.equal(out.some((l) => l.agentId === "blue"), false);
});

test("動き始め・中身の進み・終わり・失敗を 1 行ずつ足す", () => {
  const log = new ActivityLog();
  log.observe([{ key: "agent:oracle:main", lastActivityAt: 1 }, { key: "agent:architect:cron:j:run:2", lastActivityAt: 1 }], team, 100);
  log.observe([{ key: "agent:oracle:main", hasActiveRun: true, activitySummary: { text: "検索中" } }, { key: "agent:architect:cron:j:run:2", status: "queued" }], team, 200);
  log.observe([{ key: "agent:oracle:main", hasActiveRun: true, activitySummary: { text: "まとめ中" } }, { key: "agent:architect:cron:j:run:2", status: "failed" }], team, 300);
  const out = log.observe([{ key: "agent:oracle:main", status: "done", lastAssistantMessage: { text: "できました", timestamp: 3 } }, { key: "agent:architect:cron:j:run:2", status: "failed" }], team, 400);
  assert.deepEqual(
    out.filter((l) => l.at >= 200).map((l) => [l.at, l.agentId, l.level, l.text]),
    [
      [200, "oracle", "start", "検索中"],
      [200, "architect", "start", ""],
      [300, "oracle", "progress", "まとめ中"],
      [300, "architect", "failed", ""],
      [400, "oracle", "done", "できました"],
    ],
  );
});

test("動いていないセッションに届いたメッセージも 1 行にし、消えた実行は終わったことにする", () => {
  const log = new ActivityLog();
  log.observe([{ key: "agent:oracle:main", lastMessagePreview: "a" }, { key: "agent:architect:main", status: "running" }], team, 10);
  let out = log.observe([{ key: "agent:oracle:main", lastMessagePreview: "明日の予定です" }, { key: "agent:architect:main", status: "running" }], team, 20);
  assert.deepEqual([out.at(-1)!.level, out.at(-1)!.text], ["info", "明日の予定です"]);
  out = log.observe([{ key: "agent:oracle:main", lastMessagePreview: "明日の予定です" }], team, 30);
  assert.deepEqual([out.at(-1)!.agentId, out.at(-1)!.level], ["architect", "done"]);
});
