// キャラクターの選択を Gateway に保存して、Web 版（このプラグインのページ）と SumahoClaw のアプリで共有する口。
// アプリは Gateway の plugins.sessionAction でこの操作を呼ぶ（pluginId は claws-office、actionId は下の操作名）。
// プラグインが無い Gateway ではアプリが「unknown plugin session action」を受け取り、端末だけで動く（spec 009「Web 版」）。
import { Type } from "typebox";
import { defineFeatureContract } from "openclaw/plugin-sdk/feature-contract";

/** キャラクターの番号の上限（office.js の PRESETS は今 20 種類。増やしても口を変えずに済むよう余裕を持たせる）。 */
export const MAX_PRESET = 63;
/** 保存するエージェントの数の上限。 */
export const MAX_AGENTS = 256;

const AgentId = Type.String({ minLength: 1, maxLength: 128 });
const Preset = Type.Integer({ minimum: 0, maximum: MAX_PRESET });
/** エージェントの id → キャラクターの番号。選んでいないエージェントは入らない（office.js の既定で決まる）。 */
const Avatars = Type.Record(Type.String({ minLength: 1, maxLength: 128 }), Preset, { maxProperties: MAX_AGENTS });
const AvatarsResult = Type.Object({ avatars: Avatars }, { additionalProperties: false });
/**
 * サイドパネルのタブとオフィスの席に出すエージェントの並び（アプリの AgentLayout と同じ形）。
 * order に無いエージェントは Gateway の並びのまま後ろに付き、hidden を除いた先頭 4 体が出る。
 */
const AgentIds = Type.Array(AgentId, { maxItems: MAX_AGENTS, uniqueItems: true });
export const Layout = Type.Object({ order: AgentIds, hidden: AgentIds }, { additionalProperties: false });
/** まだ誰も並びを決めていなければ null。 */
const LayoutResult = Type.Object({ layout: Type.Union([Layout, Type.Null()]) }, { additionalProperties: false });

/** 行動記録: その日（朝 7 時から 24 時間）の実行と未読。時刻と種類だけ（本文は返さない）。 */
const Span = { agentId: AgentId, start: Type.Number(), end: Type.Number() };
const ReplayTimeline = Type.Object({
  start: Type.Number(),
  end: Type.Number(),
  runs: Type.Array(Type.Object({ ...Span, kind: Type.Union([Type.Literal("session"), Type.Literal("job")]), title: Type.String({ maxLength: 200 }), jobId: Type.Optional(Type.String({ minLength: 1, maxLength: 128 })) }, { additionalProperties: false })),
  unread: Type.Array(Type.Object(Span, { additionalProperties: false })),
}, { additionalProperties: false });

export const contract = defineFeatureContract({
  pluginId: "claws-office",
  operations: {
    "avatars.get": {
      kind: "query",
      description: "List the virtual office character chosen for each agent.",
      input: Type.Object({}, { additionalProperties: false }),
      output: AvatarsResult,
    },
    "avatars.set": {
      kind: "action",
      description: "Choose the virtual office character for one agent, or clear it with null.",
      input: Type.Object({ agentId: AgentId, preset: Type.Union([Preset, Type.Null()]) }, { additionalProperties: false }),
      output: AvatarsResult,
    },
    "avatars.seed": {
      kind: "action",
      description: "Store characters only for agents that have none yet; existing choices win.",
      input: Type.Object({ avatars: Avatars }, { additionalProperties: false }),
      output: AvatarsResult,
    },
    "layout.get": {
      kind: "query",
      description: "Read the agent lineup shown as sidebar tabs and office seats.",
      input: Type.Object({}, { additionalProperties: false }),
      output: LayoutResult,
    },
    "layout.set": {
      kind: "action",
      description: "Replace the agent lineup shown as sidebar tabs and office seats, or clear it with null.",
      input: Type.Object({ layout: Type.Union([Layout, Type.Null()]) }, { additionalProperties: false }),
      output: LayoutResult,
    },
    "layout.seed": {
      kind: "action",
      description: "Store the agent lineup only when none is saved yet; an existing lineup wins.",
      input: Type.Object({ layout: Layout }, { additionalProperties: false }),
      output: LayoutResult,
    },
    "replay.timeline": {
      kind: "query",
      description: "Read when each agent was working and had unread replies on one or two days (from 7:00 local time), for the office replay.",
      input: Type.Object({
        date: Type.String({ pattern: "^\\d{4}-\\d{2}-\\d{2}$" }),
        agentIds: Type.Array(AgentId, { minItems: 1, maxItems: 4, uniqueItems: true }),
        tzOffsetMinutes: Type.Integer({ minimum: -14 * 60, maximum: 14 * 60 }),
        /** 読む日数（翌朝 7 時をまたぐ時間帯は 2。未読も 7 時で切らずに続けて数える）。既定は 1。 */
        days: Type.Optional(Type.Integer({ minimum: 1, maximum: 2 })),
      }, { additionalProperties: false }),
      output: ReplayTimeline,
    },
  },
  events: {
    avatars_changed: AvatarsResult,
    layout_changed: LayoutResult,
  },
});
