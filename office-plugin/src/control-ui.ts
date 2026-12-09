// Control UI に「オフィス」のページを足す。サイドバーの入口から開くと、右のコンテンツ領域いっぱいにバーチャルオフィスを描く。
// 部屋・人・動きはアプリと同じ office.js（app/src/main/assets/office/）をそのまま使う。OpenClaw の API に触れるのはこのファイルだけ。
import {
  defineControlUiPlugin,
  translateControlUiMessage,
  type ControlUiHost,
  type ControlUiSession,
  type ControlUiView,
} from "openclaw/plugin-sdk/control-ui";
import { DeskTracker, officeAgents, officePayload } from "./office-state.js";
import "./control-ui.css";

const PLUGIN_ID = "claws-office";
const PAGE_ID = "office";

const MESSAGES: Record<string, { label: string }> = {
  ja: { label: "オフィス" },
  en: { label: "Office" },
};
const t = (host: ControlUiHost, key: string) =>
  translateControlUiMessage((locale) => MESSAGES[locale.split("-")[0]], host.locale, key);

/** office.js の口のうち、このページが使うもの。 */
type Office = {
  attach(el: HTMLElement): void;
  detach(): void;
  setAgents(agents: unknown[]): void;
  setTheme(theme: { dark: boolean }): void;
  setPaused(paused: boolean): void;
  setReducedMotion(reduced: boolean): void;
};

/** Control UI の外観（ライト・ダーク）。color-scheme が片方だけならそれ、決まっていなければシステムの外観。 */
function isDark(): boolean {
  const scheme = getComputedStyle(document.documentElement).colorScheme;
  const dark = /\bdark\b/.test(scheme), light = /\blight\b/.test(scheme);
  if (dark !== light) return dark;
  return matchMedia("(prefers-color-scheme: dark)").matches;
}

const mount: ControlUiView = (container, context) => {
  const host = context.host;
  const root = document.createElement("div");
  root.className = "claws-office";
  const stage = document.createElement("div");
  stage.className = "claws-office__stage";
  root.append(stage);
  container.append(root);

  let office: Office | null = null;
  let sessions: readonly ControlUiSession[] = [];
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
    office.setAgents(officePayload(agents, tracker, now));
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

  const applyTheme = () => office?.setTheme({ dark: isDark() });
  const themeObserver = new MutationObserver(applyTheme);
  themeObserver.observe(document.documentElement, { attributes: true });
  const darkQuery = matchMedia("(prefers-color-scheme: dark)");
  darkQuery.addEventListener("change", applyTheme);
  const motionQuery = matchMedia("(prefers-reduced-motion: reduce)");
  const applyMotion = () => office?.setReducedMotion(motionQuery.matches);
  motionQuery.addEventListener("change", applyMotion);

  let presented = context.presented;
  // three.js ごと重いので、ページを開いたときに初めて読む
  import("../../app/src/main/assets/office/office.js").then(
    (module: { office: Office }) => {
      if (context.signal.aborted) return;
      office = module.office;
      office.attach(stage);
      applyTheme();
      applyMotion();
      office.setPaused(!presented);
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
