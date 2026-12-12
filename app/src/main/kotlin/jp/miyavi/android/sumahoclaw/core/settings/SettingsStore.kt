package jp.miyavi.android.sumahoclaw.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import jp.miyavi.android.sumahoclaw.core.shortcut.ShortcutSettings

/** 外観。テーマとは独立（data-model 4）。 */
enum class Appearance { SYSTEM, LIGHT, DARK }

/** ベーステーマ（FR-081）。 */
enum class AppTheme { OPENCLAW, MODERN, DYNAMIC, CUSTOM }

/** 浮いている面の透かし方（FR-082）。 */
enum class SurfaceStyle { GLASS, BLUR }

enum class AppFont { LINE_SEED_JP, SYSTEM }

/** セッション履歴の並べ方。 */
enum class SessionGrouping { UPDATED, FOLDER }

data class ThemeSettings(
    val appearance: Appearance = Appearance.SYSTEM,
    val theme: AppTheme = AppTheme.OPENCLAW,
    val customSeedArgb: Int? = null,
    val surfaceStyle: SurfaceStyle = SurfaceStyle.GLASS,
    /** ガラスの屈折の強さ（0〜10）。 */
    val glassRefraction: Int = DEFAULT_GLASS_REFRACTION,
    /** ぼかしの強さ（0〜10）。 */
    val blurStrength: Int = DEFAULT_BLUR_STRENGTH,
    val font: AppFont = AppFont.LINE_SEED_JP,
    /** 本文の文字の大きさ（sp。15〜20 を 0.5 刻み。マスター指定 2026-12-07）。 */
    val fontSizeSp: Float = DEFAULT_FONT_SIZE_SP,
) {
    companion object {
        const val MIN_FONT_SIZE_SP = 15f
        const val MAX_FONT_SIZE_SP = 20f
        const val DEFAULT_FONT_SIZE_SP = 16f
        /** 文字の大きさの刻み（sp）。 */
        const val FONT_SIZE_STEP_SP = 0.5f

        /** 刻みにそろえて範囲に収める。 */
        fun snapFontSize(sp: Float): Float =
            (kotlin.math.round(sp / FONT_SIZE_STEP_SP) * FONT_SIZE_STEP_SP).coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        const val MIN_LEVEL = 0
        const val MAX_LEVEL = 10
        const val DEFAULT_GLASS_REFRACTION = 6
        const val DEFAULT_BLUR_STRENGTH = 3
    }
}

data class NotificationSettings(
    /** 通知ぜんたいのオン・オフ（オフなら常駐もしない。マスター指定 2026-11-24）。 */
    val enabled: Boolean = true,
    /** 常時接続（常駐して裏でも通知を受ける）。電池を使うので既定はオフ（マスター指定 2026-11-26）。 */
    val backgroundConnection: Boolean = false,
    val notifyReplies: Boolean = true,
    val notifyApprovals: Boolean = true,
    /**
     * 自動化（ジョブ）の通知。実行が終わったときの応答と失敗を 1 つのスイッチでまとめて切り替える
     * （マスター指定 2026-12-10。応答と失敗を別々に選ぶトグルボタンは分かりにくかった）。
     */
    val notifyAutomation: Boolean = true,
)

/**
 * 触感フィードバックの種類（設定 → 機能 → 触感フィードバック。AGENTS.md 2.12）。並びは設定の画面の順。
 * 名前は保存に使うので変えない。
 */
enum class HapticKind {
    /** 指で引いて「離せば決まる」境目を越えた（サイドパネルの開け閉め）。 */
    GESTURE,
    /** 段にはまった（段のあるスライダー、高速スクロールの吹き出しの見出し）。 */
    DETENT,
    /** スイッチと 1 つを選ぶ切り替え。 */
    TOGGLE,
    /** 長押しでメニューが開いた。 */
    LONG_PRESS,
    /** 承認の確認で承認した・拒否した。 */
    APPROVAL,
    /** 送って待っているあいだに応答が終わった。 */
    REPLY_DONE,
    /** 操作が失敗した（送れない・保存できない）。 */
    FAILURE,
}

