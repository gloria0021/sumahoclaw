import assert from "node:assert/strict";
import { test } from "node:test";
import { ActivityLog, INITIAL_RECENT } from "../src/activity.ts";

const team = new Set(["oracle", "architect"]);

test("開いた最初は、動いているものと最近の更新を新しい順に出し、オフィスにいない人は出さない", () => {
  const log = new ActivityLog();
  const out = log.observe(
    [
      { key: "agent:oracle:main", status: "running", lastActivityAt: 500, label: "予定" },
      { key: "agent:architect:dashboard:a", lastActivityAt: 400, derivedTitle: "オフィス" },
      { key: "agent:architect:cron:job:run:1", lastActivityAt: 300 },
      { key: "agent:blue:main", status: "running", lastActivityAt: 900 },
      ...Array.from({ length: 10 }, (_, i) => ({ key: `agent:oracle:x${i}`, lastActivityAt: 10 + i })),
    ],
    team,
    1000,
  );
  assert.equal(out[0].state, "running");
  assert.equal(out[0].title, "予定");
  assert.deepEqual(out.slice(1, 3).map((e) => [e.state, e.kind, e.title]), [["recent", "session", "オフィス"], ["recent", "job", ""]]);
  assert.equal(out.length, 1 + INITIAL_RECENT);
  assert.equal(out.some((e) => e.agentId === "blue"), false);
});

test("動き始めたら行を足し、終わったら同じ行を終了・失敗にする", () => {
  const log = new ActivityLog();
  log.observe([{ key: "agent:oracle:main", lastActivityAt: 1 }], team, 100);
  let out = log.observe([{ key: "agent:oracle:main", hasActiveRun: true }, { key: "agent:architect:cron:j:run:2", status: "queued" }], team, 200);
  const started = out.filter((e) => e.state === "running");
  assert.equal(started.length, 2);
  assert.equal(started.find((e) => e.agentId === "architect")!.kind, "job");
  out = log.observe([{ key: "agent:oracle:main", status: "done" }, { key: "agent:architect:cron:j:run:2", status: "failed" }], team, 300);
  assert.deepEqual(
    out.filter((e) => e.at === 300).map((e) => [e.agentId, e.state]).sort(),
    [["architect", "failed"], ["oracle", "done"]],
  );
  assert.equal(out.filter((e) => e.sessionKey === "agent:oracle:main" && e.state !== "recent").length, 1);
});

test("一覧から消えた実行は終わったことにする", () => {
  const log = new ActivityLog();
  log.observe([{ key: "agent:oracle:main", status: "running", lastActivityAt: 5 }], team, 10);
  const out = log.observe([], team, 20);
  assert.equal(out[0].state, "done");
  assert.equal(out[0].at, 20);
});
