// 記録から作った 1 日（タイムライン）を、オフィスの状態の並びに直す（行動記録。Web 版のページと replay/ の道具で共通）。
// タイムラインは Gateway の replay.timeline（または replay/extract.mjs）が返す形:
//   { start, end, tz?: '+09:00', agents: [{ id, name, preset? }], runs: [{ agentId, kind: 'session'|'job', start, end }], unread: [{ agentId, start, end }] }

/**
 * 既定: 朝 7 時から 24 時間を 720 倍（120 秒）に縮め、人は 30 倍で走る。短い実行・未読も、机に着いて戻れるだけ（0.3 秒）は残す
 * （マスター指定 2026-12-10）。[hours] は流す長さ（時間）、[timeScale] は時計の速さ、[speed] は人の動きの速さ。
 */
export const REPLAY_DEFAULTS = Object.freeze({ hours: 24, timeScale: 720, fps: 30, speed: 30, minDesk: 0.3, minUnread: 0.3, seed: 8 });

/** 流す長さと速さ（既定に [options] を重ねる）。動画の秒数は 流す時間 ÷ 時計の速さ。 */
export function replayOptions(options = {}) {
  const o = { ...REPLAY_DEFAULTS, ...options };
  return { ...o, seconds: (o.hours * 3600) / o.timeScale };
}

/** タイムラインを、始まりから [hours] 時間だけに切る。 */
export function clipTimeline(timeline, hours) {
  const end = Math.min(timeline.end, timeline.start + hours * 3_600_000);
  const keep = (x) => x.start < end && x.end > timeline.start;
  const clip = (x) => ({ ...x, end: Math.min(x.end, end) });
  return { ...timeline, end, runs: timeline.runs.filter(keep).map(clip), unread: timeline.unread.filter(keep).map(clip) };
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
  const { seconds, minDesk, minUnread } = { ...replayOptions(), ...options };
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
