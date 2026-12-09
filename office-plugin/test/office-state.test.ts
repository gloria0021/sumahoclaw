import assert from "node:assert/strict";
import { test } from "node:test";
import { DESK_LINGER_MS, DeskTracker, moved, officeAgents, officePayload, orderedAgents, teamAgents, visibleAgents, withVisibility } from "../src/office-state.ts";

const agents = [{ id: "oracle", name: "Kino" }, { id: "architect", name: "Moonshot" }, { id: "codeholder" }, { id: "blue", name: "Nimble" }, { id: "extra" }];

test("会話とジョブの稼働・未読をエージェントごとにまとめ、座席は 4 人まで", () => {
  const out = officeAgents(agents, [
    { key: "agent:oracle:main", hasActiveRun: true, updatedAt: 10 },
    { key: "agent:architect:cron:job1:run:1", status: "running", lastActivityAt: 20 },
    { key: "agent:codeholder:dashboard:x", agentId: "codeholder", unread: true },
    { key: "agent:blue:main", unread: true, archived: true },
  ]);
  assert.equal(out.length, 4);
  assert.deepEqual(out.map((a) => [a.id, a.running, a.sessionRunning, a.jobRunning, a.unread]), [
    ["oracle", true, true, false, false],
    ["architect", true, false, true, false],
    ["codeholder", false, false, false, true],
    ["blue", false, false, false, false],
  ]);
  assert.equal(out[2].name, "codeholder");
  assert.equal(out[1].updatedAt, 20);
});

test("createdVia が cron なら自動化として数える", () => {
  const [a] = officeAgents([{ id: "oracle" }], [{ key: "agent:oracle:x", createdVia: "cron", status: "queued" }]);
  assert.equal(a.jobRunning, true);
  assert.equal(a.sessionRunning, false);
});

test("動き終わってから 20 秒はデスクに残り、最初に見た更新は動きとみなさない", () => {
  const tracker = new DeskTracker();
  const idle = (updatedAt: number | null, running = false) =>
    officeAgents([{ id: "oracle" }], running ? [{ key: "agent:oracle:main", hasActiveRun: true, updatedAt }] : [{ key: "agent:oracle:main", updatedAt }]);
  let a = idle(100);
  tracker.observe(a, 0);
  assert.equal(tracker.atDesk(a[0], 0), false);
  a = idle(100, true);
  tracker.observe(a, 1_000);
  assert.equal(officePayload(a, tracker, 1_000)[0].busy, true);
  a = idle(100);
  tracker.observe(a, 2_000);
  assert.equal(tracker.atDesk(a[0], 2_000 + DESK_LINGER_MS - 1), true);
  assert.equal(tracker.atDesk(a[0], 2_000 + DESK_LINGER_MS + 1), false);
  assert.equal(tracker.nextExpiry(2_000), 2_000 + DESK_LINGER_MS);
  // 更新時刻が進んだら（短いやり取り）デスクへ
  a = idle(200);
  tracker.observe(a, 60_000);
  assert.equal(officePayload(a, tracker, 60_000)[0].working, true);
});

test("保存したキャラクターだけを preset で渡し、選んでいないエージェントは既定に任せる", () => {
  const tracker = new DeskTracker();
  const a = officeAgents([{ id: "oracle" }, { id: "blue" }], []);
  const out = officePayload(a, tracker, 0, { oracle: 3 });
  assert.equal(out[0].preset, 3);
  assert.equal("preset" in out[1], false);
});

const five = [{ id: "a" }, { id: "b" }, { id: "c" }, { id: "d" }, { id: "e" }];
const ids = (list: { id: string }[]) => list.map((a) => a.id);

test("並び: order に無いものは Gateway の並びで後ろに付き、隠したものを除いて 4 体まで", () => {
  assert.deepEqual(ids(orderedAgents(five, { order: ["e", "c"], hidden: [] })), ["e", "c", "a", "b", "d"]);
  assert.deepEqual(ids(visibleAgents(five, null)), ["a", "b", "c", "d"]);
  assert.deepEqual(ids(visibleAgents(five, { order: ["e"], hidden: ["b"] })), ["e", "a", "c", "d"]);
  assert.deepEqual(ids(visibleAgents(five, { order: [], hidden: ["a", "b", "c", "d", "e"] })), ["a", "b", "c", "d"]);
});

test("出す・出さない: 1 体隠しても上限で隠れていた子は出てこず、0 体・5 体目は受け付けない", () => {
  const hid = withVisibility(null, "b", false, five)!;
  assert.deepEqual(ids(visibleAgents(five, hid)), ["a", "c", "d"]);
  assert.deepEqual(ids(visibleAgents(five, withVisibility(hid, "e", true, five))), ["a", "c", "d", "e"]);
  assert.equal(withVisibility(null, "e", true, five), null);
  assert.equal(withVisibility({ order: [], hidden: ["b", "c", "d", "e"] }, "a", false, five), null);
});

test("上下の移動は隠したものも含めた並びで入れ替える", () => {
  const m = moved({ order: [], hidden: ["e"] }, "c", -1, five);
  assert.deepEqual(m, { order: ["a", "c", "b", "d", "e"], hidden: ["e"] });
  assert.deepEqual(moved(null, "a", -1, five).order, ["a", "b", "c", "d", "e"]);
});

test("システムのエージェントはチームに入れない", () => {
  assert.deepEqual(ids(teamAgents([{ id: "oracle" }, { id: "openclaw", kind: "system" }, { id: "x", kind: "agent" }])), ["oracle", "x"]);
});
