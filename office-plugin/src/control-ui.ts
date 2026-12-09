// Control UI に「オフィス」のページを足す。サイドバーの入口から開くと、右のコンテンツ領域いっぱいにバーチャルオフィスを描く。
// 部屋・人・動きはアプリと同じ office.js（app/src/main/assets/office/）をそのまま使う。OpenClaw の API に触れるのはこのファイルだけ。
// キャラクターの選択は Gateway に保存し（src/index.ts）、アプリと共有する。
import {
  defineControlUiPlugin,
  translateControlUiMessage,
  type ControlUiHost,
  type ControlUiSession,
  type ControlUiView,
} from "openclaw/plugin-sdk/control-ui";
import { createFeatureClient, type FeatureClientContract } from "openclaw/plugin-sdk/feature-contract";
import type { contract } from "./contract.js";
import { DeskTracker, officeAgents, officePayload, SEATS } from "./office-state.js";
import "./control-ui.css";

const PLUGIN_ID = "claws-office";
const PAGE_ID = "office";

// 画面には型だけを持ち込み、スキーマは裏側（src/contract.ts）で確かめる
const browserContract = {
  pluginId: PLUGIN_ID,
  operations: { "avatars.get": { kind: "query" }, "avatars.set": { kind: "action" }, "avatars.seed": { kind: "action" } },
} satisfies FeatureClientContract<typeof contract>;

type Messages = { label: string; characters: string; close: string; character: string; saveFailed: string; shared: string };
const MESSAGES: Record<string, Messages> = {
  ja: {
    label: "オフィス",
    characters: "キャラクター",
    close: "閉じる",
    character: "キャラクター {n}",
    saveFailed: "保存できませんでした。もう一度選んでください。",
    shared: "選んだキャラクターは Gateway に保存し、SumahoClaw のアプリとも共有します。",
  },
  en: {
    label: "Office",
    characters: "Characters",
    close: "Close",
    character: "Character {n}",
    saveFailed: "Could not save. Choose again.",
    shared: "Choices are saved on the Gateway and shared with the SumahoClaw app.",
  },
};
const t = (host: ControlUiHost, key: keyof Messages, params?: Record<string, string>) =>
  translateControlUiMessage((locale) => MESSAGES[locale.split("-")[0]], host.locale, key, params);

/** office.js の口のうち、このページが使うもの。 */
type Office = {
  attach(el: HTMLElement): void;
  detach(): void;
  setAgents(agents: unknown[]): void;
  setTheme(theme: { dark: boolean }): void;
  setPaused(paused: boolean): void;
  setReducedMotion(reduced: boolean): void;
  portraits(size?: number): string[];
};
type OfficeModule = { office: Office; preview: { defaultPreset(id: string): number } };

/** Control UI の外観（ライト・ダーク）。color-scheme が片方だけならそれ、決まっていなければシステムの外観。 */
function isDark(): boolean {
  const scheme = getComputedStyle(document.documentElement).colorScheme;
  const dark = /\bdark\b/.test(scheme), light = /\blight\b/.test(scheme);
  if (dark !== light) return dark;
  return matchMedia("(prefers-color-scheme: dark)").matches;
}

function el<K extends keyof HTMLElementTagNameMap>(tag: K, className?: string, text?: string): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

