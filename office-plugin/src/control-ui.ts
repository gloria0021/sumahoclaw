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
import { play, record, startReplay, type ReplayData, type ReplayPreview, type ReplaySession } from "./replay-player.js";
import { mergeTimelines } from "./replay-tracks.js";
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
    "replay.timeline": { kind: "query" },
  },
} satisfies FeatureClientContract<typeof contract>;

type Messages = {
  label: string; members: string; close: string; character: string; saveFailed: string; shared: string;
  show: string; up: string; down: string; chooseCharacter: string; full: string;
  activity: string; start: string; progress: string; done: string; failed: string; info: string; session: string; job: string;
  openSession: string; focusAgent: string; activityEmpty: string;
  sky: string; skyAuto: string; skyMorning: string; skyNight: string; skyNote: string;
  replay: string; replayNote: string; replayDate: string; replayFrom: string; replayTo: string; replayLength: string; replayPreview: string; replayRecord: string; replayStop: string;
  replayLoading: string; replayRecording: string; replaySaved: string; replayFailed: string; replayUnsupported: string; replayInsecure: string; replayEmpty: string;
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
    replay: "行動記録",
    replayNote: "選んだ日の時間帯の動きを、記録から作り直して 720 倍（1 時間が 5 秒）に縮めます。1 日は朝 7 時から翌朝 7 時までで、終了が開始より前なら翌日の時刻です。ログには会話・ジョブの名前と開始・終了だけを出し、中身は出しません。",
    replayDate: "日付",
    replayFrom: "開始",
    replayTo: "終了",
    replayLength: "{h} 時間ぶん → 動画 {s}",
    replayPreview: "プレビュー",
    replayRecord: "動画にする",
    replayStop: "止める",
    replayLoading: "記録を読んでいます…",
    replayRecording: "動画を作っています {n}%（別のタブに移っても続きます。このページは閉じないでください）",
    replaySaved: "動画を書き出しました。",
    replayFailed: "この日は作れません。",
    replayUnsupported: "このブラウザでは動画を作れません。H.264 の書き出しに対応したブラウザ（Chrome・Edge など）で開いてください。",
    replayInsecure: "動画は https でつないだ Control UI でだけ作れます（ブラウザの決まり）。プレビューはこのままでも見られます。",
    replayEmpty: "この日は記録がありません。",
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
    replay: "Activity replay",
    replayNote: "Rebuilds the chosen hours of the day from the records at 720× (one hour becomes 5 seconds). A day runs from 7:00 to 7:00 the next morning; an end before the start means the next day. The log shows only chat and job names with start and end, never their content.",
    replayDate: "Date",
    replayFrom: "From",
    replayTo: "To",
    replayLength: "{h} h → {s} video",
    replayPreview: "Preview",
    replayRecord: "Make video",
    replayStop: "Stop",
    replayLoading: "Reading the records…",
    replayRecording: "Making the video {n}% (keeps going in another tab; do not close this page)",
    replaySaved: "The video was saved.",
    replayFailed: "This day cannot be rebuilt.",
    replayUnsupported: "This browser cannot make the video. Open the page in a browser that can encode H.264, such as Chrome or Edge.",
    replayInsecure: "Videos can only be made when the Control UI is opened over https (a browser rule). Preview still works here.",
    replayEmpty: "There are no records for this day.",
  },
};
const t = (host: ControlUiHost, key: keyof Messages, params?: Record<string, string>) =>
  translateControlUiMessage((locale) => MESSAGES[locale.split("-")[0]], host.locale, key, params);