/** 触感フィードバックの設定。既定はすべてオン（マスター指定 2026-12-06）。 */
data class HapticSettings(
    val enabled: Boolean = true,
    /** 切った種類（既定は空 = すべて鳴らす。種類が増えても既定でオンになるよう、オフの側を持つ）。 */
    val off: Set<HapticKind> = emptySet(),
) {
    fun allows(kind: HapticKind): Boolean = enabled && kind !in off
}

/** バーチャルオフィスの昼・夜（spec 009）。自動はアプリの外観に合わせる。 */
/**
 * オフィスの光。自動は端末の今の時刻で朝・昼・夕方・夜と移り変わり、DAY（朝）・NIGHT（夜）はその時刻の見た目に決める
 * （マスター指定 2026-12-10。名前は保存に使うので変えない。DAY は前の「昼」）。
 */
enum class OfficeTheme { AUTO, DAY, NIGHT }

/** バーチャルオフィスの設定（spec 009。設定 → エージェント → バーチャルオフィス）。 */
data class OfficeSettings(
    val enabled: Boolean = false,
    val theme: OfficeTheme = OfficeTheme.AUTO,
    /** エージェントごとに選んだキャラクター（0 始まり）。選んでいなければ id から決める。 */
    val avatars: Map<String, Int> = emptyMap(),
)

