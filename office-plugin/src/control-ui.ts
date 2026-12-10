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
import { ActivityLog, type LogLine } from "./activity.js";
import { ICONS, type IconName } from "./icons.generated.js";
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
  activity: string; start: string; progress: string; done: string; failed: string; info: string; session: string; job: string;
  openSession: string; focusAgent: string; activityEmpty: string;
  sky: string; skyAuto: string; skyMorning: string; skyNight: string; skyNote: string;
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
    activity: "アクティビティ",
    start: "開始",
    progress: "進行",
    done: "終了",
    failed: "失敗",
    info: "更新",
    session: "会話",
    job: "ジョブ",
    openSession: "{title} を開く",
    focusAgent: "{name} に寄る",
    activityEmpty: "まだ動きはありません。",
    sky: "時間帯",
    skyAuto: "自動",
    skyMorning: "朝",
    skyNight: "夜",
    skyNote: "自動は今の時刻に合わせて、朝・昼・夕方・夜と光が移り変わります。このブラウザに保存します。",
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
    activity: "Activity",
    start: "Started",
    progress: "Progress",
    done: "Done",
    failed: "Failed",
    info: "Updated",
    session: "Chat",
    job: "Job",
    openSession: "Open {title}",
    focusAgent: "Zoom to {name}",
    activityEmpty: "No activity yet.",
    sky: "Time of day",
    skyAuto: "Auto",
    skyMorning: "Morning",
    skyNight: "Night",
    skyNote: "Auto follows the current time, from morning through midday, evening, and night. Saved in this browser.",
  },
};
const t = (host: ControlUiHost, key: keyof Messages, params?: Record<string, string>) =>
  translateControlUiMessage((locale) => MESSAGES[locale.split("-")[0]], host.locale, key, params);

/** office.js の口のうち、このページが使うもの。 */
type Office = {
  attach(el: HTMLElement): void;
  detach(): void;
  setAgents(agents: unknown[]): void;
  setTheme(theme: { mode: Sky }): void;
  setPaused(paused: boolean): void;
  setReducedMotion(reduced: boolean): void;
  portraits(size?: number): string[];
  focus(agentId: string): void;
};
type OfficeModule = { office: Office; preview: { defaultPreset(id: string): number } };

/**
 * オフィスの光（時間帯）。自動は今の時刻で朝・昼・夕方・夜と移り変わり、朝・夜はその見た目に決める（マスター指定 2026-12-10。
 * 前は Control UI の外観のライト・ダークに合わせていた）。このブラウザに保存する。
 */
type Sky = "auto" | "morning" | "night";
const SKIES: readonly Sky[] = ["auto", "morning", "night"];
const SKY_KEY = "claws-office:sky";
function savedSky(): Sky {
  try {
    const value = localStorage.getItem(SKY_KEY);
    return SKIES.includes(value as Sky) ? (value as Sky) : "auto";
  } catch {
    return "auto";
  }
}