/** office.js の口のうち、このページが使うもの。 */
type Office = {
  attach(el: HTMLElement): void;
  detach(): void;
  setAgents(agents: unknown[]): void;
  setTheme(theme: { mode?: Sky; hour?: number }): boolean;
  setInsets(insets: { top?: number }): void;
  setPaused(paused: boolean): void;
  setReducedMotion(reduced: boolean): void;
  portraits(size?: number): string[];
  focus(agentId: string): void;
};
type OfficeModule = { office: Office; preview: { defaultPreset(id: string): number } & ReplayPreview };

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
  // 行動記録（選んだ日の動きを作り直してプレビュー・動画にする）
  const replayOpen = el("button", "claws-office__open");
  replayOpen.type = "button";
  replayOpen.setAttribute("aria-haspopup", "dialog");
  replayOpen.setAttribute("aria-label", t(host, "replay"));
  replayOpen.title = t(host, "replay");
  replayOpen.append(icon("timer"));
  replayOpen.disabled = true;
  const corner = el("div", "claws-office__corner");
  corner.append(replayOpen, open);
  const people = el("ul", "claws-office__people");
  people.setAttribute("aria-label", t(host, "members"));
  root.append(activity, corner, stage, people);
  container.append(root);

  let module: OfficeModule | null = null;
  let replaying = false;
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
    // 行動記録を流しているあいだは、オフィスは記録の動きのまま（今の動きは流し込まない）
    if (!replaying) office.setAgents(officePayload(agents, tracker, now, avatars));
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

  /** 自動化の id → 登録名（Gateway の cron.list。読めなければ空で、会話の記録の名前のまま）。 */
  const automationNames = async (agentIds: string[], wanted: Set<string>): Promise<Map<string, string>> => {
    const names = new Map<string, string>();
    if (!wanted.size) return names;
    for (const agentId of agentIds) {
      try {
        for (let offset = 0, page = 0; page < 20; page++) {
          const result = await host.request<{ jobs?: { id?: unknown; name?: unknown }[]; nextOffset?: unknown; hasMore?: unknown }>(
            "cron.list", { agentId, includeDisabled: true, limit: 100, offset },
          );
          for (const job of result?.jobs ?? []) {
            if (typeof job.id === "string" && typeof job.name === "string" && job.name.trim()) names.set(job.id, job.name.trim());
          }
          if (typeof result?.nextOffset !== "number" || result.nextOffset <= offset || result.hasMore === false) break;
          offset = result.nextOffset;
        }
      } catch {
        // 読めなければ、そのエージェントは会話の記録の名前のまま
      }
    }
    return names;
  };

  // ---- 行動記録: 日付を選んでプレビュー・動画にする
  let replayPanel: { close(): void } | null = null;
  const openReplay = () => {
    if (!module || replayPanel) return;
    picker?.close();
    // 中身の高さだけの小さなパネルを右下に出す（マスター指定 2026-12-10）
    const panel = el("div", "claws-office__picker claws-office__picker--compact");
    panel.setAttribute("role", "dialog");
    panel.setAttribute("aria-label", t(host, "replay"));
    const header = el("div", "claws-office__picker-header");
    const close = el("button", "claws-office__close");
    close.append(icon("close"));
    close.type = "button";
    close.setAttribute("aria-label", t(host, "close"));
    header.append(el("h2", undefined, t(host, "replay")), close);
    const note = el("p", "claws-office__note", t(host, "replayNote"));
    const dateLabel = el("label", "claws-office__field");
    const date = el("input", "claws-office__date");
    date.type = "date";
    const ymd = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
    const today = new Date();
    date.max = ymd(today);
    date.value = ymd(new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1));
    dateLabel.append(el("span", undefined, t(host, "replayDate")), date);
    // 時間帯（720 倍で固定。1 日は朝 7 時から翌朝 7 時。終了が開始より前・同じ時刻なら翌日の時刻）
    const RANGE_KEY = "claws-office:replay-range";
    const savedRange = (() => { try { return JSON.parse(localStorage.getItem(RANGE_KEY) ?? "null"); } catch { return null; } })();
    const timeInput = (value: string) => { const input = el("input", "claws-office__date"); input.type = "time"; input.step = "60"; input.value = value; return input; };
    const fromInput = timeInput(typeof savedRange?.from === "string" ? savedRange.from : "07:00");
    const toInput = timeInput(typeof savedRange?.to === "string" ? savedRange.to : "07:00");
    const rangeRow = el("div", "claws-office__field");
    rangeRow.append(el("span", undefined, t(host, "replayFrom")), fromInput, el("span", undefined, t(host, "replayTo")), toInput);
    const lengthNote = el("p", "claws-office__note");
    const minutesOf = (value: string) => { const [h, m] = value.split(":").map(Number); return ((h * 60 + m) - 7 * 60 + 1440) % 1440; };
    /** 朝 7 時からの分（開始・終了）。終了が開始以下なら翌日まで。 */
    const range = () => {
      const from = minutesOf(fromInput.value || "07:00");
      let to = minutesOf(toInput.value || "07:00");
      if (to <= from) to += 1440;
      return { from, to: Math.min(to, from + 1440) };
    };
    const showLength = () => {
      const { from, to } = range();
      const seconds = Math.round(((to - from) * 60) / 720);
      lengthNote.textContent = t(host, "replayLength", { h: String(Math.round((to - from) / 6) / 10), s: seconds >= 60 ? `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}` : `${seconds}s` });
      try { localStorage.setItem(RANGE_KEY, JSON.stringify({ from: fromInput.value, to: toInput.value })); } catch { /* 保存できなくてもよい */ }
    };
    fromInput.oninput = toInput.oninput = showLength;
    showLength();
    const actions = el("div", "claws-office__actions");
    const previewButton = el("button", "claws-office__action", t(host, "replayPreview"));
    previewButton.type = "button";
    const recordButton = el("button", "claws-office__action is-primary", t(host, "replayRecord"));
    recordButton.type = "button";
    actions.append(previewButton, recordButton);
    const status = el("p", "claws-office__note");
    status.setAttribute("aria-live", "polite");
    panel.append(header, note, dateLabel, rangeRow, lengthNote, actions, status);
    root.append(panel);
    const busy = (on: boolean) => { previewButton.disabled = recordButton.disabled = date.disabled = fromInput.disabled = toInput.disabled = on; };

    /** 選んだ日の記録を読み、ページの見た目を集めて、裏の枠で流す準備をする。 */
    const prepare = async (): Promise<ReplaySession | null> => {
      const loaded = module!;
      const team = visibleAgents(teamAgents(host.agents.rows), layout).slice(0, 4);
      if (!team.length || !date.value) return null;
      const offset = -new Date(`${date.value}T07:00:00`).getTimezoneOffset();
      status.textContent = t(host, "replayLoading");
      const agentIds = team.map((a) => a.id);
      const first = await feature.invoke("replay.timeline", { date: date.value, agentIds, tzOffsetMinutes: offset });
      // 翌朝 7 時をまたぐ時間帯なら、次の日の分も読んでつなぐ（1 日分だけでは 7 時で切れる）
      const nextDay = (() => { const [y, m, d] = date.value.split("-").map(Number); return ymd(new Date(y, m - 1, d + 1)); })();
      const timeline = range().to > 1440
        ? mergeTimelines(first, await feature.invoke("replay.timeline", { date: nextDay, agentIds, tzOffsetMinutes: -new Date(`${nextDay}T07:00:00`).getTimezoneOffset() })) as typeof first
        : first;
      if (!timeline.runs.length) { status.textContent = t(host, "replayEmpty"); return null; }
      // ジョブの行は、自動化の登録名で出す（会話の記録に名前が残っていないジョブも「ジョブ」ではなく名前になる。マスター指定 2026-12-10）
      const jobNames = await automationNames(team.map((a) => a.id), new Set(timeline.runs.flatMap((r) => (r.jobId ? [r.jobId] : []))));
      const runs = timeline.runs.map((r) => (r.jobId && jobNames.has(r.jobId) ? { ...r, title: jobNames.get(r.jobId)! } : r));
      const descriptions = new Map(members.map((m) => [m.id, m.description]));
      const tz = `${offset < 0 ? "-" : "+"}${String(Math.floor(Math.abs(offset) / 60)).padStart(2, "0")}:${String(Math.abs(offset) % 60).padStart(2, "0")}`;
      const data: ReplayData = {
        ...timeline, runs, tz,
        agents: team.map((a) => ({ id: a.id, name: a.name?.trim() || a.id, description: descriptions.get(a.id) ?? "", preset: avatars[a.id] ?? loaded.preview.defaultPreset(a.id) })),
      };
      const css = getComputedStyle(root);
      const v = (name: string, fallback: string) => css.getPropertyValue(name).trim() || fallback;
      const photos = new Map<string, HTMLImageElement>();
      for (const a of team) {
        const img = people.querySelector<HTMLImageElement>(`[data-person-key="${CSS.escape(a.id)}"] .claws-office__person-photo img`);
        if (img) photos.set(a.id, img);
      }
      const look = {
        bg: v("--bg", getComputedStyle(document.body).backgroundColor || "#ffffff"), text: v("--text", css.color || "#1d1d22"),
        border: v("--border", "rgba(127,127,127,.35)"), accent: v("--accent", "#4c7bd9"),
        font: css.fontFamily || "system-ui, sans-serif", mono: "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
        portraits: portraits ?? loaded.office.portraits(96), photos,
        labels: { start: t(host, "start"), done: t(host, "done"), session: t(host, "session"), job: t(host, "job") },
      };
      replaying = true;
      clearTimeout(expiry);
      const frame = el("div", "claws-office__replay-frame");
      root.append(frame);
      return startReplay(data, look, loaded.office, loaded.preview, frame, () => {
        frame.remove();
        replaying = false;
        office?.attach(stage);
        applyTheme();
        push();
        // 記録の位置から今の位置へは歩かせず、その場に置き直す
        office?.setReducedMotion(true);
        applyMotion();
      }, timeline.start + range().from * 60_000, timeline.start + range().to * 60_000);
    };

    /** 流しているあいだの画面（作っている絵をそのまま出す）。止めるか終われば閉じる。 */
    const showStage = (session: ReplaySession, onStop: () => void) => {
      const overlay = el("div", "claws-office__replay");
      overlay.setAttribute("role", "dialog");
      overlay.setAttribute("aria-label", t(host, "replay"));
      const view = el("div", "claws-office__replay-view");
      view.append(session.canvas);
      const bar = el("div", "claws-office__replay-bar");
      const progress = el("progress", "claws-office__replay-progress");
      progress.max = 1;
      progress.value = 0;
      const stop = el("button", "claws-office__action", t(host, "replayStop"));
      stop.type = "button";
      stop.onclick = onStop;
      bar.append(progress, stop);
      overlay.append(view, bar);
      root.append(overlay);
      stop.focus();
      return { progress, remove: () => overlay.remove() };
    };

    let stopCurrent: (() => void) | null = null;
    previewButton.onclick = async () => {
      busy(true);
      try {
        const session = await prepare();
        if (!session) { busy(false); return; }
        status.textContent = "";
        let finish = () => {};
        const ui = showStage(session, () => finish());
        const cancel = play(session, (p) => { ui.progress.value = p; }, () => finish());
        finish = () => { cancel(); ui.remove(); session.end(); stopCurrent = null; busy(false); };
        stopCurrent = finish;
      } catch {
        status.textContent = t(host, "replayFailed");
        busy(false);
      }
    };
    recordButton.onclick = async () => {
      busy(true);
      const controller = new AbortController();
      let session: ReplaySession | null = null;
      let ui: { progress: HTMLProgressElement; remove(): void } | null = null;
      try {
        session = await prepare();
        if (!session) { busy(false); return; }
        ui = showStage(session, () => controller.abort());
        stopCurrent = () => controller.abort();
        const bar = ui.progress;
        const blob = await record(session, (p) => {
          bar.value = p;
          status.textContent = t(host, "replayRecording", { n: String(Math.round(p * 100)) });
        }, controller.signal);
        const url = URL.createObjectURL(blob);
        const a = el("a");
        a.href = url;
        const hhmm = (v: string) => (v || "07:00").replace(":", "");
        a.download = `claws-office-${date.value}-${hhmm(fromInput.value)}-${hhmm(toInput.value)}.mp4`;
        a.click();
        setTimeout(() => URL.revokeObjectURL(url), 60_000);
        status.textContent = t(host, "replaySaved");
      } catch (error) {
        if (!controller.signal.aborted) status.textContent = t(host, error instanceof Error && error.message === "insecure" ? "replayInsecure" : error instanceof Error && error.message === "unsupported" ? "replayUnsupported" : "replayFailed");
        else status.textContent = "";
      } finally {
        ui?.remove();
        session?.end();
        stopCurrent = null;
        busy(false);
      }
    };

    const onKey = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      event.stopPropagation();
      if (stopCurrent) stopCurrent();
      else closeReplay();
    };
    const closeReplay = () => {
      stopCurrent?.();
      window.removeEventListener("keydown", onKey, true);
      panel.remove();
      replayPanel = null;
      replayOpen.focus();
    };
    close.onclick = closeReplay;
    window.addEventListener("keydown", onKey, true);
    replayPanel = { close: closeReplay };
    date.focus();
  };
  replayOpen.onclick = openReplay;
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
      replayOpen.disabled = false;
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
      replayPanel?.close();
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
