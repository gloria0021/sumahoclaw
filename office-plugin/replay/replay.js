// 記録から作った 1 日（extract.mjs のタイムライン）を、オフィスで早送りで再生する。録画（record.mjs）は replay.frame(i) で 1 コマずつ進める。
// ブラウザで開けば、そのまま早送りで流れる（?timeline=… と ?seconds=… で指定）。
const params = new URLSearchParams(location.search);

// 乱数を固定する（毎回同じ映像にする）。office.js を読み込む前に置き換える
let seed = Number(params.get('seed') ?? 8);
Math.random = () => { seed |= 0; seed = (seed + 0x6d2b79f5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };

const { office, preview } = await import(params.get('office') ?? '../../app/src/main/assets/office/office.js');

import { createReplay, REPLAY_DEFAULTS } from '../src/replay-tracks.js';
const FPS = Number(params.get('fps') ?? REPLAY_DEFAULTS.fps);
const SPEED = Number(params.get('speed') ?? REPLAY_DEFAULTS.speed);
const timeline = await (await fetch(params.get('timeline') ?? './timeline.json')).json();
const options = Object.fromEntries(['seconds', 'minDesk', 'minUnread'].filter((k) => params.has(k)).map((k) => [k, Number(params.get(k))]));
const replay = createReplay(timeline, options);
const SECONDS = replay.seconds;
const payload = (v) => replay.payloadAt(v);

const stage = document.getElementById('stage');
const clock = document.getElementById('clock');
const two = (n) => String(n).padStart(2, '0');
const WEEK = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];
let night = null, lastKey = '';
const BODY_CLASS = (dark) => { if (dark !== night) { night = dark; document.body.classList.toggle('light', !dark); } };

function show(v) {
  const real = replay.localAt(v);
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
