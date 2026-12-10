// Control UI の代わりに、ビルドしたプラグインの画面をそのまま載せる見た目確認用の台（Gateway にはつながない）。
// データは data.js（scripts/preview.mjs が Gateway のエージェント一覧から作る）と、下の仮のセッション。
import plugin from './plugin/index.js';
import { AGENTS } from './data.js';

const listeners = new Set();
const sessionListeners = new Set();
const now = Date.now();
let sessions = [
  { key: 'agent:oracle:main', agentId: 'oracle', label: 'main', lastActivityAt: now - 3600e3, lastMessagePreview: '明日は 10 時から打ち合わせが 1 件あります' },
  { key: 'agent:architect:dashboard:a', agentId: 'architect', label: 'vertical-office-web', status: 'running', lastActivityAt: now - 60e3, activitySummary: { text: 'プラグインの見た目を直しています' } },
  { key: 'agent:architect:cron:watch:run:1', agentId: 'architect', label: 'Moonshot見回り', lastActivityAt: now - 1800e3, lastAssistantMessage: { text: 'ムーンショットが提案しました。' } },
  { key: 'agent:blue:main', agentId: 'blue', label: 'main', lastActivityAt: now - 7200e3, lastMessagePreview: '経費の申請を 2 件出しました' },
  { key: 'agent:codeholder:main', agentId: 'codeholder', label: 'main', lastActivityAt: now - 5400e3, lastAssistantMessage: { text: 'Gateway の更新を確かめました' } },
];
const emit = () => { const snap = { result: { sessions }, loading: false, error: null }; sessionListeners.forEach((l) => l(snap)); listeners.forEach((l) => l()); };

const abort = new AbortController();
const registry = { pages: [] };
const host = {
  apiVersion: 1, pluginId: 'claws-office', signal: abort.signal, basePath: '', locale: 'ja',
  connection: { connected: true },
  redact: (t) => t,
  request: async (method, params) => {
    if (method === 'plugins.sessionAction') {
      // 行動記録は、プレビューを作ったときに読んだ見本の日（replay.json）を返す
      if (params.actionId === 'replay.timeline') return { ok: true, result: await (await fetch('./replay.json')).json() };
      return { ok: true, result: String(params.actionId).startsWith('layout.') ? { layout: null } : { avatars: {} } };
    }
    // 自動化の登録名（プレビューを作ったときに Gateway から読んだ id と名前だけ）
    if (method === 'cron.list') return { jobs: params.offset ? [] : (await (await fetch('./jobs.json')).json()).filter((j) => j.agentId === params.agentId) };
    throw new Error(`preview: ${method}`);
  },
  onEvent: () => () => {},
  subscribe: (l) => { listeners.add(l); return () => listeners.delete(l); },
  sessions: {
    get rows() { return sessions; }, selectedKey: '', normalizeKey: (k) => k, refresh: async () => {},
    observe: (_q, l) => { sessionListeners.add(l); queueMicrotask(() => l({ result: { sessions }, loading: false, error: null })); return { refresh: async () => {}, dispose: () => sessionListeners.delete(l) }; },
    open: (s) => console.log('open session', s),
  },
  agents: { rows: AGENTS, selectedId: null, defaultId: null, scopeId: null, select() {}, setScope() {}, refresh: async () => {} },
  components: {
    mountAgentAvatar(container, props) {
      const img = document.createElement('img');
      img.src = AGENTS.find((a) => a.id === props.agentId)?.identity?.avatarUrl ?? '';
      img.alt = '';
      container.append(img);
      return { update() {}, dispose() { img.remove(); } };
    },
  },
  navigation: { openPage() {}, pageHref: () => '#' },
  ui: {
    invalidate() {}, registerPage: (p) => { registry.pages.push(p); return () => {}; },
    registerNavigation: () => () => {}, pinNavigation() {}, unpinNavigation() {}, isNavigationPinned: () => false,
    registerPanel: () => () => {}, openPanel() {}, registerAction: () => () => {}, registerAccessory: () => () => {},
    registerWidget: () => () => {}, registerInlineView: () => () => {}, registerReplacement: () => () => {}, selectReplacement() {},
  },
};

await plugin.activate(host);
const page = registry.pages[0];
page.mount(document.getElementById('page'), { host, signal: abort.signal, props: {}, presented: true, reportError: (e) => console.error(e), mountDefault: () => () => {} });

document.getElementById('theme').onclick = () => document.documentElement.classList.toggle('dark');
// 誰かを動かす: 止まっている人を順に動かし、動いている人を止める（ログと右の列の印の確認）
let turn = 0;
document.getElementById('run').onclick = () => {
  const ids = ['oracle', 'blue', 'codeholder', 'architect'];
  const id = ids[turn++ % ids.length];
  sessions = sessions.map((s) => s.key === `agent:${id}:main` || (id === 'architect' && s.key === 'agent:architect:dashboard:a')
    ? { ...s, status: s.status === 'running' ? 'done' : 'running', lastActivityAt: Date.now(), activitySummary: { text: s.status === 'running' ? '' : 'しらべものをしています' }, lastAssistantMessage: { text: '終わりました' } }
    : s);
  emit();
};
