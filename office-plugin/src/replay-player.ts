// 行動記録の再生と動画の書き出し（Web 版のページ）。記録から作った 1 日（朝 7 時から 24 時間）をコマ送りで流し、
// ページと同じ並び（上の帯にログ・左下にオフィス・右の列にエージェントの紹介・右上の角に時計）を 1920×1080 の絵に描いて組み立てる。
// 画面を撮るのではなく、裏の枠でオフィスを描き、ほかは 2D で描く（マスター指定 2026-12-10）。プレビューは同じ絵を 2 分で流し、
// 動画は 1 コマずつ描いて MP4 にする（WebCodecs ＋ mp4-muxer。案 B）。1 コマずつ進めるので、別のタブへ移っても抜けや止まりは出ない。
import { clipTimeline, createReplay, replayOptions, seededRandom, tzMinutes } from "./replay-tracks.js";
import { ArrayBufferTarget, Muxer } from "mp4-muxer";

export type ReplayAgent = { id: string; name: string; description: string; preset: number };
export type ReplayData = {
  start: number; end: number; tz: string;
  agents: ReplayAgent[];
  runs: { agentId: string; kind: "session" | "job"; title: string; start: number; end: number }[];
  unread: { agentId: string; start: number; end: number }[];
};
/** office.js のうち、再生で使う口。 */
export type ReplayOffice = {
  attach(el: HTMLElement): void;
  setAgents(agents: unknown[]): void;
  setTheme(theme: { hour?: number; mode?: string }): boolean;
  setInsets(insets: { top?: number }): void;
};
export type ReplayPreview = {
  setManual(v: boolean): void;
  step(dt: number, speed?: number): void;
  setPixelRatio(v: number | null): void;
  readonly canvas: HTMLCanvasElement;
};
/** 絵に描くための、ページの見た目と素材。 */
export type ReplayLook = {
  /** ページの色（CSS の変数から読んだもの）と文字。 */
  bg: string; text: string; border: string; accent: string; font: string; mono: string;
  /** キャラクターの見本の絵（preset の番号順）。 */
  portraits: readonly string[];
  /** エージェントの 2D のアバター（ページの右の列に出ている画像。読めなければ無し）。 */
  photos: ReadonlyMap<string, HTMLImageElement>;
  /** ログの文言。 */
  labels: { start: string; done: string; session: string; job: string };
};

export const VIDEO_WIDTH = 1920, VIDEO_HEIGHT = 1080;
/** ページの並びを 1280×720 で決め、1.5 倍で描く（ページの CSS と同じ寸法: 余白 8・帯 3 行・右の列 176）。 */
const S = VIDEO_WIDTH / 1280;
const PAD = 8, GAP = 8, LOG_LINE = 26, BAND = 3 * LOG_LINE + 10, SIDE = 176;
const R = {
  band: { x: PAD, y: PAD, w: 1280 - 2 * PAD - GAP - SIDE, h: BAND },
  corner: { x: 1280 - PAD - SIDE, y: PAD, w: SIDE, h: BAND },
  office: { x: PAD, y: PAD + BAND + GAP, w: 1280 - 2 * PAD - GAP - SIDE, h: 720 - 2 * PAD - BAND - GAP },
  people: { x: 1280 - PAD - SIDE, y: PAD + BAND + GAP, w: SIDE, h: 720 - 2 * PAD - BAND - GAP },
};

type LogEvent = { at: number; agentId: string; title: string; level: "start" | "done" };
export type ReplaySession = {
  frames: number; fps: number;
  /** i 番目のコマへ進めて、1920×1080 の絵を描く（前に進めるだけ）。 */
  frame(i: number): void;
  readonly canvas: HTMLCanvasElement;
  end(): void;
};

