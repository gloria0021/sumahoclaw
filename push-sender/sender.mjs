#!/usr/bin/env node
// SumahoClaw の即時通知の送り手（spec 011）。Gateway に operator としてつなぎ、応答の完了・自動化の実行の終わり・承認待ちを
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
import { aadOf, automationResultFor, encryptBody, fitApproval, MESSAGE_VERSION, refOf, replyBody, replyToNotify } from './lib/content.mjs';
import { agentIdOfKey, agentNames, approvalEvent, automationDestination, automationRun, readApproval, readSession, SessionTracker } from './lib/detect.mjs';
import { buildMessage, DATA_LIMIT_BYTES, dataBytes, FcmClient } from './lib/fcm.mjs';
import { createDeviceIdentity, GatewayConnection } from './lib/gateway.mjs';
import { createHandler, listen } from './lib/http.mjs';
import { readJson, Registry, writeJsonPrivate } from './lib/registry.mjs';

const VERSION = '1.0.0';
const HISTORY_LIMIT = 6;
const CATCH_UP_LIMIT = 200;
const TTL = { reply: 3600, automation: 3600, 'approval-resolved': 600, test: 60 };
/** ジョブの届け先を覚えておく時間（届け先はめったに変わらない）。 */
const DESTINATION_CACHE_MS = 10 * 60_000;
/** 結果の書き込みが終わりの知らせより遅れたときに、もう一度だけ探すまでの待ち時間。 */
const RESULT_RETRY_MS = 1_000;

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

  const tracker = new SessionTracker();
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
  const broadcast = async (kind, fields, body, ttlSeconds, { urgent = true } = {}) => {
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
      const result = await fcm.send(buildMessage({ token: entry.fcmToken, data, ttlSeconds, urgent, collapseKey: `${kind === 'approval-resolved' ? 'approval' : kind}:${ref}`.slice(0, 200) }))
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

  /** 応答の完了を知らせる（最後の応答。自動化の結果なら印を付け、アプリが「自動化」の設定で決める）。 */
  const onReplyCompleted = async (session) => {
    if (!session.agentId || registry.devices.length === 0) return;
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
    const fields = { agentId: session.agentId, sessionKey: session.key, ...(reply.automation ? { automation: '1' } : {}) };
    await broadcast('reply', fields, body, TTL.reply);
  };

  const observeSession = (row, notify = true) => {
    const session = readSession(row);
    if (!session) return;
    if (session.title) titles.set(session.key, session.title);
    if (tracker.observe(session, { notify })) onReplyCompleted(session).catch((e) => log(`reply: ${e.message}`));
  };

  // ジョブごとの届け先の会話（id → [調べた時刻, 会話のキー]）
  const destinations = new Map();
  const destinationOf = async (jobId) => {
    const cached = destinations.get(jobId);
    if (cached && Date.now() - cached[0] < DESTINATION_CACHE_MS) return cached[1];
    const res = await gateway.request('cron.get', { id: jobId });
    const key = automationDestination(res?.job ?? res);
    destinations.set(jobId, [Date.now(), key]);
    return key;
  };

  /** 届け先の会話から、その回の結果を探す。終わりの知らせより書き込みが遅れたときのため、一度だけ待って探し直す。 */
  const findResult = async (sessionKey, agentId, run) => {
    for (let attempt = 0; attempt < 2; attempt++) {
      if (attempt > 0) await new Promise((done) => setTimeout(done, RESULT_RETRY_MS));
      const payload = await gateway.request('chat.history', { sessionKey, agentId, limit: HISTORY_LIMIT });
      const result = automationResultFor(payload?.messages, run.jobId, run.runAt);
      if (result) return result;
    }
    return null;
  };

  /**
   * 自動化の実行の終わりを、判定せずに全部端末へ流す。出すかどうかはアプリが決める（マスター指定 2026-12-15）。
   * 結果が会話に届いていれば、届け先の会話と本文を付けて高優先度で送る。それ以外（報告なし・失敗・届け方 none・
   * 外のチャンネルだけに届けた）は印だけを通常の優先度で送る。
   * Gateway は結果を届け先の会話に書き込んでも、その会話の sessions.changed を出さない（2026.12.10 で確認）ので、
   * 会話の変化からは見つけられない。
   */
  const onAutomationFinished = async (run) => {
    if (registry.devices.length === 0) return;
    let sessionKey = null;
    let body = null;
    if (run.delivered) {
      try {
        const destination = await destinationOf(run.jobId);
        const agentId = agentIdOfKey(destination) ?? run.agentId;
        const result = destination && agentId ? await findResult(destination, agentId, run) : null;
        if (result) {
          sessionKey = destination;
          // 同じメッセージを応答の完了として知らせ直さない
          lastReply.set(destination, result.id);
          body = replyBody(result, { agentName: await agentName(agentId), sessionTitle: titles.get(destination) ?? null });
        }
      } catch (error) {
        log(`automation: ${error.message}`);
      }
    }
    const fields = {
      jobId: run.jobId,
      runAt: run.runAt ?? '',
      delivered: run.delivered ? '1' : '0',
      ...(run.agentId ? { agentId: run.agentId } : {}),
      ...(sessionKey ? { sessionKey } : {}),
    };
    if (process.env.SUMAHOCLAW_PUSH_DEBUG) log(`debug automation ${run.jobId} delivered=${run.delivered} session=${sessionKey} body=${body !== null}`);
    await broadcast('automation', fields, body, TTL.automation, { urgent: sessionKey !== null });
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
      const run = automationRun(payload);
      if (run) onAutomationFinished(run).catch((e) => log(`automation: ${e.message}`));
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