const mount: ControlUiView = (container, context) => {
  const host = context.host;
  const feature = createFeatureClient<typeof contract>(browserContract, host);
  const root = el("div", "claws-office");
  const stage = el("div", "claws-office__stage");
  const open = el("button", "claws-office__open", t(host, "characters"));
  open.type = "button";
  open.setAttribute("aria-haspopup", "dialog");
  root.append(stage, open);
  container.append(root);

  let module: OfficeModule | null = null;
  let office: Office | null = null;
  let sessions: readonly ControlUiSession[] = [];
  let avatars: Record<string, number> = {};
  let expiry: ReturnType<typeof setTimeout> | undefined;
  const tracker = new DeskTracker();

  // 状態を作って流し込む。デスクに残る時間が切れる人がいれば、その時刻に数え直す
  const push = () => {
    if (!office) return;
    const agents = officeAgents(host.agents.rows, sessions);
    // 読み込み中・つなぎ直しの途中で一時的に空になった一覧は送らない（全員を消して、戻ったときに一瞬で席に置き直してしまう）
    if (!agents.length) return;
    const now = performance.now();
    tracker.observe(agents, now);
    office.setAgents(officePayload(agents, tracker, now, avatars));
    clearTimeout(expiry);
    const next = tracker.nextExpiry(now);
    if (next !== null) expiry = setTimeout(push, next - now + 1);
  };

  const sessionQuery = host.sessions.observe(
    { archived: false, configuredAgentsOnly: true, includeGlobal: false, limit: 200 },
    (snapshot) => {
      if (!snapshot.result) return;
      sessions = snapshot.result.sessions;
      push();
    },
  );
  const unsubscribe = host.subscribe(push);
  // Gateway に保存したキャラクター。アプリや別のブラウザで変えたら、知らせを受けて読み直す
  const stopAvatars = feature.watch("avatars.get", {}, {
    events: ["avatars_changed"],
    onChange(result) {
      avatars = { ...result.avatars };
      push();
      picker?.refresh();
    },
    onError() {
      // 読めなくても、既定のキャラクターで描き続ける
    },
  });

  const applyTheme = () => office?.setTheme({ dark: isDark() });
  const themeObserver = new MutationObserver(applyTheme);
  themeObserver.observe(document.documentElement, { attributes: true });
  const darkQuery = matchMedia("(prefers-color-scheme: dark)");
  darkQuery.addEventListener("change", applyTheme);
  const motionQuery = matchMedia("(prefers-reduced-motion: reduce)");
  const applyMotion = () => office?.setReducedMotion(motionQuery.matches);
  motionQuery.addEventListener("change", applyMotion);

  // ---- キャラクターを選ぶパネル（エージェントごとに、オフィスと同じ組み立てで描いた見本の絵から選ぶ）
  let picker: { refresh(): void; close(): void } | null = null;
  let portraits: string[] | null = null;
  const openPicker = () => {
    if (!module || picker) return;
    portraits ??= module.office.portraits(96);
    const panel = el("div", "claws-office__picker");
    panel.setAttribute("role", "dialog");
    panel.setAttribute("aria-label", t(host, "characters"));
    const header = el("div", "claws-office__picker-header");
    const title = el("h2", undefined, t(host, "characters"));
    const close = el("button", "claws-office__close", "×");
    close.type = "button";
    close.setAttribute("aria-label", t(host, "close"));
    header.append(title, close);
    const note = el("p", "claws-office__note", t(host, "shared"));
    const status = el("p", "claws-office__error");
    status.setAttribute("aria-live", "polite");
    const list = el("div", "claws-office__agents");
    panel.append(header, note, status, list);
    root.append(panel);

    const refresh = () => {
      list.replaceChildren();
      for (const agent of host.agents.rows.slice(0, SEATS)) {
        const chosen = avatars[agent.id] ?? module!.preview.defaultPreset(agent.id);
        const group = el("div", "claws-office__agent");
        group.setAttribute("role", "radiogroup");
        const name = agent.name?.trim() || agent.id;
        group.setAttribute("aria-label", name);
        group.append(el("h3", undefined, name));
        const grid = el("div", "claws-office__grid");
        portraits!.forEach((src, preset) => {
          const choice = el("button", "claws-office__choice");
          choice.type = "button";
          choice.setAttribute("role", "radio");
          choice.setAttribute("aria-checked", String(preset === chosen));
          const label = t(host, "character", { n: String(preset + 1) });
          choice.setAttribute("aria-label", label);
          choice.title = label;
          const image = el("img");
          image.src = src;
          image.alt = "";
          choice.append(image);
          choice.onclick = async () => {
            if (preset === chosen) return;
            status.textContent = "";
            // 先に描き替え、保存の結果はあとから知らせで追いつく（失敗したら元に戻す）
            const before = avatars;
            avatars = { ...avatars, [agent.id]: preset };
            push();
            refresh();
            try {
              const result = await feature.invoke("avatars.set", { agentId: agent.id, preset });
              if (context.signal.aborted) return;
              avatars = { ...result.avatars };
            } catch {
              if (context.signal.aborted) return;
              avatars = before;
              status.textContent = t(host, "saveFailed");
            }
            push();
            picker?.refresh();
          };
          grid.append(choice);
        });
        group.append(grid);
        list.append(group);
      }
    };
    const onKey = (event: KeyboardEvent) => { if (event.key === "Escape") closePicker(); };
    const closePicker = () => {
      document.removeEventListener("keydown", onKey, true);
      panel.remove();
      picker = null;
      open.focus();
    };
    close.onclick = closePicker;
    document.addEventListener("keydown", onKey, true);
    picker = { refresh, close: closePicker };
    refresh();
    close.focus();
  };
  open.onclick = openPicker;
  open.disabled = true;

  let presented = context.presented;
  // three.js ごと重いので、ページを開いたときに初めて読む
  import("../../app/src/main/assets/office/office.js").then(
    (loaded: OfficeModule) => {
      if (context.signal.aborted) return;
      module = loaded;
      office = loaded.office;
      office.attach(stage);
      applyTheme();
      applyMotion();
      office.setPaused(!presented);
      open.disabled = false;
      push();
    },
    (error: unknown) => {
      if (!context.signal.aborted) context.reportError?.(error);
    },
  );

  return {
    // 別のページに移って隠れているあいだは描かない
    update(next) {
      presented = next.presented;
      office?.setPaused(!presented);
    },
    dispose() {
      clearTimeout(expiry);
      picker?.close();
      stopAvatars();
      sessionQuery.dispose();
      unsubscribe();
      themeObserver.disconnect();
      darkQuery.removeEventListener("change", applyTheme);
      motionQuery.removeEventListener("change", applyMotion);
      office?.detach();
      office = null;
      root.remove();
    },
  };
};

export default defineControlUiPlugin({
  id: PLUGIN_ID,
  activate(host) {
    const label = t(host, "label");
    host.ui.registerPage({ id: PAGE_ID, label, mount });
    host.ui.registerNavigation({ id: PAGE_ID, label, page: { id: PAGE_ID }, icon: "building" });
  },
});