const loadImage = (src: string) => new Promise<HTMLImageElement | null>((resolve) => {
  if (!src) { resolve(null); return; }
  const img = new Image();
  img.onload = () => resolve(img);
  img.onerror = () => resolve(null);
  img.src = src;
});
/** 絵を読めるか（別の場所の画像だと、動画にできなくなる）。読めなければ使わない。 */
function readable(img: HTMLImageElement): boolean {
  try {
    const c = document.createElement("canvas");
    c.width = c.height = 4;
    const g = c.getContext("2d")!;
    g.drawImage(img, 0, 0, 4, 4);
    g.getImageData(0, 0, 1, 1);
    return true;
  } catch {
    return false;
  }
}

/**
 * 裏の枠 [frame] にオフィスを付け替え、コマ送りで流す準備をする。終わったら end() で元に戻す（[restore] でページの枠へ付け直す）。
 * 乱数は終わるまで固定の種に置き換える（何度作っても同じ動き）。
 */
export type ReplayOptions = { hours?: number; timeScale?: number; speed?: number };
/** 速さを試すための上書き（このブラウザの localStorage の claws-office:replay-options。例 {"hours":3,"timeScale":15,"speed":15}）。 */
export function storedReplayOptions(): ReplayOptions {
  try {
    const value = JSON.parse(localStorage.getItem("claws-office:replay-options") ?? "{}");
    const pick = (k: string, min: number, max: number) => (typeof value?.[k] === "number" && value[k] >= min && value[k] <= max ? { [k]: value[k] } : {});
    return { ...pick("hours", 0.25, 24), ...pick("timeScale", 1, 3600), ...pick("speed", 1, 3600) };
  } catch {
    return {};
  }
}

export async function startReplay(full: ReplayData, look: ReplayLook, office: ReplayOffice, preview: ReplayPreview, frame: HTMLElement, restore: () => void, options: ReplayOptions = {}): Promise<ReplaySession> {
  const { fps, speed, seed, seconds, hours } = replayOptions(options);
  const data: ReplayData = clipTimeline(full, hours);
  const replay = createReplay(data, { seconds });
  const frames = Math.ceil(replay.seconds * fps);
  const faces = await Promise.all(look.portraits.map(loadImage));
  const photos = new Map([...look.photos].filter(([, img]) => img.complete && img.naturalWidth > 0 && readable(img)));
  // 人ごとの紹介の絵（アバター・キャラクター・名前）は変わらないので、先に 1 回だけ描いておく
  const cardH = (R.people.h - 3 * GAP) / 4;
  const visualH = cardH - 38;
  const cards = new Map(data.agents.map((a) => [a.id, personVisual(a, photos.get(a.id) ?? null, faces[a.preset] ?? null, R.people.w * S, visualH * S, look)]));

  const random = Math.random;
  Math.random = seededRandom(seed);
  // オフィスは帯と列を除いた枠の大きさで描く（CSS の大きさ × 描く細かさ = 動画の画素）
  frame.style.width = `${R.office.w}px`;
  frame.style.height = `${R.office.h}px`;
  office.attach(frame);
  preview.setPixelRatio(S);
  office.setInsets({});
  preview.setManual(true);

  const canvas = document.createElement("canvas");
  canvas.width = VIDEO_WIDTH;
  canvas.height = VIDEO_HEIGHT;
  const g = canvas.getContext("2d")!;
  // ログ: 実行の始まりと終わり（中身は出さない。名前と「開始」「終了」だけ）
  const events: LogEvent[] = data.runs.flatMap((r) => [
    { at: r.start, agentId: r.agentId, title: r.title || (r.kind === "job" ? look.labels.job : look.labels.session), level: "start" as const },
    { at: r.end, agentId: r.agentId, title: r.title || (r.kind === "job" ? look.labels.job : look.labels.session), level: "done" as const },
  ]).filter((e) => e.at >= data.start && e.at < data.end).sort((a, b) => a.at - b.at);
  const offset = tzMinutes(data.tz) * 60_000;
  const timeOf = (ms: number) => { const d = new Date(ms + offset); return `${String(d.getUTCHours()).padStart(2, "0")}:${String(d.getUTCMinutes()).padStart(2, "0")}`; };

  let lastKey = "", index = -1;
  const show = (v: number) => {
    const night = office.setTheme({ hour: replay.hourAt(v) });
    const payload = replay.payloadAt(v) as { id: string; busy: boolean }[];
    const key = JSON.stringify(payload);
    if (key !== lastKey) { lastKey = key; office.setAgents(payload); }
    return { night, busy: new Set(payload.filter((p) => p.busy).map((p) => p.id)), now: data.start + (v / replay.seconds) * (data.end - data.start) };
  };
  const draw = (state: { busy: Set<string>; now: number }, v: number) => {
    g.save();
    g.fillStyle = look.bg;
    g.fillRect(0, 0, VIDEO_WIDTH, VIDEO_HEIGHT);
    g.scale(S, S);
    drawLog(g, events, state.now, look, faces, data.agents, timeOf);
    drawClock(g, replay.localAt(v), look);
    drawPeople(g, data.agents, cards, state.busy, look, cardH, visualH);
    g.restore();
    // オフィス（角を丸める）
    const o = { x: R.office.x * S, y: R.office.y * S, w: R.office.w * S, h: R.office.h * S };
    g.save();
    roundRect(g, o.x, o.y, o.w, o.h, 16 * S);
    g.clip();
    g.drawImage(preview.canvas, o.x, o.y, o.w, o.h);
    g.restore();
  };
  let state = show(0);
  for (let i = 0; i < 3; i++) preview.step(1 / fps);
  return {
    frames, fps, canvas,
    frame(i) {
      for (index++; index <= i; index++) { state = show(index / fps); preview.step(1 / fps, speed); }
      index = i;
      draw(state, i / fps);
    },
    end() {
      Math.random = random;
      preview.setManual(false);
      preview.setPixelRatio(null);
      restore();
    },
  };
}

