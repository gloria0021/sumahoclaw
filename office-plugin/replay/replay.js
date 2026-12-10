// 記録から作った 1 日（extract.mjs のタイムライン）を、オフィスで早送りで再生する。録画（record.mjs）は replay.frame(i) で 1 コマずつ進める。
// ブラウザで開けば、そのまま早送りで流れる（?timeline=… と ?seconds=… で指定）。
const params = new URLSearchParams(location.search);

// 乱数を固定する（毎回同じ映像にする）。office.js を読み込む前に置き換える
let seed = Number(params.get('seed') ?? 8);
Math.random = () => { seed |= 0; seed = (seed + 0x6d2b79f5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };

const { office, preview } = await import(params.get('office') ?? '../../app/src/main/assets/office/office.js');

const FPS = Number(params.get('fps') ?? 30);
/** 動画の長さ（秒）。1 日をこの長さに縮める。 */
const SECONDS = Number(params.get('seconds') ?? 120);
/** 短い実行も見えるよう、机にいる時間を動画の上でこれより短くしない（秒）。 */
const MIN_DESK = Number(params.get('minDesk') ?? 0.3);
/** 未読で起きている時間の最短（秒）。 */
const MIN_UNREAD = Number(params.get('minUnread') ?? 0.3);
/** キャラクターの動きの速さ（倍）。状態は 1 日を [SECONDS] 秒に縮めた速さで変わり、人はこの速さで走り回る。 */
const SPEED = Number(params.get('speed') ?? 30);

const timeline = await (await fetch(params.get('timeline') ?? './timeline.json')).json();
const DAY = timeline.end - timeline.start;
const toVideo = (ms) => ((ms - timeline.start) / DAY) * SECONDS;

/** 区間を動画の秒にし、最短の長さを守って、重なり・接したものをまとめる。 */
function spans(list, min) {
  const out = [];
  for (const x of list.map((r) => ({ ...r, s: Math.max(0, toVideo(r.start)), e: Math.min(SECONDS, toVideo(r.end)) })).sort((a, b) => a.s - b.s)) {
    const e = Math.max(x.e, x.s + min), last = out.at(-1);
    if (last && x.s <= last.e) { last.e = Math.max(last.e, e); last.session ||= x.kind === 'session'; last.job ||= x.kind === 'job'; }
    else out.push({ s: x.s, e, session: x.kind === 'session', job: x.kind === 'job' });
  }
  return out;
}
const tracks = Object.fromEntries(timeline.agents.map((a) => [a.id, {
  desk: spans(timeline.runs.filter((r) => r.agentId === a.id), MIN_DESK),
  unread: spans(timeline.unread.filter((u) => u.agentId === a.id), MIN_UNREAD),
}]));
const at = (list, v) => list.find((x) => x.s <= v && v < x.e);

function payload(v) {
  return timeline.agents.map((a) => {
    const desk = at(tracks[a.id].desk, v);
    return {
      id: a.id, name: a.name, ...(Number.isInteger(a.preset) ? { preset: a.preset } : {}),
      working: !!desk, busy: !!desk, session: !!desk?.session, job: !!desk && !desk.session && desk.job,
      roam: !desk && !!at(tracks[a.id].unread, v),
    };
  });
}

const stage = document.getElementById('stage');
const clock = document.getElementById('clock');
const two = (n) => String(n).padStart(2, '0');
const offsetMs = (() => { const m = /([+-])(\d\d):(\d\d)/.exec(timeline.tz ?? '+09:00'); return m ? (m[1] === '-' ? -1 : 1) * (Number(m[2]) * 60 + Number(m[3])) * 60_000 : 0; })();
const local = (ms) => new Date(ms + offsetMs);   // getUTC* で現地の時刻を読む
const WEEK = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];
let night = null, lastKey = '';
const BODY_CLASS = (dark) => { if (dark !== night) { night = dark; document.body.classList.toggle('light', !dark); } };

function show(v) {
  const real = local(timeline.start + (v / SECONDS) * DAY);
  const hour = real.getUTCHours();
  clock.querySelector('.date').textContent = `${real.getUTCFullYear()}.${real.getUTCMonth() + 1}.${real.getUTCDate()} ${WEEK[real.getUTCDay()]}`;
  clock.querySelector('.time').textContent = `${two(hour)}:${two(real.getUTCMinutes())}`;
  // 光は記録の時刻のまま（朝・昼・夕方・夜と移り変わる）
  BODY_CLASS(office.setTheme({ hour: hour + real.getUTCMinutes() / 60 }));
  const p = payload(v), key = JSON.stringify(p);
  if (key !== lastKey) { lastKey = key; office.setAgents(p); }
}

office.attach(stage);
// 部屋は時計の下に収める
office.setInsets({ top: Math.round(innerHeight * 0.2) });
preview.setManual(true);
show(0);
// 最初の置き場所へ置き終えるまで、少しだけ進めておく
for (let i = 0; i < 3; i++) preview.step(1 / FPS);

let frameIndex = 0;
window.replay = {
  frames: Math.ceil(SECONDS * FPS), fps: FPS,
  /** 次のコマへ（i は 0 から）。録画用。 */
  frame(i) {
    for (; frameIndex <= i; frameIndex++) { show(frameIndex / FPS); preview.step(1 / FPS, SPEED); }
    return true;
  },
};
// ブラウザで開いたとき（録画でないとき）は、そのまま流す
if (!params.has('record')) {
  const t0 = performance.now();
  const tick = () => { const i = Math.floor(((performance.now() - t0) / 1000) * FPS); if (i < window.replay.frames) { window.replay.frame(i); requestAnimationFrame(tick); } };
  requestAnimationFrame(tick);
}
window.replayReady = true;
