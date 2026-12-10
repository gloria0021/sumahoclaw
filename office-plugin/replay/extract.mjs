#!/usr/bin/env node
// 記録から、オフィスの 1 日を作り直すための状態の並び（タイムライン）を書き出す。
// 読むのは各エージェントの DB の時刻と種類だけ（実行の始まり・終わり、会話か自動化か、利用者が起こした実行か、会話に届いた結果）。
// 本文は「NO_REPLY などの返事なしか」を見分けるのに読むだけで、書き出さない。
//
//   node office-plugin/replay/extract.mjs --date 2026-12-08 --out timeline.json
//
// Gateway が書き込み中の DB は開かず、写しを一時フォルダに取って読み、終わったら消す。
import { DatabaseSync } from 'node:sqlite';
import { execFileSync } from 'node:child_process';
import { brotliDecompressSync, zstdDecompressSync } from 'node:zlib';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => (a.startsWith('--') ? [...acc, [a.slice(2), all[i + 1]]] : acc), []));
const date = args.date ?? '2026-12-08';
const tz = args.tz ?? '+09:00';
const out = args.out ?? 'timeline.json';
const stateDir = args.state ?? path.join(os.homedir(), '.openclaw');
/** 未読のままにする長さの上限（既読にした時刻は記録に無いので、利用者が次に何か頼むまで、長くてもこの時間で既読とみなす）。 */
const UNREAD_MAX_MS = Number(args['unread-max-min'] ?? 180) * 60_000;
const SILENT = new Set(['NO_REPLY', 'HEARTBEAT_OK', '']);

const gw = (method, params) => JSON.parse(execFileSync('openclaw', ['gateway', 'call', method, ...(params ? ['--params', JSON.stringify(params)] : []), '--json'], { encoding: 'utf8', maxBuffer: 64 << 20 }));
const action = (actionId) => gw('plugins.sessionAction', { pluginId: 'claws-office', actionId, payload: {} }).result ?? {};

// オフィスに出しているエージェント（並び・キャラクター）。設定が無ければ一覧の先頭 4 体
const list = gw('agents.list').agents ?? [];
const layout = action('layout.get').layout;
const avatars = action('avatars.get').avatars ?? {};
const ids = (args.agents?.split(',') ?? layout?.order?.filter((id) => !layout.hidden?.includes(id)) ?? list.map((a) => a.id)).slice(0, 4);
const agents = ids.map((id) => {
  const a = list.find((x) => x.id === id);
  return { id, name: a?.identity?.name ?? a?.name ?? id, ...(Number.isInteger(avatars[id]) ? { preset: avatars[id] } : {}) };
});

// 朝 7 時から 24 時間（マスター指定 2026-12-10。Web 版の行動記録と同じ）
const start = Date.parse(`${date}T${String(Number(args['from-hour'] ?? 7)).padStart(2, '0')}:00:00${tz}`);
const end = start + 86_400_000;
const isJob = (key) => key?.split(':')[2] === 'cron';

