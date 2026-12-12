#!/usr/bin/env node
// SumahoClaw の即時通知の送り手（spec 011）。Gateway に operator としてつなぎ、応答の完了・承認待ち・自動化の失敗を
// 登録された端末へ FCM で送る。本文は端末ごとの鍵で暗号化する。OpenClaw には手を入れない。
//
//   node sender.mjs            # 常駐（systemd のユーザーサービスから）
//   node sender.mjs --check    # 設定と FCM の鍵を確かめ、Gateway へ 1 回つないで終わる
//
// 設定: ~/.config/sumahoclaw-push/config.json（SUMAHOCLAW_PUSH_CONFIG で変えられる）
// 状態: ~/.local/state/sumahoclaw-push/（SUMAHOCLAW_PUSH_STATE で変えられる）
import { readFile } from 'node:fs/promises';
import { homedir } from 'node:os';
import { join, resolve } from 'node:path';
import { aadOf, automationBody, encryptBody, fitApproval, MESSAGE_VERSION, refOf, replyBody, replyToNotify } from './lib/content.mjs';
import { agentNames, approvalEvent, automationFailure, automationJobId, isSilentJob, readApproval, readSession, RunTracker } from './lib/detect.mjs';
import { buildMessage, DATA_LIMIT_BYTES, dataBytes, FcmClient } from './lib/fcm.mjs';
import { createDeviceIdentity, GatewayConnection } from './lib/gateway.mjs';
import { createHandler, listen } from './lib/http.mjs';
import { readJson, Registry, writeJsonPrivate } from './lib/registry.mjs';

const VERSION = '1.0.0';
const HISTORY_LIMIT = 6;
const CATCH_UP_LIMIT = 200;
const SILENT_JOB_CACHE_MS = 10 * 60_000;
const TTL = { reply: 3600, 'approval-resolved': 600, 'automation-failure': 86400, test: 60 };

const log = (text) => console.log(`${new Date().toISOString()} ${text}`);
const expandHome = (path) => (path?.startsWith('~/') ? join(homedir(), path.slice(2)) : path);

async function loadConfig() {
  const path = process.env.SUMAHOCLAW_PUSH_CONFIG ?? join(homedir(), '.config/sumahoclaw-push/config.json');
  const config = await readJson(path, null);
  if (!config) throw new Error(`設定ファイルがありません: ${path}（push-sender/README.md）`);
  if (typeof config.gatewayUrl !== 'string') throw new Error('設定に gatewayUrl がありません');
  if (typeof config.serviceAccountFile !== 'string') throw new Error('設定に serviceAccountFile がありません');
  return {
    gatewayUrl: config.gatewayUrl,
    // 設定に書かなければ環境変数から（OpenClaw と同じ名前。systemd の EnvironmentFile で渡せる）
    gatewayToken: config.gatewayToken ?? process.env.GATEWAY_AUTH_TOKEN ?? null,
    serviceAccountFile: resolve(expandHome(config.serviceAccountFile)),
    listen: config.listen ?? '127.0.0.1:18791',
    // 通知を届けてよい端末（Gateway の機器の id）。無ければどの端末も登録できない（本文に会話と承認の中身が入るため）
    // 書いていない（null）と、空の一覧を書いた（空の Set）は分ける。書いていなければ登録も配信もしないが、既存の登録は消さない
    allowedDevices: Array.isArray(config.allowedDevices) ? new Set(config.allowedDevices.filter((id) => typeof id === 'string')) : null,
    stateDir: resolve(expandHome(process.env.SUMAHOCLAW_PUSH_STATE ?? config.stateDir ?? join(homedir(), '.local/state/sumahoclaw-push'))),
  };
}

