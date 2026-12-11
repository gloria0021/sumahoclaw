// 記録から作った 1 日（タイムライン）を、オフィスの状態の並びに直す（行動記録。Web 版のページと replay/ の道具で共通）。
// タイムラインは Gateway の replay.timeline（または replay/extract.mjs）が返す形:
//   { start, end, tz?: '+09:00', agents: [{ id, name, preset? }], runs: [{ agentId, kind: 'session'|'job', start, end }], unread: [{ agentId, start, end }] }

/**
 * 時計は 720 倍で固定（24 時間が 2 分。動画の 1 秒が 12 分）、人は 30 倍で走る。短い実行・未読も、机に着いて戻れるだけ（0.3 秒）は残す
 * （マスター指定 2026-12-10）。動画の長さは、選んだ時間帯 ÷ 720。
 */
export const REPLAY_DEFAULTS = Object.freeze({ timeScale: 720, fps: 30, speed: 30, minDesk: 0.3, minUnread: 0.3, seed: 8 });

/** 動画の秒数（[from]〜[to] のミリ秒を 720 倍に縮めた長さ）。 */
export const replaySeconds = (from, to) => (to - from) / 1000 / REPLAY_DEFAULTS.timeScale;

/** タイムラインを [from]〜[to]（ミリ秒）の時間帯に切る。またぐ実行・未読は端で切る。 */
export function clipTimeline(timeline, from, to) {
  const start = Math.max(timeline.start, from), end = Math.min(timeline.end, to);
  const keep = (x) => x.start < end && x.end > start;
  const clip = (x) => ({ ...x, start: Math.max(x.start, start), end: Math.min(x.end, end) });
  return { ...timeline, start, end, runs: timeline.runs.filter(keep).map(clip), unread: timeline.unread.filter(keep).map(clip) };
}

/**
 * 続いた 2 日分のタイムライン（朝 7 時から 24 時間ずつ）を 1 本にする。翌朝 7 時をまたぐ時間帯を選んだときに使う
 * （1 日分だけでは 7 時で切れていた。コードレビュー 2026-12-11）。両方に入った実行・未読（またいだもの）は 1 つにする。
 */
export function mergeTimelines(first, second) {
  const once = (items) => {
    const seen = new Set();
    return items.filter((x) => {
      const key = `${x.agentId}|${x.kind ?? ''}|${x.start}`;
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    });
  };
  return {
    ...first,
    start: Math.min(first.start, second.start),
    end: Math.max(first.end, second.end),
    runs: once([...first.runs, ...second.runs]).sort((a, b) => a.start - b.start),
    unread: once([...first.unread, ...second.unread]).sort((a, b) => a.start - b.start),
  };
}

/** 同じ種から同じ並びを出す乱数（mulberry32）。動画を何度作っても同じ動きにする。 */
export function seededRandom(seed) {
  let s = seed | 0;
  return () => {
    s = (s + 0x6d2b79f5) | 0;
    let t = Math.imul(s ^ (s >>> 15), 1 | s);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** '+09:00' → 分。 */
export function tzMinutes(tz) {
  const m = /([+-])(\d\d):?(\d\d)/.exec(tz ?? '');
  return m ? (m[1] === '-' ? -1 : 1) * (Number(m[2]) * 60 + Number(m[3])) : -new Date().getTimezoneOffset();
}

/**
 * タイムラインから、動画の v 秒の状態を引けるようにする。
 * @returns {{ seconds: number, payloadAt(v: number): object[], localAt(v: number): Date, hourAt(v: number): number }}
 *   localAt は現地の時刻を UTC の欄に入れた Date（getUTC* で読む）。
 */
export function createReplay(timeline, options = {}) {
  const { minDesk, minUnread } = REPLAY_DEFAULTS;
  const seconds = options.seconds ?? replaySeconds(timeline.start, timeline.end);
  const day = timeline.end - timeline.start;
  const toVideo = (ms) => ((ms - timeline.start) / day) * seconds;
  /** 区間を動画の秒にし、最短の長さを守って、重なり・接したものをまとめる。 */
  const spans = (list, min) => {
    const out = [];
    const sorted = list.map((r) => ({ kind: r.kind, s: Math.max(0, toVideo(r.start)), e: Math.min(seconds, toVideo(r.end)) })).sort((a, b) => a.s - b.s);
    for (const x of sorted) {
      const e = Math.max(x.e, x.s + min), last = out[out.length - 1];
      if (last && x.s <= last.e) { last.e = Math.max(last.e, e); last.session ||= x.kind === 'session'; last.job ||= x.kind === 'job'; }
      else out.push({ s: x.s, e, session: x.kind === 'session', job: x.kind === 'job' });
    }
    return out;
  };
  const tracks = new Map(timeline.agents.map((a) => [a.id, {
    desk: spans(timeline.runs.filter((r) => r.agentId === a.id), minDesk),
    unread: spans(timeline.unread.filter((u) => u.agentId === a.id), minUnread),
  }]));
  const at = (list, v) => list.find((x) => x.s <= v && v < x.e);
  const offset = tzMinutes(timeline.tz) * 60_000;
  const localAt = (v) => new Date(timeline.start + (v / seconds) * day + offset);
  return {
    seconds,
    payloadAt(v) {
      return timeline.agents.map((a) => {
        const t = tracks.get(a.id), desk = at(t.desk, v);
        return {
          id: a.id, name: a.name, ...(Number.isInteger(a.preset) ? { preset: a.preset } : {}),
          working: !!desk, busy: !!desk, session: !!desk?.session, job: !!desk && !desk.session && desk.job,
          roam: !desk && !!at(t.unread, v),
        };
      });
    },
    localAt,
    hourAt(v) { const d = localAt(v); return d.getUTCHours() + d.getUTCMinutes() / 60; },
  };
}

const WEEK = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];
const two = (n) => String(n).padStart(2, '0');
/** 日付と時計を上に描く（[local] は localAt の Date）。夜は白、昼は濃い文字。 */
export function drawClock(ctx, width, height, local, night) {
  ctx.save();
  ctx.textAlign = 'center';
  ctx.textBaseline = 'alphabetic';
  const ink = night ? '#ffffff' : '#2b2b2b';
  ctx.shadowColor = night ? 'rgba(0,0,0,.35)' : 'rgba(255,255,255,.5)';
  ctx.shadowBlur = height * 0.006;
  ctx.fillStyle = ink;
  const font = (size, weight) => `${weight} ${Math.round(size)}px Inter, Roboto, "Noto Sans", system-ui, sans-serif`;
  const x = width / 2;
  const spaced = (text, size, weight, y, spacing, alpha) => {
    ctx.font = font(size, weight);
    ctx.globalAlpha = alpha;
    if ('letterSpacing' in ctx) { ctx.letterSpacing = `${Math.round(size * spacing)}px`; ctx.fillText(text, x + (size * spacing) / 2, y); ctx.letterSpacing = '0px'; }
    else ctx.fillText(text, x, y);
  };
  spaced(`${local.getUTCFullYear()}.${local.getUTCMonth() + 1}.${local.getUTCDate()} ${WEEK[local.getUTCDay()]}`, height * 0.024, 400, height * 0.085, 0.3, 0.85);
  spaced(`${two(local.getUTCHours())}:${two(local.getUTCMinutes())}`, height * 0.09, 700, height * 0.17, 0.04, 1);
  spaced('CLAWS OFFICE', height * 0.02, 400, height * 0.205, 0.4, 0.7);
  ctx.restore();
}