function roundRect(g: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  g.beginPath();
  g.roundRect(x, y, w, h, r);
}
const mix = (color: string, alpha: number) => `color-mix(in srgb, ${color} ${Math.round(alpha * 100)}%, transparent)`;
/** 1 行に収まるよう、末尾を省略記号で切る。 */
function fit(g: CanvasRenderingContext2D, text: string, width: number): string {
  if (g.measureText(text).width <= width) return text;
  const chars = Array.from(text);
  let lo = 0, hi = chars.length;
  while (lo < hi) { const mid = Math.ceil((lo + hi) / 2); if (g.measureText(chars.slice(0, mid).join("") + "…").width <= width) lo = mid; else hi = mid - 1; }
  return chars.slice(0, lo).join("") + "…";
}
/** 文字ごとに折り返し、[lines] 行に収める（日本語は単語の区切りが無いので文字で折る）。 */
function wrap(g: CanvasRenderingContext2D, text: string, width: number, lines: number): string[] {
  const out: string[] = [];
  let line = "";
  for (const ch of Array.from(text.replace(/\s+/g, " "))) {
    if (g.measureText(line + ch).width > width && line) {
      out.push(line);
      line = ch.trimStart();
      if (out.length === lines) break;
    } else line += ch;
  }
  if (out.length < lines && line) out.push(line);
  if (out.length === lines && Array.from(out.join("")).length < Array.from(text.replace(/\s+/g, " ")).length) out[lines - 1] = fit(g, out[lines - 1] + "…", width);
  return out;
}