async function main() {
  const check = process.argv.includes('--check');
  const config = await loadConfig();
  const account = JSON.parse(await readFile(config.serviceAccountFile, 'utf8'));
  const fcm = new FcmClient(account);
  const registry = await Registry.open(config.stateDir);
  const allowed = (deviceId) => config.allowedDevices?.has(deviceId) ?? false;
  if (!config.allowedDevices) log('allowedDevices is not set: no device can register or receive (see push-sender/README.md)');
  // 許可を外した端末は、既にある登録からも除く。確かめるだけ（--check）のときは数えるだけで消さない（CJ 再レビュー 2026-12-06）
  const disallowed = config.allowedDevices ? registry.devices.filter((d) => !allowed(d.deviceId)) : [];
  if (check) {
    if (disallowed.length) log(`would remove ${disallowed.length} registered device(s) not in allowedDevices on the next start`);
  } else {
    for (const entry of disallowed) {
      log(`removed ${entry.deviceId.slice(0, 8)}: not in allowedDevices`);
      await registry.remove(entry.deviceId);
    }
  }
  const identityPath = join(config.stateDir, 'device.json');
  let identity = await readJson(identityPath, null);
  if (!identity) {
    identity = createDeviceIdentity();
    await writeJsonPrivate(identityPath, identity);
    log(`created device identity ${identity.deviceId.slice(0, 8)}`);
  }

  const gateway = new GatewayConnection({ url: config.gatewayUrl, token: config.gatewayToken, identity, version: VERSION, log });
  let saving = Promise.resolve();
  gateway.on('deviceToken', () => {
    saving = writeJsonPrivate(identityPath, identity).catch((e) => log(`state: ${e.message}`));
  });
  gateway.on('state', (state) => log(`gateway: ${state}`));

  if (check) {
    log(`config ok. FCM project ${fcm.projectId}. devices ${registry.devices.length}`);
    gateway.start();
    const result = await new Promise((done) => {
      const timer = setTimeout(() => done(gateway.state), 20_000);
      gateway.on('state', (state) => {
        if (state === 'connected' || state === 'error') {
          clearTimeout(timer);
          done(state);
        }
      });
    });
    gateway.stop();
    await saving;
    log(result === 'connected' ? 'check ok: connected to the gateway' : `check: gateway is ${result}`);
    process.exit(result === 'connected' ? 0 : 1);
  }

  const tracker = new RunTracker();
  const titles = new Map();
  let names = new Map();
  const lastReply = new Map();

  const refreshAgents = async () => {
    try {
      names = agentNames(await gateway.request('agents.list', {}));
    } catch (error) {
      log(`agents.list failed: ${error.message}`);
    }
  };
  const agentName = async (agentId) => {
    if (!agentId) return null;
    if (!names.has(agentId)) await refreshAgents();
    return names.get(agentId) ?? agentId;
  };

  /** 登録された端末すべてへ送る。本文は端末ごとの鍵で暗号化する。 */
  const broadcast = async (kind, fields, body, ttlSeconds) => {
    const at = String(Date.now());
    const ref = refOf(kind, fields);
    for (const entry of registry.devices.filter((d) => allowed(d.deviceId))) {
      const data = { v: MESSAGE_VERSION, kind, at, ...fields };
      if (body) data.body = encryptBody(entry.contentKey, aadOf(kind, at, ref), body);
      // それでも上限を超えるなら本文を外して送る（端末は Gateway から取るか、題だけの通知にする）
      if (dataBytes(data) > DATA_LIMIT_BYTES) {
        log(`fcm: ${kind} body too large, sending without body`);
        delete data.body;
      }
      const result = await fcm.send(buildMessage({ token: entry.fcmToken, data, ttlSeconds, collapseKey: `${kind === 'approval-resolved' ? 'approval' : kind}:${ref}`.slice(0, 200) }))
        .catch((error) => (log(`fcm: ${error.message}`), 'failed'));
      const who = entry.deviceId.slice(0, 8);
      if (result === 'invalid') {
        log(`fcm: ${who} is no longer valid, removed`);
        await registry.remove(entry.deviceId);
      } else {
        await registry.markSent(entry.deviceId, result === 'ok' ? null : result);
        if (result !== 'ok') log(`fcm: ${kind} to ${who} ${result}`);
      }
    }
  };

  // ジョブごとの「結果を届けない」か（id → [調べた時刻, 答え]）
  const silentJobs = new Map();
  const isSilentAutomation = async (key) => {
    const jobId = automationJobId(key);
    if (!jobId) return false;
    const cached = silentJobs.get(jobId);
    if (cached && Date.now() - cached[0] < SILENT_JOB_CACHE_MS) return cached[1];
    try {
      const res = await gateway.request('cron.get', { id: jobId });
      const silent = isSilentJob(res?.job ?? res);
      silentJobs.set(jobId, [Date.now(), silent]);
      return silent;
    } catch (error) {
      // 読めなければ今までどおり通知する
      log(`cron.get failed: ${error.message}`);
      return false;
    }
  };

  const onReplyCompleted = async (session) => {
    if (!session.agentId || registry.devices.length === 0) return;
    // 結果を届けない（届け方 none）ジョブの実行は、会話に出ないのと同じく通知もしない（マスター指摘 2026-12-12）
    if (await isSilentAutomation(session.key)) return;
    let payload;
    try {
      payload = await gateway.request('chat.history', { sessionKey: session.key, agentId: session.agentId, limit: HISTORY_LIMIT });
    } catch (error) {
      log(`chat.history failed: ${error.message}`);
      return;
    }
    const reply = replyToNotify(payload?.messages);
    if (!reply || lastReply.get(session.key) === reply.id) return;
    lastReply.set(session.key, reply.id);
    const body = replyBody(reply, { agentName: await agentName(session.agentId), sessionTitle: session.title ?? titles.get(session.key) ?? null });
    await broadcast('reply', { agentId: session.agentId, sessionKey: session.key }, body, TTL.reply);
  };

  const observeSession = (row, notify = true) => {
    const session = readSession(row);
    if (!session) return;
    if (session.title) titles.set(session.key, session.title);
    if (tracker.observe(session, { notify })) onReplyCompleted(session).catch((e) => log(`reply: ${e.message}`));
  };

  gateway.on('hello', async () => {
    try {
      await gateway.request('sessions.subscribe', {});
      await refreshAgents();
      // 切れていたあいだに終わった応答を補う（初めて見た会話では出さない）
      const list = await gateway.request('sessions.list', { limit: CATCH_UP_LIMIT });
      for (const row of list?.sessions ?? []) observeSession(row);
      if (process.env.SUMAHOCLAW_PUSH_DEBUG) log(`debug seeded ${list?.sessions?.length ?? 0} sessions, running ${(list?.sessions ?? []).filter((r) => readSession(r)?.running).map((r) => r.key).join(' ')}`);
    } catch (error) {
      log(`setup after connect failed: ${error.message}`);
    }
  });

  gateway.on('event', (name, payload) => {
    if (process.env.SUMAHOCLAW_PUSH_DEBUG === '2') log(`debug event ${name}`);
    if (name === 'sessions.changed') {
      if (process.env.SUMAHOCLAW_PUSH_DEBUG) {
        const row = payload?.session;
        log(`debug sessions.changed top=${Object.keys(payload ?? {}).join(',')} key=${row?.key ?? payload?.key} hasActiveRun=${row?.hasActiveRun}/${payload?.hasActiveRun} status=${row?.status}/${payload?.status}`);
      }
      if (payload?.session) observeSession(payload.session);
      return;
    }
    if (name === 'cron') {
      const failure = automationFailure(payload);
      if (failure && registry.devices.length) {
        broadcast('automation-failure', { agentId: failure.agentId, jobId: failure.jobId }, automationBody(failure), TTL['automation-failure'])
          .catch((e) => log(`cron: ${e.message}`));
      }
      return;
    }
    const approval = approvalEvent(name);
    if (!approval || registry.devices.length === 0) return;
    if (approval.resolved) {
      if (typeof payload?.id === 'string') {
        broadcast('approval-resolved', { approvalKind: approval.kind, approvalId: payload.id }, null, TTL['approval-resolved']).catch((e) => log(`approval: ${e.message}`));
      }
      return;
    }
    const item = readApproval(approval.kind, payload);
    if (!item) return;
    (async () => {
      const body = fitApproval({
        agentName: await agentName(item.agentId),
        sessionTitle: item.sessionKey ? titles.get(item.sessionKey) ?? null : null,
        detail: item.detail,
        target: item.target,
        warning: item.warning,
        decisions: item.decisions,
        createdAtMs: item.createdAtMs,
        expiresAtMs: item.expiresAtMs,
      });
      const ttl = Math.max(60, (item.expiresAtMs - Date.now()) / 1000);
      await broadcast('approval', { approvalKind: item.kind, approvalId: item.id, agentId: item.agentId, sessionKey: item.sessionKey }, body, ttl);
    })().catch((e) => log(`approval: ${e.message}`));
  });

  const handler = createHandler({
    allowed,
    presence: () => gateway.request('system-presence', {}),
    registry,
    log,
    status: () => ({ version: VERSION, gateway: gateway.state, lastEventAt: gateway.lastEventAt, devices: registry.devices.length }),
    sendTest: async (entry) => {
      const data = { v: MESSAGE_VERSION, kind: 'test', at: String(Date.now()) };
      const result = await fcm.send(buildMessage({ token: entry.fcmToken, data, ttlSeconds: TTL.test, collapseKey: 'test' }));
      if (result === 'invalid') await registry.remove(entry.deviceId);
      return result;
    },
  });
  await listen(handler, config.listen);
  log(`listening on ${config.listen}. devices ${registry.devices.length}. device ${identity.deviceId.slice(0, 8)}`);
  gateway.start();

  const shutdown = () => {
    gateway.stop();
    process.exit(0);
  };
  process.on('SIGTERM', shutdown);
  process.on('SIGINT', shutdown);
}

main().catch((error) => {
  console.error(`止めました: ${error.message}`);
  process.exit(1);
});
