import { defineFeaturePlugin } from "openclaw/plugin-sdk/feature-plugin";
import { contract, MAX_AGENTS } from "./contract.js";

type AvatarRecord = { preset: number };
type LayoutRecord = { order: string[]; hidden: string[] };
const LAYOUT_KEY = "team";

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
    };
  },
});