/** 上の帯: コンソールのログ（ページと同じ。下が新しい 3 行）。 */
function drawLog(g: CanvasRenderingContext2D, events: LogEvent[], now: number, look: ReplayLook, faces: (HTMLImageElement | null)[], agents: ReplayAgent[], timeOf: (ms: number) => string) {
  const { x, y, w, h } = R.band;
  roundRect(g, x, y, w, h, 12);
  g.fillStyle = mix(look.text, 0.03);
  g.fill();
  g.strokeStyle = look.border;
  g.lineWidth = 1;
  g.stroke();
  // 二分探索で、今までに起きた最後の 3 件
  let lo = 0, hi = events.length;
  while (lo < hi) { const mid = (lo + hi) >> 1; if (events[mid].at <= now) lo = mid + 1; else hi = mid; }
  const shown = events.slice(Math.max(0, lo - 3), lo);
  const presets = new Map(agents.map((a) => [a.id, a.preset]));
  g.textBaseline = "middle";
  shown.forEach((e, k) => {
    const cy = y + 4 + LOG_LINE * k + LOG_LINE / 2;
    let cx = x + 10;
    g.font = `14px ${look.mono}`;
    g.globalAlpha = 0.6;
    g.fillStyle = look.text;
    const time = timeOf(e.at);
    g.fillText(time, cx, cy);
    cx += g.measureText(time).width + 6;
    g.globalAlpha = 1;
    const face = faces[presets.get(e.agentId) ?? 0];
    if (face) g.drawImage(face, cx, cy - 11, 22, 22);
    cx += 22 + 6;
    g.font = `14px ${look.font}`;
    g.fillStyle = look.accent;
    g.textAlign = "center";
    g.fillText(e.level === "start" ? "▶" : "✓", cx + 7, cy);
    g.textAlign = "left";
    cx += 14 + 6;
    g.font = `600 14px ${look.font}`;
    g.fillStyle = look.text;
    const title = fit(g, e.title, w * 0.28);
    g.fillText(title, cx, cy);
    cx += g.measureText(title).width + 6;
    g.font = `14px ${look.font}`;
    g.globalAlpha = 0.85;
    g.fillText(e.level === "start" ? look.labels.start : look.labels.done, cx, cy);
    g.globalAlpha = 1;
  });
}

const WEEK = ["SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"];
/** 右上の角: 日付と時計（現地の時刻を UTC の欄に入れた Date）。 */
function drawClock(g: CanvasRenderingContext2D, local: Date, look: ReplayLook) {
  const { x, y, w, h } = R.corner;
  g.fillStyle = look.text;
  g.textAlign = "right";
  g.textBaseline = "alphabetic";
  g.font = `500 13px ${look.font}`;
  g.globalAlpha = 0.7;
  g.fillText(`${local.getUTCFullYear()}.${local.getUTCMonth() + 1}.${local.getUTCDate()} ${WEEK[local.getUTCDay()]}`, x + w - 4, y + 22);
  g.globalAlpha = 1;
  g.font = `700 46px ${look.font}`;
  g.fillText(`${String(local.getUTCHours()).padStart(2, "0")}:${String(local.getUTCMinutes()).padStart(2, "0")}`, x + w - 2, y + h - 12);
  g.textAlign = "left";
}

