import { defineFeatureContract } from "openclaw/plugin-sdk/feature-contract";
import { defineFeaturePlugin } from "openclaw/plugin-sdk/feature-plugin";

// 裏側の仕事は無い（操作もツールも持たない）。Control UI のページ（src/control-ui.ts）を届けるためだけのプラグイン
const contract = defineFeatureContract({ pluginId: "claws-office", operations: {}, events: {} });

export default defineFeaturePlugin({
  contract,
  name: "Claws Office",
  description: "SumahoClaw のバーチャルオフィスを Control UI のページに出す。",
  setup() {
    return {};
  },
});
