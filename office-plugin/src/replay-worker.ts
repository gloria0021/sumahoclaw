// 行動記録の読み出しを Gateway の処理から離して動かす（大きな DB を読むと数秒かかる）。
import { parentPort, workerData } from "node:worker_threads";
import { readTimeline } from "./replay-timeline.js";

const { databases, start, end } = workerData as { databases: Record<string, string>; start: number; end: number };
try {
  parentPort?.postMessage({ ok: true, timeline: readTimeline(databases, start, end) });
} catch (error) {
  parentPort?.postMessage({ ok: false, error: error instanceof Error ? error.message : String(error) });
}