/** 紹介の絵（ページの右の列と同じ: 2D のアバターを左上に敷いて右と下へ黒に溶かし、右下にキャラクター、上に名前）。 */
function personVisual(agent: ReplayAgent, photo: HTMLImageElement | null, face: HTMLImageElement | null, width: number, height: number, look: ReplayLook): HTMLCanvasElement {
  const c = document.createElement("canvas");
  c.width = Math.round(width);
  c.height = Math.round(height);
  const g = c.getContext("2d")!;
  g.fillStyle = "#000";
  g.fillRect(0, 0, c.width, c.height);
  if (photo) {
    // 顔全体が入る正方形を、枠の高さの 0.9 倍で左上に置き、右と下へ黒に溶かす
    const side = Math.min(c.width, c.height / 0.9) * 0.9;
    const layer = document.createElement("canvas");
    layer.width = layer.height = Math.round(side);
    const l = layer.getContext("2d")!;
    const s = Math.min(photo.naturalWidth, photo.naturalHeight);
    l.drawImage(photo, (photo.naturalWidth - s) / 2, (photo.naturalHeight - s) / 2, s, s, 0, 0, side, side);
    l.globalCompositeOperation = "destination-in";
    const right = l.createLinearGradient(0, 0, side, 0);
    right.addColorStop(0.4, "#000"); right.addColorStop(1, "transparent");
    l.fillStyle = right; l.fillRect(0, 0, side, side);
    const down = l.createLinearGradient(0, 0, 0, side);
    down.addColorStop(0.55, "#000"); down.addColorStop(1, "transparent");
    l.fillStyle = down; l.fillRect(0, 0, side, side);
    g.drawImage(layer, 0, 0);
  }
  // 名前を読みやすくするため、上の端だけ少し暗くする
  const top = g.createLinearGradient(0, 0, 0, c.height * 0.38);
  top.addColorStop(0, "rgba(0,0,0,.55)"); top.addColorStop(1, "transparent");
  g.fillStyle = top; g.fillRect(0, 0, c.width, c.height);
  if (face) {
    const size = Math.min(c.width * 0.5, c.height * 0.85);
    const fx = c.width - size, fy = c.height - size;
    const glow = g.createRadialGradient(fx + size / 2, fy + size / 2, 0, fx + size / 2, fy + size / 2, size * 0.62);
    glow.addColorStop(0.25, "rgba(255,255,255,.55)"); glow.addColorStop(0.55, "rgba(255,255,255,.25)"); glow.addColorStop(1, "transparent");
    g.fillStyle = glow; g.fillRect(fx - size * 0.12, fy - size * 0.12, size * 1.24, size * 1.24);
    g.shadowColor = "rgba(0,0,0,.35)"; g.shadowBlur = 3 * S; g.shadowOffsetY = 2 * S;
    g.drawImage(face, fx, fy, size, size);
    g.shadowColor = "transparent";
  }
  g.fillStyle = "#fff";
  g.font = `800 ${Math.round(21.6 * S)}px ${look.font}`;
  g.textBaseline = "top";
  g.shadowColor = "rgba(0,0,0,.8)"; g.shadowBlur = 3 * S; g.shadowOffsetY = 1 * S;
  g.fillText(fit(g, agent.name, c.width - 18 * S), 10 * S, 6 * S);
  return c;
}

/** 右の列: 4 人の紹介（絵と説明）。動いている人はキャラクターの右上に印。 */
function drawPeople(g: CanvasRenderingContext2D, agents: ReplayAgent[], cards: Map<string, HTMLCanvasElement>, busy: Set<string>, look: ReplayLook, cardH: number, visualH: number) {
  const { x, w } = R.people;
  agents.slice(0, 4).forEach((a, k) => {
    const y = R.people.y + k * (cardH + GAP);
    g.save();
    roundRect(g, x, y, w, cardH, 12);
    g.clip();
    const card = cards.get(a.id);
    if (card) g.drawImage(card, x, y, w, visualH);
    g.restore();
    roundRect(g, x + 0.5, y + 0.5, w - 1, cardH - 1, 12);
    g.strokeStyle = busy.has(a.id) ? look.accent : look.border;
    g.lineWidth = 1;
    g.stroke();
    if (busy.has(a.id)) {
      const size = Math.min(w * 0.5, visualH * 0.85);
      g.beginPath();
      g.arc(x + w - 9, y + visualH - size + 9, 5, 0, Math.PI * 2);
      g.fillStyle = look.accent; g.fill();
      g.strokeStyle = look.bg; g.lineWidth = 2; g.stroke();
    }
    g.fillStyle = look.text;
    g.font = `11.5px ${look.font}`;
    g.textBaseline = "top";
    g.globalAlpha = 0.8;
    wrap(g, a.description, w - 16, 2).forEach((line, n) => g.fillText(line, x + 8, y + visualH + 5 + n * 15));
    g.globalAlpha = 1;
  });
}

