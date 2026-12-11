import { test } from "node:test";
import assert from "node:assert/strict";
import { clipTimeline, mergeTimelines } from "../src/replay-tracks.js";

const H = 3_600_000;
const day1 = { start: 0, end: 24 * H, runs: [{ agentId: "a", kind: "session", title: "x", start: 23 * H, end: 25 * H }], unread: [] };
const day2 = {
  start: 24 * H, end: 48 * H,
  runs: [
    { agentId: "a", kind: "session", title: "x", start: 23 * H, end: 25 * H },
    { agentId: "a", kind: "job", title: "j", start: 24.5 * H, end: 24.6 * H },
  ],
  unread: [{ agentId: "a", start: 25 * H, end: 26 * H }],
};

test("翌朝 7 時をまたぐ時間帯は 2 日分をつないで切る（1 日分の終わりで切れない）", () => {
  const merged = mergeTimelines(day1, day2);
  assert.equal(merged.start, 0);
  assert.equal(merged.end, 48 * H);
  // 両方に入った実行は 1 つ
  assert.equal(merged.runs.length, 2);
  const clipped = clipTimeline(merged, 23 * H, 25 * H);
  assert.equal(clipped.end - clipped.start, 2 * H);
  assert.equal(clipped.runs.length, 2);
  assert.equal(clipped.unread.length, 0);
});
