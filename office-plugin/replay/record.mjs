#!/usr/bin/env node
// 記録から作った 1 日を、オフィスで早送りして動画（MP4）に書き出す。依存なし（Chrome と ffmpeg を使う）。
//
//   node office-plugin/replay/record.mjs --timeline timeline.json --out office.mp4 [--seconds 120] [--size 1080x1920] [--fps 30]
//
// リポジトリを手元の HTTP で配り、Chrome（ヘッドレス）で replay.html を開いて 1 コマずつ進め、画面を撮って ffmpeg に渡す。
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => (a.startsWith('--') ? [...acc, [a.slice(2), all[i + 1]]] : acc), []));
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const timelineFile = path.resolve(args.timeline ?? 'timeline.json');
const out = path.resolve(args.out ?? 'office.mp4');
const [width, height] = (args.size ?? '1080x1920').split('x').map(Number);
const query = new URLSearchParams({ record: '1', timeline: '/__timeline.json' });
for (const k of ['seconds', 'fps', 'seed', 'minDesk', 'minUnread', 'speed']) if (args[k]) query.set(k, args[k]);
const limit = args.frames ? Number(args.frames) : Infinity;   // 試しに先頭だけ撮る
const chromePath = args.chrome ?? '/usr/bin/google-chrome';

const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.json': 'application/json', '.png': 'image/png' };
const server = http.createServer((req, res) => {
  const url = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  const file = url === '/__timeline.json' ? timelineFile : path.join(root, path.normalize(url));
  if (!file.startsWith(root) && file !== timelineFile) { res.writeHead(403).end(); return; }
  fs.readFile(file, (error, body) => {
    if (error) { res.writeHead(404).end(); return; }
    res.writeHead(200, { 'content-type': TYPES[path.extname(file)] ?? 'application/octet-stream' }).end(body);
  });
});
await new Promise((done) => server.listen(0, '127.0.0.1', done));
const base = `http://127.0.0.1:${server.address().port}`;

const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'office-record-'));
const chrome = spawn(chromePath, [
  '--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars',
  ...(args.gpu ? ['--use-angle=' + args.gpu, '--ignore-gpu-blocklist', '--enable-gpu'] : ['--use-angle=swiftshader', '--enable-unsafe-swiftshader']), `--window-size=${width},${height}`, 'about:blank',
], { stdio: ['ignore', 'ignore', 'pipe'] });
const port = await new Promise((done, fail) => {
  let log = '';
  chrome.stderr.on('data', (d) => { log += d; const m = /DevTools listening on ws:\/\/[^:]+:(\d+)\//.exec(log); if (m) done(Number(m[1])); });
  chrome.on('exit', (code) => fail(new Error(`chrome exited ${code}`)));
});

const target = (await (await fetch(`http://127.0.0.1:${port}/json/list`)).json()).find((t) => t.type === 'page');
const ws = new WebSocket(target.webSocketDebuggerUrl);
await new Promise((done) => ws.addEventListener('open', done, { once: true }));
let serial = 0;
const pending = new Map();
ws.addEventListener('message', (event) => {
  const msg = JSON.parse(event.data);
  if (msg.id && pending.has(msg.id)) { const { done, fail } = pending.get(msg.id); pending.delete(msg.id); msg.error ? fail(new Error(msg.error.message)) : done(msg.result); }
});
const send = (method, params = {}) => new Promise((done, fail) => { const id = ++serial; pending.set(id, { done, fail }); ws.send(JSON.stringify({ id, method, params })); });
const evaluate = async (expression) => {
  const r = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
  if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? r.exceptionDetails.text);
  return r.result.value;
};

const cleanup = () => { try { chrome.kill('SIGKILL'); } catch {} server.close(); fs.rmSync(profile, { recursive: true, force: true }); };
try {
  await send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false });
  await send('Page.enable');
  await send('Runtime.enable');
  await send('Page.navigate', { url: `${base}/office-plugin/replay/replay.html?${query}` });
  const t0 = Date.now();
  while (!(await evaluate('window.replayReady === true').catch(() => false))) {
    if (Date.now() - t0 > 60_000) throw new Error('replay page did not get ready');
    await new Promise((r) => setTimeout(r, 200));
  }
  const { frames, fps } = await evaluate('({ frames: replay.frames, fps: replay.fps })');
  const total = Math.min(frames, limit);
  const ffmpeg = spawn(args.ffmpeg ?? 'ffmpeg', [
    '-y', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'mjpeg', '-i', '-',
    '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-preset', 'medium', '-crf', '18', '-movflags', '+faststart', out,
  ], { stdio: ['pipe', 'inherit', 'inherit'] });
  const started = Date.now();
  for (let i = 0; i < total; i++) {
    await evaluate(`replay.frame(${i})`);
    const shot = await send('Page.captureScreenshot', { format: 'jpeg', quality: 92 });
    if (!ffmpeg.stdin.write(Buffer.from(shot.data, 'base64'))) await new Promise((r) => ffmpeg.stdin.once('drain', r));
    if (i % (fps * 10) === 0) process.stdout.write(`\r${i}/${total} frames (${Math.round((Date.now() - started) / 1000)}s)`);
  }
  ffmpeg.stdin.end();
  await new Promise((done, fail) => ffmpeg.on('exit', (code) => (code === 0 ? done() : fail(new Error(`ffmpeg exited ${code}`)))));
  console.log(`\nwrote ${out} (${total} frames, ${Math.round((Date.now() - started) / 1000)}s)`);
} finally {
  ws.close();
  cleanup();
}