/** プレビュー: 実際の時間で流す（2 分）。[onTick] に進み（0〜1）を渡す。止めるときは戻り値を呼ぶ。 */
export function play(session: ReplaySession, onTick: (progress: number) => void, onDone: () => void): () => void {
  const t0 = performance.now();
  let raf = 0;
  const tick = () => {
    const i = Math.min(session.frames - 1, Math.floor(((performance.now() - t0) / 1000) * session.fps));
    session.frame(i);
    onTick((i + 1) / session.frames);
    if (i >= session.frames - 1) { onDone(); return; }
    raf = requestAnimationFrame(tick);
  };
  raf = requestAnimationFrame(tick);
  return () => cancelAnimationFrame(raf);
}

/** 動画に使える H.264 の設定（上から順に試す。1080p は level 4.0 で足りる）。 */
const CODECS = ["avc1.640028", "avc1.4d0028", "avc1.42e028"];
/** 2 分までは 10 Mbps。長い動画はブラウザの中に持てる大きさに収めるため 5 Mbps（12 分で約 450MB）。 */
const bitrateFor = (seconds: number) => (seconds > 300 ? 5_000_000 : 10_000_000);
/** 裏のタブでも遅らされない「ひと息」（setTimeout は裏で 1 秒に 1 回まで絞られる）。 */
const breathe = () => new Promise<void>((resolve) => { const c = new MessageChannel(); c.port1.onmessage = () => resolve(); c.port2.postMessage(null); });

/** 動画にする: 1 コマずつ描いて MP4 に組み立てる。[signal] で中止できる。H.264 を作れないブラウザでは Error("unsupported")。 */
export async function record(session: ReplaySession, onProgress: (progress: number) => void, signal: AbortSignal): Promise<Blob> {
  const fps = session.fps;
  const BITRATE = bitrateFor(session.frames / fps);
  // WebCodecs は安全な接続（https・localhost）でしか使えない
  if (!window.isSecureContext) throw new Error("insecure");
  if (typeof VideoEncoder === "undefined") throw new Error("unsupported");
  let codec: string | null = null;
  for (const c of CODECS) {
    const support = await VideoEncoder.isConfigSupported({ codec: c, width: VIDEO_WIDTH, height: VIDEO_HEIGHT, bitrate: BITRATE, framerate: fps });
    if (support.supported) { codec = c; break; }
  }
  if (!codec) throw new Error("unsupported");
  const muxer = new Muxer({ target: new ArrayBufferTarget(), video: { codec: "avc", width: VIDEO_WIDTH, height: VIDEO_HEIGHT, frameRate: fps }, fastStart: "in-memory" });
  let failure: unknown = null;
  const encoder = new VideoEncoder({ output: (chunk, meta) => muxer.addVideoChunk(chunk, meta), error: (e) => { failure = e; } });
  encoder.configure({ codec, width: VIDEO_WIDTH, height: VIDEO_HEIGHT, bitrate: BITRATE, framerate: fps, avc: { format: "avc" } });
  const micros = 1_000_000 / fps;
  try {
    for (let i = 0; i < session.frames; i++) {
      if (signal.aborted) throw new DOMException("aborted", "AbortError");
      if (failure) throw failure;
      session.frame(i);
      const frame = new VideoFrame(session.canvas, { timestamp: Math.round(i * micros), duration: Math.round(micros) });
      encoder.encode(frame, { keyFrame: i % (fps * 2) === 0 });
      frame.close();
      // 詰まったら、エンコーダーが追いつくまで待つ。画面が止まらないよう、毎コマひと息つく
      while (encoder.encodeQueueSize > 4) await new Promise<void>((resolve) => encoder.addEventListener("dequeue", () => resolve(), { once: true }));
      await breathe();
      if (i % fps === 0) onProgress(i / session.frames);
    }
    await encoder.flush();
    if (failure) throw failure;
    muxer.finalize();
    onProgress(1);
    return new Blob([muxer.target.buffer], { type: "video/mp4" });
  } finally {
    if (encoder.state !== "closed") encoder.close();
  }
}