const decode = (json, blob, codec) => {
  if (json) return json;
  if (!blob) return null;
  if (codec === 'br') return brotliDecompressSync(blob).toString('utf8');
  if (codec === 'zstd' || codec === undefined) { try { return zstdDecompressSync(blob).toString('utf8'); } catch { return null; } }
  return null;
};
const textOf = (message) => {
  const c = message?.content;
  if (typeof c === 'string') return c.trim();
  return Array.isArray(c) ? c.filter((p) => p?.type === 'text').map((p) => p.text ?? '').join('').trim() : '';
};

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'office-replay-'));
const runs = [];
const unreadStarts = [];
try {
  for (const { id } of agents) {
    const src = path.join(stateDir, 'agents', id, 'agent', 'openclaw-agent.sqlite');
    if (!fs.existsSync(src)) { console.warn(`no database for ${id}`); continue; }
    const copy = path.join(tmp, `${id}.sqlite`);
    fs.copyFileSync(src, copy);
    if (fs.existsSync(`${src}-wal`)) fs.copyFileSync(`${src}-wal`, `${copy}-wal`);
    const db = new DatabaseSync(copy, { readOnly: true });
    // 実行の始まりと終わり（前後に 1 時間の余裕を見て読み、日をまたぐ実行も拾う）
    const byRun = new Map();
    for (const r of db.prepare('select event_json, event_payload, event_codec from trajectory_runtime_events where created_at between ? and ?').all(start - 3_600_000, end + 3_600_000)) {
      const text = decode(r.event_json, r.event_payload, r.event_codec);
      if (!text) continue;
      const e = JSON.parse(text);
      if (e.type !== 'session.started' && e.type !== 'session.ended') continue;
      const k = e.runId ?? e.traceId;
      const run = byRun.get(k) ?? { agentId: id, key: e.sessionKey, sessionId: e.sessionId };
      if (e.type === 'session.started') { run.start = Date.parse(e.ts); run.trigger = e.data?.trigger ?? null; } else run.end = Date.parse(e.ts);
      byRun.set(k, run);
    }
    const mine = [...byRun.values()].filter((r) => r.start && r.end && r.end >= start && r.start < end);
    // 会話に返事を残した実行か（利用者が起こしたものでない実行の終わりに、未読ができる）
    const replies = db.prepare("select event_json, event_zstd, created_at from transcript_events where session_id = ? and message_role = 'assistant' and created_at between ? and ?");
    // 実行を起こした発言（始まりの直前の利用者の発言）。チャンネル（Discord など）から届いた利用者の発言は trigger が付かないので、ここで見分ける
    const prompt = db.prepare("select event_json, event_zstd from transcript_events where session_id = ? and message_role = 'user' and created_at between ? and ? order by created_at desc limit 1");
    const byUser = (r) => {
      if (r.trigger === 'user') return true;
      const row = prompt.get(r.sessionId, r.start - 120_000, r.start + 2_000);
      const text = row && decode(row.event_json, row.event_zstd);
      if (!text) return false;
      const m = JSON.parse(text);
      return ((m.message ?? m).provenance?.kind ?? 'external_user') === 'external_user';
    };
    for (const r of mine) {
      const user = !isJob(r.key) && byUser(r);
      runs.push({ agentId: id, kind: isJob(r.key) ? 'job' : 'session', start: r.start, end: r.end, user });
      if (isJob(r.key) || user) continue;
      const said = replies.all(r.sessionId, r.start, r.end + 5_000).some((m) => {
        const text = decode(m.event_json, m.event_zstd);
        if (!text) return false;
        const msg = JSON.parse(text).message ?? JSON.parse(text);
        return msg.stopReason === 'stop' && !SILENT.has(textOf(msg));
      });
      if (said) unreadStarts.push({ agentId: id, at: r.end });
    }
    // 自動化の結果が会話に直接届いたもの（announce）
    for (const m of db.prepare("select event_json, event_zstd, created_at from transcript_events where message_role = 'assistant' and created_at between ? and ?").all(start, end)) {
      const text = decode(m.event_json, m.event_zstd);
      if (text?.includes('"automation-result"')) unreadStarts.push({ agentId: id, at: m.created_at });
    }
    db.close();
  }
} finally {
  fs.rmSync(tmp, { recursive: true, force: true });
}

// 未読: 届いてから、そのエージェントに利用者が次に頼むまで（上限あり）
const unread = unreadStarts.map((u) => {
  const next = runs.filter((r) => r.agentId === u.agentId && r.user && r.start > u.at).map((r) => r.start).sort((a, b) => a - b)[0];
  return { agentId: u.agentId, start: u.at, end: Math.min(next ?? Infinity, u.at + UNREAD_MAX_MS, end) };
}).filter((u) => u.end > u.start);

runs.sort((a, b) => a.start - b.start);
const timeline = { version: 1, date, tz, start, end, agents, runs, unread };
fs.writeFileSync(out, JSON.stringify(timeline));
for (const a of agents) {
  const r = runs.filter((x) => x.agentId === a.id);
  const u = unread.filter((x) => x.agentId === a.id);
  console.log(`${a.id}: 実行 ${r.length}（会話 ${r.filter((x) => x.kind === 'session').length}・ジョブ ${r.filter((x) => x.kind === 'job').length}）、未読 ${u.length} 回 計 ${Math.round(u.reduce((s, x) => s + x.end - x.start, 0) / 60_000)} 分`);
}
console.log(`wrote ${out}`);