data class UiSelection(
    val selectedAgentId: String? = null,
    val selectedSessionKeyByAgent: Map<String, String> = emptyMap(),
)

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** 端末の設定（アプリが正本）。秘密情報は置かない（それは SecretStore）。 */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore
    private val json = Json { ignoreUnknownKeys = true }

    val theme: Flow<ThemeSettings> = store.data.map { p ->
        ThemeSettings(
            appearance = p[APPEARANCE].toEnum(Appearance.SYSTEM),
            theme = p[THEME].toEnum(AppTheme.OPENCLAW),
            customSeedArgb = p[CUSTOM_SEED],
            font = p[FONT].toEnum(AppFont.LINE_SEED_JP),
            // 0.5 刻みは半 sp の整数で持つ。以前の整数 sp の値があればそれを使う
            fontSizeSp = ThemeSettings.snapFontSize(
                p[FONT_SIZE_HALF]?.let { it / 2f } ?: p[FONT_SIZE]?.toFloat() ?: ThemeSettings.DEFAULT_FONT_SIZE_SP,
            ),
            surfaceStyle = p[SURFACE_STYLE].toEnum(SurfaceStyle.GLASS),
            glassRefraction = (p[GLASS_REFRACTION] ?: ThemeSettings.DEFAULT_GLASS_REFRACTION).coerceIn(ThemeSettings.MIN_LEVEL, ThemeSettings.MAX_LEVEL),
            blurStrength = (p[BLUR_STRENGTH] ?: ThemeSettings.DEFAULT_BLUR_STRENGTH).coerceIn(ThemeSettings.MIN_LEVEL, ThemeSettings.MAX_LEVEL),
        )
    }.distinctUntilChanged()

    /** 即時通知の送り手の URL（spec 011。null なら Gateway の URL から決める。自分用ビルドだけが使う）。 */
    val pushSenderUrl: Flow<String?> = store.data.map { it[PUSH_SENDER_URL] }.distinctUntilChanged()

    suspend fun setPushSenderUrl(v: String?) {
        store.edit {
            if (v.isNullOrBlank()) it.remove(PUSH_SENDER_URL) else it[PUSH_SENDER_URL] = v.trim()
        }
    }

    val notifications: Flow<NotificationSettings> = store.data.map { p ->
        NotificationSettings(
            enabled = p[NOTIFICATIONS_ENABLED] ?: true,
            backgroundConnection = p[BACKGROUND_CONNECTION] ?: false,
            notifyReplies = p[NOTIFY_REPLIES] ?: true,
            notifyApprovals = p[NOTIFY_APPROVALS] ?: true,
            // まだ 1 つにまとめる前の保存なら、応答か失敗のどちらかがオンだったらオン（既定は 応答オフ・失敗オン）
            notifyAutomation = p[NOTIFY_AUTOMATION]
                ?: ((p[LEGACY_NOTIFY_AUTOMATION_REPLIES] ?: false) || (p[LEGACY_NOTIFY_AUTOMATION_FAILURES] ?: true)),
        )
    }.distinctUntilChanged()

    val selection: Flow<UiSelection> = store.data.map { p ->
        UiSelection(
            selectedAgentId = p[SELECTED_AGENT],
            selectedSessionKeyByAgent = p[SELECTED_SESSIONS]?.let {
                runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull()
            } ?: emptyMap(),
        )
    }.distinctUntilChanged()

    suspend fun setAppearance(v: Appearance) = store.edit { it[APPEARANCE] = v.name }
    suspend fun setFont(v: AppFont) = store.edit { it[FONT] = v.name }
    suspend fun setFontSize(v: Float) = store.edit {
        it[FONT_SIZE_HALF] = kotlin.math.round(ThemeSettings.snapFontSize(v) * 2).toInt()
        it.remove(FONT_SIZE)
    }
    suspend fun setTheme(v: AppTheme) = store.edit { it[THEME] = v.name }
    suspend fun setCustomSeed(argb: Int) = store.edit {
        it[CUSTOM_SEED] = argb
        it[THEME] = AppTheme.CUSTOM.name
    }
    suspend fun setSurfaceStyle(v: SurfaceStyle) = store.edit { it[SURFACE_STYLE] = v.name }
    suspend fun setGlassRefraction(v: Int) = store.edit { it[GLASS_REFRACTION] = v.coerceIn(ThemeSettings.MIN_LEVEL, ThemeSettings.MAX_LEVEL) }
    suspend fun setBlurStrength(v: Int) = store.edit { it[BLUR_STRENGTH] = v.coerceIn(ThemeSettings.MIN_LEVEL, ThemeSettings.MAX_LEVEL) }

    suspend fun setBackgroundConnection(v: Boolean) = store.edit { it[BACKGROUND_CONNECTION] = v }
    suspend fun setNotifyReplies(v: Boolean) = store.edit { it[NOTIFY_REPLIES] = v }
    suspend fun setNotifyApprovals(v: Boolean) = store.edit { it[NOTIFY_APPROVALS] = v }

    suspend fun setNotifications(v: NotificationSettings) = store.edit {
        it[NOTIFICATIONS_ENABLED] = v.enabled
        it[BACKGROUND_CONNECTION] = v.backgroundConnection
        it[NOTIFY_REPLIES] = v.notifyReplies
        it[NOTIFY_APPROVALS] = v.notifyApprovals
        it[NOTIFY_AUTOMATION] = v.notifyAutomation
        it.remove(LEGACY_NOTIFY_AUTOMATION_REPLIES)
        it.remove(LEGACY_NOTIFY_AUTOMATION_FAILURES)
    }

    suspend fun selectAgent(agentId: String) = store.edit { it[SELECTED_AGENT] = agentId }
    /** サイドパネルに出すエージェントの並びと表示（設定 → エージェント）。 */
    val agentLayout: Flow<AgentLayout> = store.data.map { p ->
        p[AGENT_LAYOUT]?.let { runCatching { json.decodeFromString<AgentLayout>(it) }.getOrNull() } ?: AgentLayout()
    }.distinctUntilChanged()

    /** セッション履歴の並べ方（エージェントごと。マスター指定 2026-11-23）。無ければ更新順。 */
    val sessionGrouping: Flow<Map<String, SessionGrouping>> = store.data.map { p ->
        p[SESSION_GROUPING_BY_AGENT]?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
            .mapNotNull { (agent, v) -> runCatching { SessionGrouping.valueOf(v) }.getOrNull()?.let { agent to it } }.toMap()
    }.distinctUntilChanged()

    suspend fun setSessionGrouping(agentId: String, v: SessionGrouping) = store.edit { p ->
        val current = p[SESSION_GROUPING_BY_AGENT]?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        p[SESSION_GROUPING_BY_AGENT] = json.encodeToString(current + (agentId to v.name))
    }

    /** 自動化の一覧の並び替え（マスター指定 2026-12-08）。 */
    val automationSort: Flow<AutomationSort> = store.data.map { p ->
        p[AUTOMATION_SORT]?.let { runCatching { json.decodeFromString<AutomationSort>(it) }.getOrNull() } ?: AutomationSort()
    }.distinctUntilChanged()

    suspend fun updateAutomationSort(change: (AutomationSort) -> AutomationSort) = store.edit { p ->
        val current = p[AUTOMATION_SORT]?.let { runCatching { json.decodeFromString<AutomationSort>(it) }.getOrNull() } ?: AutomationSort()
        p[AUTOMATION_SORT] = json.encodeToString(change(current))
    }

    /** コードを折り返すか（spec 005 FR-053。既定は折り返さない）。 */
    val codeWrap: Flow<Boolean> = store.data.map { it[CODE_WRAP] ?: false }.distinctUntilChanged()

    suspend fun setCodeWrap(v: Boolean) = store.edit { it[CODE_WRAP] = v }

    /** エディターで折り返すか（spec 008 research R7）。コードは既定でオフ、文章（md・txt・未知）は既定でオン。 */
    fun editorWrap(prose: Boolean): Flow<Boolean> =
        store.data.map { if (prose) it[EDITOR_WRAP_PROSE] ?: true else it[EDITOR_WRAP_CODE] ?: false }.distinctUntilChanged()

    suspend fun setEditorWrap(prose: Boolean, v: Boolean) = store.edit { it[if (prose) EDITOR_WRAP_PROSE else EDITOR_WRAP_CODE] = v }

    /** エディターで選び直した言語（対象の鍵 → 言語の名前。空文字は「色分けなし」）。 */
    val editorLanguages: Flow<Map<String, String>> = store.data.map { p ->
        p[EDITOR_LANGUAGES]?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
    }.distinctUntilChanged()

    /** 言語を覚える（null で忘れる）。[EDITOR_LANGUAGES_MAX] 件を超えたら古いものから消す。 */
    suspend fun setEditorLanguage(key: String, language: String?) = store.edit { p ->
        val current = p[EDITOR_LANGUAGES]?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()
        val next = LinkedHashMap(current).apply {
            remove(key)
            if (language != null) put(key, language)
            while (size > EDITOR_LANGUAGES_MAX) remove(keys.first())
        }
        p[EDITOR_LANGUAGES] = json.encodeToString<Map<String, String>>(next)
    }

    /**
     * セッションのシートで使用枠を出さないプロバイダ（設定の「機能」。マスター指定 2026-12-01）。既定はすべて出す。
     * 出さないプロバイダは CLI も起動しない。
     */
    val hiddenUsageProviders: Flow<Set<UsageProvider>> = store.data.map { p ->
        p[HIDDEN_USAGE_PROVIDERS].orEmpty().mapNotNull { name -> UsageProvider.entries.firstOrNull { it.name == name } }.toSet()
    }.distinctUntilChanged()

    suspend fun setUsageProviderShown(provider: UsageProvider, shown: Boolean) = store.edit { p ->
        val current = p[HIDDEN_USAGE_PROVIDERS].orEmpty()
        p[HIDDEN_USAGE_PROVIDERS] = if (shown) current - provider.name else current + provider.name
    }

    /**
     * 前に読んだプロバイダの使用枠（JSON）。起動してすぐ前の値で描き、読み直したら差分を動かして見せる（マスター指定 2026-12-11）。
     * 使用量の割合と枠の名前だけで、秘密は含まない。
     */
    fun lastProviderUsage(endpoint: String): Flow<String?> = store.data.map { it[providerUsageKey(endpoint)] }

    suspend fun setLastProviderUsage(endpoint: String, json: String?) = store.edit { prefs ->
        // 旧形式は接続先が不明なので、別の Gateway の値として復元しない。
        prefs.remove(LAST_PROVIDER_USAGE)
        prefs.saveProviderUsage(endpoint, json)
    }

    /** 触感フィードバック（設定 → 機能）。 */
    val haptics: Flow<HapticSettings> = store.data.map { p ->
        HapticSettings(
            enabled = p[HAPTICS_ENABLED] ?: true,
            off = p[HAPTICS_OFF].orEmpty().mapNotNull { name -> HapticKind.entries.firstOrNull { it.name == name } }.toSet(),
        )
    }.distinctUntilChanged()

    suspend fun setHapticsEnabled(v: Boolean) = store.edit { it[HAPTICS_ENABLED] = v }

    suspend fun setHapticKind(kind: HapticKind, on: Boolean) = store.edit { p ->
        val current = p[HAPTICS_OFF].orEmpty()
        p[HAPTICS_OFF] = if (on) current - kind.name else current + kind.name
    }

    /** バーチャルオフィス（実験機能。spec 009）。既定はオフ（電池を使うため）。 */
    val virtualOffice: Flow<Boolean> = store.data.map { it[VIRTUAL_OFFICE] ?: false }.distinctUntilChanged()

    suspend fun setVirtualOffice(v: Boolean) = store.edit { it[VIRTUAL_OFFICE] = v }

    val office: Flow<OfficeSettings> = store.data.map { p ->
        OfficeSettings(
            enabled = p[VIRTUAL_OFFICE] ?: false,
            theme = p[OFFICE_THEME].toEnum(OfficeTheme.AUTO),
            avatars = p[OFFICE_AVATARS]?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty(),
        )
    }.distinctUntilChanged()

    suspend fun setOfficeTheme(v: OfficeTheme) = store.edit { it[OFFICE_THEME] = v.name }

    suspend fun setOfficeAvatar(agentId: String, preset: Int) = store.edit { p ->
        val current = p[OFFICE_AVATARS]?.let { runCatching { json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()
        p[OFFICE_AVATARS] = json.encodeToString(current + (agentId to preset))
    }

    /** キャラクターの選択をまるごと差し替える（Gateway と共有しているとき、Gateway の値を写す）。 */
    suspend fun replaceOfficeAvatars(avatars: Map<String, Int>) = store.edit { p ->
        p[OFFICE_AVATARS] = json.encodeToString(avatars)
    }

    /** Claws Office と共有する設定の置き場（[jp.miyavi.android.sumahoclaw.core.data.ClawsOfficeSync] が使う）。 */
    val clawsOfficeStore = object : jp.miyavi.android.sumahoclaw.core.data.ClawsOfficeStore {
        override val avatars = office.map { it.avatars }.distinctUntilChanged()
        override suspend fun setAvatar(agentId: String, preset: Int) { setOfficeAvatar(agentId, preset) }
        override suspend fun replaceAvatars(avatars: Map<String, Int>) { replaceOfficeAvatars(avatars) }
        override val layout get() = agentLayout
        override suspend fun setLayout(layout: AgentLayout) { setAgentLayout(layout) }
    }

    suspend fun setAgentLayout(layout: AgentLayout) = store.edit { it[AGENT_LAYOUT] = json.encodeToString(layout) }

    /** ランチャーのショートカットの枠（spec 007 R7）。読めなければ空。 */
    val shortcuts: Flow<ShortcutSettings> = store.data.map { p ->
        p[SHORTCUTS]?.let { runCatching { json.decodeFromString<ShortcutSettings>(it) }.getOrNull() } ?: ShortcutSettings()
    }.distinctUntilChanged()

    /** 枠を書き換える（読んで書くあいだに別の書き込みが割り込まないよう、DataStore の 1 回の編集で行う）。 */
    suspend fun updateShortcuts(transform: (ShortcutSettings) -> ShortcutSettings) = store.edit { p ->
        val current = p[SHORTCUTS]?.let { runCatching { json.decodeFromString<ShortcutSettings>(it) }.getOrNull() } ?: ShortcutSettings()
        val next = transform(current)
        if (next != current) p[SHORTCUTS] = json.encodeToString(next)
    }

    /**
     * 考え中のひとりごと（設定 → エージェント）。null なら既定（言語ごとの訳の一覧）。
     * 保存した一覧は、どの言語でもそのまま使う。
     */
    val thinkingPhrases: Flow<List<String>?> = store.data.map { p ->
        p[THINKING_PHRASES]?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }?.takeIf { it.isNotEmpty() }
    }.distinctUntilChanged()

    /** 一覧を保存する。null か空なら既定に戻す。 */
    suspend fun setThinkingPhrases(phrases: List<String>?) = store.edit { p ->
        if (phrases.isNullOrEmpty()) p.remove(THINKING_PHRASES) else p[THINKING_PHRASES] = json.encodeToString(phrases)
    }

    suspend fun selectSession(agentId: String, sessionKey: String?) = store.edit { p ->
        val current = p[SELECTED_SESSIONS]?.let {
            runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull()
        } ?: emptyMap()
        val next = if (sessionKey == null) current - agentId else current + (agentId to sessionKey)
        p[SELECTED_SESSIONS] = json.encodeToString(next)
        p[SELECTED_AGENT] = agentId
    }

    private companion object {
        val APPEARANCE = stringPreferencesKey("appearance")
        val PUSH_SENDER_URL = stringPreferencesKey("push_sender_url")
        val THEME = stringPreferencesKey("theme")
        val FONT = stringPreferencesKey("font")
        /** 以前の整数 sp（読むだけ。書くときに消す）。 */
        val FONT_SIZE = intPreferencesKey("font_size_sp")
        /** 文字の大きさ（半 sp の整数。0.5 刻み）。 */
        val FONT_SIZE_HALF = intPreferencesKey("font_size_half_sp")
        val CUSTOM_SEED = intPreferencesKey("custom_seed")
        val SURFACE_STYLE = stringPreferencesKey("surface_style")
        val GLASS_REFRACTION = intPreferencesKey("glass_refraction")
        val BLUR_STRENGTH = intPreferencesKey("blur_strength")
        val BACKGROUND_CONNECTION = booleanPreferencesKey("background_connection")
        val NOTIFY_REPLIES = booleanPreferencesKey("notify_replies")
        val NOTIFY_APPROVALS = booleanPreferencesKey("notify_approvals")
        val NOTIFY_AUTOMATION = booleanPreferencesKey("notify_automation")
        /** 応答と失敗を別々に選んでいたころの保存（2026-12-10 まで）。読むのは移すときだけ。 */
        val LEGACY_NOTIFY_AUTOMATION_FAILURES = booleanPreferencesKey("notify_automation_failures")
        val LEGACY_NOTIFY_AUTOMATION_REPLIES = booleanPreferencesKey("notify_automation_replies")
        val SELECTED_AGENT = stringPreferencesKey("selected_agent")
        val SELECTED_SESSIONS = stringPreferencesKey("selected_sessions")
        val AGENT_LAYOUT = stringPreferencesKey("agent_layout")
        val SESSION_GROUPING_BY_AGENT = stringPreferencesKey("session_grouping_by_agent")
        val AUTOMATION_SORT = stringPreferencesKey("automation_sort")
        val CODE_WRAP = booleanPreferencesKey("code_wrap")
        val EDITOR_WRAP_CODE = booleanPreferencesKey("editor_wrap_code")
        val EDITOR_WRAP_PROSE = booleanPreferencesKey("editor_wrap_prose")
        val EDITOR_LANGUAGES = stringPreferencesKey("editor_languages")
        const val EDITOR_LANGUAGES_MAX = 200
        val SHORTCUTS = stringPreferencesKey("shortcuts")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val THINKING_PHRASES = stringPreferencesKey("thinking_phrases")
        val VIRTUAL_OFFICE = booleanPreferencesKey("virtual_office")
        val HIDDEN_USAGE_PROVIDERS = stringSetPreferencesKey("hidden_usage_providers")
        val LAST_PROVIDER_USAGE = stringPreferencesKey("last_provider_usage")
        val OFFICE_THEME = stringPreferencesKey("office_theme")
        val OFFICE_AVATARS = stringPreferencesKey("office_avatars")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val HAPTICS_OFF = stringSetPreferencesKey("haptics_off")
    }
}

private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
    this?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

/** 使用枠の表示を設定で切り替えられるプロバイダ（設定の並びの順）。 */
enum class UsageProvider { CHATGPT, CLAUDE, ANTIGRAVITY }

internal fun providerUsageKey(endpoint: String) =
    stringPreferencesKey("last_provider_usage_${jp.miyavi.android.sumahoclaw.core.data.cacheKeyDigest(endpoint)}")

internal fun MutablePreferences.saveProviderUsage(endpoint: String, json: String?) {
    val key = providerUsageKey(endpoint)
    if (json == null) remove(key) else this[key] = json
}
