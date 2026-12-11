import { defineFeaturePlugin } from "openclaw/plugin-sdk/feature-plugin";
import { existsSync } from "node:fs";
import { join } from "node:path";
import { Worker } from "node:worker_threads";
import { contract, MAX_AGENTS } from "./contract.js";
import { dayWindow, type ReplayTimeline } from "./replay-timeline.js";

type AvatarRecord = { preset: number };
type LayoutRecord = { order: string[]; hidden: string[] };
const LAYOUT_KEY = "team";

const replayCache = new Map<string, ReplayTimeline>();
/** 行動記録の読み出しを worker で動かす（大きな DB は数秒かかるので、Gateway の処理を止めない）。 */
function readInWorker(databases: Record<string, string>, start: number, end: number): Promise<ReplayTimeline> {
  return new Promise((resolve, reject) => {
    const worker = new Worker(new URL("./replay-worker.js", import.meta.url), { workerData: { databases, start, end } });
    const timer = setTimeout(() => { void worker.terminate(); reject(new Error("Reading the records timed out")); }, 60_000);
    worker.once("message", (result: { ok: true; timeline: ReplayTimeline } | { ok: false; error: string }) => {
      clearTimeout(timer);
      void worker.terminate();
      if (result.ok) resolve(result.timeline);
      else reject(new Error(result.error));
    });
    worker.once("error", (error) => { clearTimeout(timer); reject(error); });
  });
}

// Control UI のページ（src/control-ui.ts）を届け、キャラクターの選択を Gateway に保存する
export default defineFeaturePlugin({
  contract,
  name: "Claws Office",
  description: "SumahoClaw のバーチャルオフィスを Control UI のページに出す。",
  setup(api, events) {
    // エージェントの id ごとに 1 行。消えないように retained（数で古い行を捨てない）
    let store: ReturnType<typeof api.runtime.state.openKeyedStoreV2<AvatarRecord>> | undefined;
    const open = () => (store ??= api.runtime.state.openKeyedStoreV2<AvatarRecord>({ namespace: "avatars", retention: "retained" }));

    // 並びは 1 件だけ（まるごと差し替える。後から書いたほうが残る）
    let layoutStore: ReturnType<typeof api.runtime.state.openKeyedStoreV2<LayoutRecord>> | undefined;
    const openLayout = () => (layoutStore ??= api.runtime.state.openKeyedStoreV2<LayoutRecord>({ namespace: "layout", retention: "retained" }));
    const readLayout = async () => {
      const value = await openLayout().lookup(LAYOUT_KEY);
      return { layout: value ? { order: [...value.order], hidden: [...value.hidden] } : null };
    };
    const layoutChanged = async () => {
      const result = await readLayout();
      events.emit("layout_changed", result);
      return result;
    };

    const read = async () => {
      const avatars: Record<string, number> = {};
      for (const entry of await open().entries()) {
        if (Number.isInteger(entry.value?.preset)) avatars[entry.key] = entry.value.preset;
      }
      return { avatars };
    };
    const changed = async () => {
      const result = await read();
      events.emit("avatars_changed", result);
      return result;
    };

    return {
      "avatars.get": () => read(),
      "avatars.set": async ({ agentId, preset }) => {
        if (preset === null) await open().delete(agentId);
        else {
          const current = await read();
          if (!(agentId in current.avatars) && Object.keys(current.avatars).length >= MAX_AGENTS) throw new Error("Too many agents");
          await open().register(agentId, { preset });
        }
        return changed();
      },
      // 端末に残っていた選択を初めて上げるとき。Gateway に既にあるエージェントは上書きしない（Gateway が正）
      "avatars.seed": async ({ avatars }) => {
        let added = false;
        for (const [agentId, preset] of Object.entries(avatars)) {
          if (await open().registerIfAbsent(agentId, { preset })) added = true;
        }
        return added ? changed() : read();
      },
      "layout.get": () => readLayout(),
      "layout.set": async ({ layout }) => {
        if (layout === null) await openLayout().delete(LAYOUT_KEY);
        else await openLayout().register(LAYOUT_KEY, { order: [...layout.order], hidden: [...layout.hidden] });
        return layoutChanged();
      },
      // アプリが初めてつないだとき、端末の並びを上げる。Gateway に既にあれば上書きしない（Gateway が正）
      "layout.seed": async ({ layout }) =>
        (await openLayout().registerIfAbsent(LAYOUT_KEY, { order: [...layout.order], hidden: [...layout.hidden] })) ? layoutChanged() : readLayout(),
      // 行動記録: その日の実行と未読を各エージェントの DB から読む（worker で。終わった日は覚えておく）
      "replay.timeline": async ({ date, agentIds, tzOffsetMinutes, days }) => {
        // 翌朝 7 時をまたぐ時間帯は 2 日分を 1 回で読む（つなぎ合わせると、7 時の前に始まった未読が 7 時で切れる。コードレビュー 2026-12-11）
        const { start, end } = dayWindow(date, tzOffsetMinutes, days ?? 1);
        const key = JSON.stringify([start, end, [...agentIds].sort()]);
        const cached = replayCache.get(key);
        if (cached) return cached;
        // 設定は読むだけ（エージェントの場所を引く）。読み取り専用の写しを、場所を引く口の型に合わせて渡す
        const cfg = api.runtime.config.current() as unknown as Parameters<typeof api.runtime.agent.resolveAgentDir>[0];
        const databases: Record<string, string> = {};
        for (const id of agentIds) {
          const file = join(api.runtime.agent.resolveAgentDir(cfg, id), "openclaw-agent.sqlite");
          if (existsSync(file)) databases[id] = file;
        }
        const timeline = await readInWorker(databases, start, end);
        // 終わって 1 時間たった日は、もう増えないので覚えておく（同じ日を何度も見るため）
        if (end < Date.now() - 3_600_000) {
          if (replayCache.size >= 16) replayCache.delete(replayCache.keys().next().value!);
          replayCache.set(key, timeline);
        }
        return timeline;
      },
    };
  },
});