/** Hugeicons（アプリと同じ絵）を入れた要素。色は文字の色に従う。 */
function icon(name: IconName): HTMLSpanElement {
  const span = document.createElement("span");
  span.className = "claws-office__icon";
  span.innerHTML = ICONS[name];
  return span;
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
  // 枠を 4 つに分ける: 左下にオフィス（幅・高さとも約 0.9）、上の帯にアクティビティ、右の列にメンバーの顔、右上の角に設定（マスター指定 2026-12-09）
  const open = el("button", "claws-office__open");
  open.type = "button";
  open.setAttribute("aria-haspopup", "dialog");
  open.setAttribute("aria-label", t(host, "members"));
  open.append(icon("settings"));
  const activity = el("section", "claws-office__activity");
  activity.setAttribute("aria-label", t(host, "activity"));
  const activityList = el("ol", "claws-office__activity-list");
  activityList.setAttribute("aria-live", "polite");
  activity.append(activityList);
  // 下が新しい。いちばん下を見ているあいだだけ、新しい行が来たら下へ送る（さかのぼって読んでいるときは動かさない）
  let stickToBottom = true;
  activityList.addEventListener("scroll", () => {
    stickToBottom = activityList.scrollHeight - activityList.scrollTop - activityList.clientHeight < 8;
  });
  const corner = el("div", "claws-office__corner");
  corner.append(open);
  const people = el("ul", "claws-office__people");
  people.setAttribute("aria-label", t(host, "members"));
  root.append(activity, corner, stage, people);
  container.append(root);

  let module: OfficeModule | null = null;
  let office: Office | null = null;
  let sessions: readonly ControlUiSession[] = [];
  let avatars: Record<string, number> = {};
  let layout: Layout | null = null;
  let expiry: ReturnType<typeof setTimeout> | undefined;
  const tracker = new DeskTracker();
  const activityLog = new ActivityLog();
  let entries: readonly LogLine[] = [];
  let activityPortraits: string[] | null = null;
  let activitySignature = "";
  let peopleSignature = "";
  let members: readonly { id: string; name: string; description: string; running: boolean }[] = [];
  /** 右の列の 2D のアバター（Control UI の部品。認証付きで画像を読むのは Control UI に任せる）。描き直すたびに外して付け直す。 */
  const photoHandles: { dispose(): void }[] = [];
  const timeFormat = new Intl.DateTimeFormat(host.locale, { hour: "2-digit", minute: "2-digit" });

  // 右の列: オフィスにいる人のキャラクターと、エージェントの説明（Gateway の設定 agents.entries.<id>.description）。
  // 押すとその人へカメラが寄り、寄っている人を強調する。動いている人は顔の角に印
  const renderPeople = () => {
    const focused = stage.dataset.focus;
    const signature = JSON.stringify([members, focused, avatars, !!activityPortraits]);
    if (signature === peopleSignature) return;
    peopleSignature = signature;
    const focusKey = (document.activeElement as HTMLElement | null)?.dataset?.personKey;
    photoHandles.splice(0).forEach((h) => h.dispose());
    people.replaceChildren();
    for (const m of members) {
      const item = el("li", "claws-office__person");
      item.classList.toggle("is-focused", focused === m.id);
      item.classList.toggle("is-running", m.running);
      const b = el("button", "claws-office__person-button");
      b.type = "button";
      b.dataset.personKey = m.id;
      b.setAttribute("aria-label", t(host, "focusAgent", { name: m.name }));
      // 2D のアバターを顔全体が入る正方形で敷いて右へ黒く溶かし、溶けた所にオフィスのキャラクターを置く。どれだけ似せられているかが見える（マスター指定 2026-12-09）
      const faces = el("span", "claws-office__person-visual");
      const photo = el("span", "claws-office__person-photo");
      photo.setAttribute("aria-hidden", "true");
      faces.append(photo);
      try {
        photoHandles.push(host.components.mountAgentAvatar(photo, { agentId: m.id, label: m.name }));
      } catch {
        photo.remove();
      }
      const faceBox = el("span", "claws-office__person-face-box");
      if (activityPortraits && module) {
        const face = el("img", "claws-office__person-face");
        face.src = activityPortraits[avatars[m.id] ?? module.preview.defaultPreset(m.id)] ?? "";
        face.alt = "";
        faceBox.append(face);
      }
      // 名前は絵の上に大きく重ねる（マスター指定 2026-12-09）
      faces.append(faceBox, el("span", "claws-office__person-name", m.name));
      b.append(faces);
      if (m.description) b.append(el("span", "claws-office__person-description", m.description));
      b.onclick = () => office?.focus(m.id);
      item.append(b);
      people.append(item);
    }
    if (focusKey) people.querySelector<HTMLElement>(`[data-person-key="${CSS.escape(focusKey)}"]`)?.focus();
  };
  // ログの 1 行: [時刻] 小さなキャラクター 印 セッション名・ジョブ名 中身。押すとその人へカメラが寄り、行の右の矢印でそのセッションを開く。
  // オフィスで寄っている人の行は強調する
  const MARK: Record<LogLine["level"], string> = { start: "▶", progress: "·", done: "✓", failed: "✕", info: "·" };
  const renderActivity = () => {
    const team = teamAgents(host.agents.rows);
    const names = new Map(team.map((a) => [a.id, a.name?.trim() || a.id]));
    const focused = stage.dataset.focus;
    // 中身が変わったときだけ描き直す（一覧の知らせは頻繁に来るので、ホバー・スクロール・フォーカスを崩さない）
    const signature = JSON.stringify([entries.length ? entries[entries.length - 1].id : "", entries.length, focused, [...names], avatars, !!activityPortraits]);
    if (signature === activitySignature) return;
    activitySignature = signature;
    const focusKey = (document.activeElement as HTMLElement | null)?.dataset?.activityKey;
    const keepBottom = stickToBottom;
    activityList.replaceChildren();
    if (!entries.length) {
      activityList.append(el("li", "claws-office__log-empty", t(host, "activityEmpty")));
      return;
    }
    for (const line of entries) {
      const name = names.get(line.agentId) ?? line.agentId;
      const title = line.title || t(host, line.kind);
      const item = el("li", "claws-office__log-line");
      item.dataset.level = line.level;
      item.classList.toggle("is-focused", focused === line.agentId);
      const focus = el("button", "claws-office__log-focus");
      focus.type = "button";
      focus.dataset.activityKey = `focus:${line.id}`;
      focus.setAttribute("aria-label", `${name} ${title} ${t(host, line.level)} ${line.text}`);
      focus.append(el("time", "claws-office__log-time", timeFormat.format(line.at)));
      if (activityPortraits && module) {
        const face = el("img", "claws-office__log-face");
        face.src = activityPortraits[avatars[line.agentId] ?? module.preview.defaultPreset(line.agentId)] ?? "";
        face.alt = "";
        focus.append(face);
      }
      focus.append(
        el("span", "claws-office__log-mark", MARK[line.level]),
        el("span", "claws-office__log-title", title),
        el("span", "claws-office__log-text", line.text || t(host, line.level)),
      );
      focus.onclick = () => office?.focus(line.agentId);
      const go = el("button", "claws-office__log-open");
      go.type = "button";
      go.dataset.activityKey = `open:${line.id}`;
      go.setAttribute("aria-label", t(host, "openSession", { title }));
      go.append(icon("chevron_right"));
      go.onclick = () => host.sessions.open({ sessionKey: line.sessionKey, agentId: line.agentId });
      item.append(focus, go);
      activityList.append(item);
    }
    if (keepBottom) activityList.scrollTop = activityList.scrollHeight;
    if (focusKey) activityList.querySelector<HTMLElement>(`[data-activity-key="${CSS.escape(focusKey)}"]`)?.focus({ preventScroll: true });
  };
  // オフィスで人を押して寄ったら（office.js が枠に data-focus を付ける）、その人の行を強調する
  const focusObserver = new MutationObserver(() => { renderActivity(); renderPeople(); });
  focusObserver.observe(stage, { attributes: true, attributeFilter: ["data-focus"] });

  // 状態を作って流し込む。デスクに残る時間が切れる人がいれば、その時刻に数え直す
  const push = () => {
    if (!office) return;
    const agents = officeAgents(visibleAgents(teamAgents(host.agents.rows), layout), sessions);
    // 読み込み中・つなぎ直しの途中で一時的に空になった一覧は送らない（全員を消して、戻ったときに一瞬で席に置き直してしまう）
    if (!agents.length) return;
    const now = performance.now();
    tracker.observe(agents, now);
    office.setAgents(officePayload(agents, tracker, now, avatars));
    entries = activityLog.observe(sessions, new Set(agents.map((a) => a.id)), Date.now());
    const team = teamAgents(host.agents.rows);
    const descriptions = new Map(team.map((a) => [a.id, (a as { description?: string }).description?.trim() ?? ""]));
    members = agents.map((a) => ({ id: a.id, name: a.name, description: descriptions.get(a.id) ?? "", running: a.running }));
    renderActivity();
    renderPeople();
    clearTimeout(expiry);
    const next = tracker.nextExpiry(now);
    if (next !== null) expiry = setTimeout(push, next - now + 1);
  };

  const sessionQuery = host.sessions.observe(
    { archived: false, configuredAgentsOnly: true, includeGlobal: false, includeLastMessage: true, limit: 200 },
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

  let sky = savedSky();
  const applyTheme = () => office?.setTheme({ mode: sky });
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
    const close = el("button", "claws-office__close");
    close.append(icon("close"));
    close.type = "button";
    close.setAttribute("aria-label", t(host, "close"));
    header.append(title, close);
    // 時間帯（自動・朝・夜）
    const skyTitle = el("h3", "claws-office__section", t(host, "sky"));
    const skyRow = el("div", "claws-office__segments");
    skyRow.setAttribute("role", "radiogroup");
    skyRow.setAttribute("aria-label", t(host, "sky"));
    const skyLabel = { auto: "skyAuto", morning: "skyMorning", night: "skyNight" } as const;
    const paintSky = () => skyRow.querySelectorAll("button").forEach((b) => b.setAttribute("aria-checked", String(b.dataset.sky === sky)));
    for (const value of SKIES) {
      const b = el("button", "claws-office__segment", t(host, skyLabel[value]));
      b.type = "button";
      b.setAttribute("role", "radio");
      b.dataset.sky = value;
      b.onclick = () => {
        sky = value;
        try { localStorage.setItem(SKY_KEY, value); } catch { /* 保存できなくても、この画面では当てる */ }
        applyTheme();
        paintSky();
      };
      skyRow.append(b);
    }
    paintSky();
    const skyNote = el("p", "claws-office__note", t(host, "skyNote"));
    const membersTitle = el("h3", "claws-office__section", t(host, "members"));
    const note = el("p", "claws-office__note", t(host, "shared"));
    const status = el("p", "claws-office__error");
    status.setAttribute("aria-live", "polite");
    const list = el("div", "claws-office__agents");
    panel.append(header, skyTitle, skyRow, skyNote, membersTitle, note, status, list);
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

    const button = (className: string, content: string | IconName | null, label: string, focusKey: string, asIcon = false) => {
      const b = el("button", className);
      if (content && asIcon) b.append(icon(content as IconName));
      else if (content) b.textContent = content;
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
        const up = button("claws-office__move", "arrow_up", t(host, "up", { name }), `up:${agent.id}`, true);
        up.disabled = index === 0;
        up.onclick = () => void saveLayout(moved(layout, agent.id, -1, agents));
        const down = button("claws-office__move", "arrow_down", t(host, "down", { name }), `down:${agent.id}`, true);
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
      // 見本の絵は 1 回だけ描き、アクティビティとメンバーの両方で使う
      portraits = loaded.office.portraits(96);
      activityPortraits = portraits;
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
      focusObserver.disconnect();
      photoHandles.splice(0).forEach((h) => h.dispose());
      stopAvatars();
      stopLayout();
      sessionQuery.dispose();
      unsubscribe();
      // 自動のときに回している時刻の見回り（1 分ごと）を止める
      office?.setTheme({ mode: "morning" });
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
