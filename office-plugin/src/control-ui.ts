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
import { DeskTracker, moved, officeAgents, officePayload, orderedAgents, teamAgents, visibleAgents, withVisibility, type Layout } from "./office-state.js";
import "./control-ui.css";

const PLUGIN_ID = "claws-office";
const PAGE_ID = "office";

// 画面には型だけを持ち込み、スキーマは裏側（src/contract.ts）で確かめる
const browserContract = {
  pluginId: PLUGIN_ID,
  operations: {
    "avatars.get": { kind: "query" },
    "avatars.set": { kind: "action" },
    "avatars.seed": { kind: "action" },
    "layout.get": { kind: "query" },
    "layout.set": { kind: "action" },
    "layout.seed": { kind: "action" },
  },
} satisfies FeatureClientContract<typeof contract>;

type Messages = {
  label: string; members: string; close: string; character: string; saveFailed: string; shared: string;
  show: string; up: string; down: string; chooseCharacter: string; full: string;
};
const MESSAGES: Record<string, Messages> = {
  ja: {
    label: "オフィス",
    members: "メンバー",
    close: "閉じる",
    character: "キャラクター {n}",
    saveFailed: "保存できませんでした。もう一度操作してください。",
    shared: "オフィスとサイドパネルに出すエージェント（4 体まで）・並び・キャラクターは Gateway に保存し、SumahoClaw のアプリとも共有します。",
    show: "{name} を出す",
    up: "{name} を上へ",
    down: "{name} を下へ",
    chooseCharacter: "{name} のキャラクターを選ぶ",
    full: "出せるのは 4 体までです。",
  },
  en: {
    label: "Office",
    members: "Members",
    close: "Close",
    character: "Character {n}",
    saveFailed: "Could not save. Try again.",
    shared: "The agents shown in the office and sidebar (up to 4), their order, and characters are saved on the Gateway and shared with the SumahoClaw app.",
    show: "Show {name}",
    up: "Move {name} up",
    down: "Move {name} down",
    chooseCharacter: "Choose a character for {name}",
    full: "Up to 4 agents can be shown.",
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
  const open = el("button", "claws-office__open", t(host, "members"));
  open.type = "button";
  open.setAttribute("aria-haspopup", "dialog");
  root.append(stage, open);
  container.append(root);

  let module: OfficeModule | null = null;
  let office: Office | null = null;
  let sessions: readonly ControlUiSession[] = [];
  let avatars: Record<string, number> = {};
  let layout: Layout | null = null;
  let expiry: ReturnType<typeof setTimeout> | undefined;
  const tracker = new DeskTracker();

  // 状態を作って流し込む。デスクに残る時間が切れる人がいれば、その時刻に数え直す
  const push = () => {
    if (!office) return;
    const agents = officeAgents(visibleAgents(teamAgents(host.agents.rows), layout), sessions);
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

  // Gateway に保存した並び（タブとオフィスの席）。アプリや別のブラウザで変えたら読み直す
  const stopLayout = feature.watch("layout.get", {}, {
    events: ["layout_changed"],
    onChange(result) {
      layout = result.layout;
      push();
      picker?.refresh();
    },
    onError() {
      // 読めなくても、Gateway の並びの先頭 4 体で描き続ける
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

  // ---- メンバーのパネル: 出す・出さない（4 体まで）、並び（上下）、キャラクター（オフィスと同じ組み立てで描いた見本の絵）
  let picker: { refresh(): void; close(): void } | null = null;
  let portraits: string[] | null = null;
  const expanded = new Set<string>();
  const openPicker = () => {
    if (!module || picker) return;
    portraits ??= module.office.portraits(96);
    const panel = el("div", "claws-office__picker");
    panel.setAttribute("role", "dialog");
    panel.setAttribute("aria-label", t(host, "members"));
    const header = el("div", "claws-office__picker-header");
    const title = el("h2", undefined, t(host, "members"));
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

    // 先に描き替え、保存の結果はあとから追いつく（失敗したら元に戻す）
    const saveLayout = async (next: Layout) => {
      status.textContent = "";
      const before = layout;
      layout = next;
      push();
      refresh();
      try {
        const result = await feature.invoke("layout.set", { layout: { order: [...next.order], hidden: [...next.hidden] } });
        if (context.signal.aborted) return;
        layout = result.layout;
      } catch {
        if (context.signal.aborted) return;
        layout = before;
        status.textContent = t(host, "saveFailed");
      }
      push();
      picker?.refresh();
    };
    const saveAvatar = async (agentId: string, preset: number) => {
      status.textContent = "";
      const before = avatars;
      avatars = { ...avatars, [agentId]: preset };
      push();
      refresh();
      try {
        const result = await feature.invoke("avatars.set", { agentId, preset });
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

    const button = (className: string, text: string, label: string, focusKey: string) => {
      const b = el("button", className, text);
      b.type = "button";
      b.setAttribute("aria-label", label);
      b.dataset.focusKey = focusKey;
      return b;
    };

    const refresh = () => {
      // 描き直しても、押したボタンにフォーカスを残す
      const focusKey = (document.activeElement as HTMLElement | null)?.dataset?.focusKey;
      list.replaceChildren();
      const agents = teamAgents(host.agents.rows);
      const ordered = orderedAgents(agents, layout);
      const shown = new Set(visibleAgents(agents, layout).map((a) => a.id));
      ordered.forEach((agent, index) => {
        const name = agent.name?.trim() || agent.id;
        const chosen = avatars[agent.id] ?? module!.preview.defaultPreset(agent.id);
        const row = el("div", "claws-office__agent");
        row.classList.toggle("is-hidden", !shown.has(agent.id));
        const line = el("div", "claws-office__agent-line");

        const face = button("claws-office__face", "", t(host, "chooseCharacter", { name }), `face:${agent.id}`);
        face.setAttribute("aria-expanded", String(expanded.has(agent.id)));
        const faceImage = el("img");
        faceImage.src = portraits![chosen] ?? "";
        faceImage.alt = "";
        face.append(faceImage);
        face.onclick = () => {
          if (expanded.has(agent.id)) expanded.delete(agent.id);
          else expanded.add(agent.id);
          refresh();
        };

        const label = el("span", "claws-office__name", name);
        const up = button("claws-office__move", "↑", t(host, "up", { name }), `up:${agent.id}`);
        up.disabled = index === 0;
        up.onclick = () => void saveLayout(moved(layout, agent.id, -1, agents));
        const down = button("claws-office__move", "↓", t(host, "down", { name }), `down:${agent.id}`);
        down.disabled = index === ordered.length - 1;
        down.onclick = () => void saveLayout(moved(layout, agent.id, 1, agents));

        const toggle = el("input", "claws-office__toggle");
        toggle.type = "checkbox";
        toggle.setAttribute("role", "switch");
        toggle.checked = shown.has(agent.id);
        toggle.setAttribute("aria-label", t(host, "show", { name }));
        toggle.dataset.focusKey = `show:${agent.id}`;
        toggle.onchange = () => {
          const next = withVisibility(layout, agent.id, toggle.checked, agents);
          if (!next) {
            toggle.checked = !toggle.checked;
            if (toggle.checked === false) status.textContent = t(host, "full");
            return;
          }
          void saveLayout(next);
        };
        line.append(face, label, up, down, toggle);
        row.append(line);

        if (expanded.has(agent.id)) {
          const grid = el("div", "claws-office__grid");
          grid.setAttribute("role", "radiogroup");
          grid.setAttribute("aria-label", t(host, "chooseCharacter", { name }));
          portraits!.forEach((src, preset) => {
            const choice = button("claws-office__choice", "", t(host, "character", { n: String(preset + 1) }), `avatar:${agent.id}:${preset}`);
            choice.setAttribute("role", "radio");
            choice.setAttribute("aria-checked", String(preset === chosen));
            const image = el("img");
            image.src = src;
            image.alt = "";
            choice.append(image);
            choice.onclick = () => { if (preset !== chosen) void saveAvatar(agent.id, preset); };
            grid.append(choice);
          });
          row.append(grid);
        }
        list.append(row);
      });
      if (focusKey) list.querySelector<HTMLElement>(`[data-focus-key="${CSS.escape(focusKey)}"]`)?.focus();
    };
    const onKey = (event: KeyboardEvent) => { if (event.key === "Escape") closePicker(); };
    // Esc・「戻る」はブラウザの閉じる要求として先に取られることがあるので、CloseWatcher があればそれで受ける（無ければキーで受ける）
    type Watcher = { onclose: (() => void) | null; destroy(): void };
    const Watcher = (window as unknown as { CloseWatcher?: new () => Watcher }).CloseWatcher;
    const watcher = Watcher ? new Watcher() : null;
    if (watcher) watcher.onclose = () => closePicker();
    const closePicker = () => {
      if (!picker) return;
      watcher?.destroy();
      window.removeEventListener("keydown", onKey, true);
      panel.remove();
      picker = null;
      open.focus();
    };
    close.onclick = closePicker;
    window.addEventListener("keydown", onKey, true);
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
      stopLayout();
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
