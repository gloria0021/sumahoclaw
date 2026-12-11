package jp.miyavi.android.sumahoclaw.feature.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import jp.miyavi.android.sumahoclaw.core.data.Agent
import jp.miyavi.android.sumahoclaw.core.data.AgentConfig
import jp.miyavi.android.sumahoclaw.core.data.AgentConfigSource
import jp.miyavi.android.sumahoclaw.core.data.AgentFileEntry
import jp.miyavi.android.sumahoclaw.core.data.SkillSource
import jp.miyavi.android.sumahoclaw.core.data.SkillState
import jp.miyavi.android.sumahoclaw.core.data.SkillStatus
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayRpcException
import jp.miyavi.android.sumahoclaw.feature.files.MarkdownBlock
import jp.miyavi.android.sumahoclaw.feature.files.markdownBlocks
import jp.miyavi.android.sumahoclaw.feature.files.runCatchingNonCancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 読み込みの状態。[unsupported] は Gateway がその手段を持たない（spec 004 FR-041）。 */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Loaded<T>(val value: T) : Load<T>
    data class Failed(val unsupported: Boolean) : Load<Nothing>
}

/** スキルの詳細のシート（SKILL.md の解析は一度だけ）。 */
sealed interface SkillDetail {
    val skill: SkillStatus
    data class Loading(override val skill: SkillStatus) : SkillDetail
    data class Ready(override val skill: SkillStatus, val blocks: List<MarkdownBlock>) : SkillDetail
    data class Failed(override val skill: SkillStatus) : SkillDetail
}

data class AgentSettingsUiState(
    val agentId: String,
    /** エージェントの一覧に見つからなければ null（読み込み中も null）。 */
    val agent: Agent? = null,
    val agentsLoading: Boolean = true,
    /** openclaw.json のエージェントの定義（概要。FR-010）。見つからなければ Loaded(null)。 */
    val config: Load<AgentConfig?> = Load.Loading,
    val files: Load<List<AgentFileEntry>> = Load.Loading,
    val skills: Load<List<SkillStatus>> = Load.Loading,
    /** 切り替え中のスキルの、先に見せている値（FR-033）。 */
    val pendingToggles: Map<String, Boolean> = emptyMap(),
    val skillDetail: SkillDetail? = null,
    /** 名前と絵文字を保存中（FR-013）。 */
    val identitySaving: Boolean = false,
    /** 保存した名前と絵文字。エージェントの一覧が追いつくまで [agent] に重ねて先に見せる。 */
    val pendingIdentity: PendingIdentity? = null,
    /** 選べるモデル（シートを開くときに読む）。 */
    val modelCatalog: Load<jp.miyavi.android.sumahoclaw.core.data.ModelCatalog?>? = null,
    /** 既定のモデル・思考を保存中。 */
    val configSaving: Boolean = false,
    /**
     * 保存中の値（先に見せる。マスター指定 2026-11-26: モバイル回線では反映が遅く、切り替わったか分からなかった）。
     * 定義を読み直して本物の値がそろったら外す。失敗したら外して元の値に戻す。
     */
    val pendingConfig: PendingConfig? = null,
    /** 保存できた項目と、その回数（セルの印を一瞬チェックにする合図）。 */
    val configSaved: Pair<ConfigField, Int>? = null,
) {
    /** 見せる有効・無効（切り替え中は先に見せる値）。 */
    fun enabled(skill: SkillStatus): Boolean = pendingToggles[skill.skillKey] ?: skill.enabled

    val fileCount: Int? get() = (files as? Load.Loaded)?.value?.count { !it.missing }
    val skillCounts: Pair<Int, Int>? get() = (skills as? Load.Loaded)?.value?.let { list -> list.count { it.state == SkillState.ENABLED } to list.size }
}

/** 概要で変えられる既定の項目。 */
enum class ConfigField { MODEL, THINKING }

/** 保存中の値。[value] が null なら全体の既定に戻す。 */
data class PendingConfig(val field: ConfigField, val value: String?)

/** 保存した名前と絵文字（空の絵文字は「無し」）。 */
data class PendingIdentity(val name: String, val emoji: String) {
    fun appliedTo(agent: Agent): Agent = agent.copy(name = name, emoji = emoji.ifEmpty { null })
    fun matches(agent: Agent): Boolean = agent.name == name && agent.emoji.orEmpty() == emoji
}

sealed interface AgentSettingsEvent {
    data class Toggled(val skill: SkillStatus, val enabled: Boolean) : AgentSettingsEvent
    data class ToggleFailed(val message: String?) : AgentSettingsEvent
    data object IdentitySaved : AgentSettingsEvent
    data class IdentityFailed(val message: String?) : AgentSettingsEvent
    data object ConfigSaved : AgentSettingsEvent
    /** 保存できなかった。[retry] で同じ値をもう一度保存する。 */
    data class ConfigFailed(val message: String?, val retry: PendingConfig) : AgentSettingsEvent
}

/** エージェントのファイルの一覧（ViewModel のテストで偽物に差し替える）。 */
fun interface AgentFilesLoader {
    suspend fun load(agentId: String): List<AgentFileEntry>
}

/**
 * エージェントの設定（spec 004 US1〜US3）。概要・ファイルの一覧・スキル。
 * エージェントは既存の `agents.list` の流れから取り、新しい呼び出しを増やさない（research R7）。
 */
class AgentSettingsViewModel(
    private val agentId: String,
    agents: kotlinx.coroutines.flow.Flow<Pair<List<Agent>, Boolean>>,
    private val files: AgentFilesLoader,
    private val skills: SkillSource,
    private val configs: AgentConfigSource,
    /** Gateway がその手段を持っているか（hello の methods。空なら持っているとみなす）。 */
    private val supports: (String) -> Boolean,
    /**
     * 名前を変えたあとに、エージェントの一覧（サイドパネル・会話の表示）を読み直す。
     * 普段は `config.changed` で一覧の側が自分で取り直すので、それが届かないときだけ呼ぶ。
     */
    private val refreshAgents: suspend () -> Unit = {},
    /** `config.changed` を受け取った回数（増えたら Gateway の設定が入れ替わっている）。 */
    private val configRevision: StateFlow<Long> = MutableStateFlow(0L),
    /** 保存のあと `config.changed` を待つ長さ。届かなければ自分で読み直す。 */
    private val configEventWaitMs: Long = CONFIG_EVENT_WAIT_MS,
    /** 先に見せた値を、Gateway の状態が追いつくまで残す長さの上限。 */
    private val confirmTimeoutMs: Long = CONFIRM_TIMEOUT_MS,
) : ViewModel() {
    /** 名前と絵文字を変えられるか（Gateway に `agents.update` がある）。 */
    val canEditIdentity: Boolean get() = supports("agents.update")

    /** 既定のモデルを変えられるか（`agents.update` と `models.list`）。 */
    val canEditModel: Boolean get() = supports("agents.update") && supports("models.list")

    /** 思考の既定を変えられるか（`config.patch`）。 */
    val canEditThinking: Boolean get() = supports("config.patch")

    private val _state = MutableStateFlow(AgentSettingsUiState(agentId))
    val state: StateFlow<AgentSettingsUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<AgentSettingsEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AgentSettingsEvent> = _events.asSharedFlow()

    private var configJob: Job? = null
    private var filesJob: Job? = null
    private var skillsJob: Job? = null
    private var detailJob: Job? = null

    /** 一覧から取ったこのエージェント（先に見せている名前を重ねる前）。 */
    private var rosterAgent: Agent? = null

    init {
        viewModelScope.launch {
            agents.collectLatest { (list, loading) ->
                val found = list.firstOrNull { a -> a.id == agentId }
                rosterAgent = found
                _state.update { s ->
                    // 一覧が保存した名前に追いついたら、先に見せていた値を外す
                    val pending = s.pendingIdentity?.takeUnless { p -> found != null && p.matches(found) }
                    s.copy(agent = found?.let { pending?.appliedTo(it) ?: it }, pendingIdentity = pending, agentsLoading = loading)
                }
            }
        }
        // Gateway の設定が入れ替わったら（この端末からの保存も、ほかからの変更も）、表示を崩さず読み直す。
        // 続けて届いた合図は短い間まとめて 1 回にする（保存を続けたときや、ほかのエージェントの変更が重なったときに、読み直しを重ねない）
        viewModelScope.launch {
            @OptIn(kotlinx.coroutines.FlowPreview::class)
            configRevision.drop(1).debounce(CONFIG_EVENT_DEBOUNCE_MS).collect { refresh() }
        }
        loadConfig(quiet = false)
        loadFiles(quiet = false)
        loadSkills(quiet = false)
    }

    /** 画面に戻ってきたとき（ファイルを直したあと）に、表示を崩さず読み直す。 */
    fun refresh() {
        loadConfig(quiet = true)
        loadFiles(quiet = true)
        loadSkills(quiet = true)
    }

    fun retryConfig() = loadConfig(quiet = false)
    fun retryFiles() = loadFiles(quiet = false)

    private fun loadConfig(quiet: Boolean) {
        if (!supports("config.get")) {
            _state.update { it.copy(config = Load.Failed(unsupported = true)) }
            return
        }
        configJob?.cancel()
        if (!quiet || _state.value.config !is Load.Loaded) _state.update { it.copy(config = Load.Loading) }
        configJob = viewModelScope.launch {
            val result = load { configs.load(agentId) }
            _state.update { s -> if (quiet && result is Load.Failed && s.config is Load.Loaded) s else s.copy(config = result) }
        }
    }
    fun retrySkills() = loadSkills(quiet = false)

    private fun loadFiles(quiet: Boolean) {
        if (!supports("agents.files.list")) {
            _state.update { it.copy(files = Load.Failed(unsupported = true)) }
            return
        }
        filesJob?.cancel()
        if (!quiet || _state.value.files !is Load.Loaded) _state.update { it.copy(files = Load.Loading) }
        filesJob = viewModelScope.launch {
            val result = load { files.load(agentId) }
            _state.update { s -> if (quiet && result is Load.Failed && s.files is Load.Loaded) s else s.copy(files = result) }
        }
    }

    private fun loadSkills(quiet: Boolean) {
        if (!supports("skills.status")) {
            _state.update { it.copy(skills = Load.Failed(unsupported = true)) }
            return
        }
        skillsJob?.cancel()
        if (!quiet || _state.value.skills !is Load.Loaded) _state.update { it.copy(skills = Load.Loading) }
        skillsJob = viewModelScope.launch {
            val result = load { skills.status(agentId) }
            _state.update { s ->
                if (quiet && result is Load.Failed && s.skills is Load.Loaded) s
                else s.copy(skills = result, pendingToggles = s.pendingToggles.unconfirmed(result))
            }
        }
    }

    /**
     * 有効・無効の切り替え（FR-033）。見た目を先に変え、失敗したら戻して理由を出す。成功したら読み直して状態をそろえる。
     * Gateway は設定を書いた時点で成功を返し、動いている設定への反映は少し遅れる。そのため読み直した状態がまだ古ければ、
     * 先に見せた値を残して `config.changed` の読み直しを待つ（スイッチが一度戻って見えないように）。
     * [announce] が false なら（「元に戻す」から）Snackbar を出さない。
     */
    fun setEnabled(skill: SkillStatus, enabled: Boolean, announce: Boolean = true) {
        if (!supports("skills.update")) {
            _events.tryEmit(AgentSettingsEvent.ToggleFailed(null))
            return
        }
        _state.update { it.copy(pendingToggles = it.pendingToggles + (skill.skillKey to enabled)) }
        viewModelScope.launch {
            val error = try {
                skills.setEnabled(skill.skillKey, enabled)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            if (error == null) {
                val refreshed = runCatchingNonCancel { skills.status(agentId) }
                _state.update { s ->
                    val loaded = refreshed?.let { Load.Loaded(it) } ?: s.skills.withEnabled(skill.skillKey, enabled)
                    s.copy(skills = loaded, pendingToggles = s.pendingToggles.unconfirmed(loaded))
                }
                if (announce) _events.tryEmit(AgentSettingsEvent.Toggled(skill, enabled))
                if (_state.value.pendingToggles[skill.skillKey] == enabled) settleToggle(skill.skillKey, enabled)
            } else {
                _state.update { it.copy(pendingToggles = it.pendingToggles - skill.skillKey) }
                _events.tryEmit(AgentSettingsEvent.ToggleFailed((error as? GatewayRpcException)?.error?.message))
            }
        }
    }

    /**
     * 先に見せた切り替えを、Gateway の状態が追いつくまで待つ。追いつかないまま [confirmTimeoutMs] たったら
     * もう一度読み、その結果を正として先に見せた値を外す（許可の一覧などで切り替わらないスキルもある）。
     */
    private suspend fun settleToggle(key: String, enabled: Boolean) {
        val settled = withTimeoutOrNull(confirmTimeoutMs) { _state.first { it.pendingToggles[key] != enabled } }
        if (settled != null) return
        val refreshed = runCatchingNonCancel { skills.status(agentId) }
        _state.update { s ->
            if (s.pendingToggles[key] != enabled) return@update s
            s.copy(skills = refreshed?.let { Load.Loaded(it) } ?: s.skills, pendingToggles = s.pendingToggles - key)
        }
    }

    /**
     * 保存のあと、エージェントの一覧を新しくする。`config.changed` が届けば一覧の側が自分で取り直し、この画面も
     * 読み直すので何もしない（一覧は顔の画像込みで数 MB あるので 2 度取らない）。届かなければ自分で読み直す。
     * [since] は保存を送る前の [configRevision]（応答より先に届いた分も数える）。
     */
    private suspend fun awaitConfigApplied(since: Long, reloadConfig: Boolean) {
        val arrived = withTimeoutOrNull(configEventWaitMs) { configRevision.first { it > since } } != null
        if (arrived) return
        runCatchingNonCancel { refreshAgents() }
        if (reloadConfig) loadConfig(quiet = true)
        loadFiles(quiet = true)
    }

    /**
     * 名前と絵文字を保存する。成功したら新しい名前を先に見せ、一覧が追いついたら外す。
     * 一覧と定義・ファイル（IDENTITY.md も書き直される）は `config.changed` で読み直す。
     */
    fun saveIdentity(name: String, emoji: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || _state.value.identitySaving) return
        _state.update { it.copy(identitySaving = true) }
        val since = configRevision.value
        viewModelScope.launch {
            val error = try {
                configs.updateIdentity(agentId, trimmed, emoji.trim())
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            if (error == null) {
                val pending = PendingIdentity(trimmed, emoji.trim())
                _state.update { s ->
                    val roster = rosterAgent
                    val shown = roster?.takeUnless { pending.matches(it) }?.let(pending::appliedTo) ?: roster
                    s.copy(identitySaving = false, agent = shown, pendingIdentity = pending.takeUnless { roster == null || pending.matches(roster) })
                }
                _events.tryEmit(AgentSettingsEvent.IdentitySaved)
                awaitConfigApplied(since, reloadConfig = true)
                // 一覧が追いつかないまま（Gateway が名前を整えた・取り直しに失敗した）なら、一覧の値に戻す
                if (withTimeoutOrNull(confirmTimeoutMs) { _state.first { it.pendingIdentity != pending } } == null) {
                    _state.update { s -> if (s.pendingIdentity == pending) s.copy(agent = rosterAgent, pendingIdentity = null) else s }
                }
            } else {
                _state.update { it.copy(identitySaving = false) }
                _events.tryEmit(AgentSettingsEvent.IdentityFailed((error as? GatewayRpcException)?.error?.message))
            }
        }
    }

    /** 選べるモデルを読む（まだ読んでいなければ）。 */
    fun loadModelCatalog() {
        if (_state.value.modelCatalog is Load.Loaded || _state.value.modelCatalog == Load.Loading) return
        _state.update { it.copy(modelCatalog = Load.Loading) }
        viewModelScope.launch {
            val result = load { configs.modelCatalog(agentId) }
            _state.update { it.copy(modelCatalog = result) }
        }
    }

    /** 既定のモデルを変える（null なら全体の既定に戻す）。 */
    fun saveModel(model: String?) = save(PendingConfig(ConfigField.MODEL, model))

    /** 思考の既定を変える（null なら全体の既定に戻す）。読んだときの設定の版を添える。 */
    fun saveThinking(level: String?) = save(PendingConfig(ConfigField.THINKING, level))

    /** 失敗した保存をやり直す（Snackbar の「再試行」）。 */
    fun save(pending: PendingConfig) = saveConfig(pending) {
        when (pending.field) {
            ConfigField.MODEL -> configs.setModel(agentId, pending.value)
            ConfigField.THINKING -> configs.setThinking(agentId, pending.value, (_state.value.config as? Load.Loaded)?.value?.baseHash)
        }
    }

    /**
     * 選んだ値を先に見せて保存し、定義とエージェントの一覧を読み直す。読み直した値がそろってから先に見せた値を外す
     * （外した瞬間に古い値が一瞬出ないように）。失敗も読み直して、他で変わった内容をそろえる。保存中は、そのセルを押せない。
     */
    private fun saveConfig(pending: PendingConfig, block: suspend () -> Unit) {
        if (_state.value.configSaving) return
        _state.update { it.copy(configSaving = true, pendingConfig = pending) }
        val since = configRevision.value
        viewModelScope.launch {
            val error = try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e
            }
            configJob?.cancel()
            val reloaded = if (supports("config.get")) load { configs.load(agentId) } else null
            _state.update { s ->
                val config = if (reloaded == null || reloaded is Load.Failed && s.config is Load.Loaded) s.config else reloaded
                s.copy(
                    config = config,
                    configSaving = false,
                    pendingConfig = null,
                    configSaved = if (error == null) pending.field to ((s.configSaved?.second ?: 0) + 1) else s.configSaved,
                )
            }
            // 成功はセルの印で伝える（Snackbar は出さない）。失敗だけ知らせ、やり直せるようにする
            if (error != null) _events.tryEmit(AgentSettingsEvent.ConfigFailed((error as? GatewayRpcException)?.error?.message, pending))
            // 失敗したときも、ほかで変わった内容をそろえるために一覧を新しくする
            if (error == null) awaitConfigApplied(since, reloadConfig = false) else runCatchingNonCancel { refreshAgents() }
        }
    }

    /** 「元に戻す」。 */
    fun undo(skill: SkillStatus, enabled: Boolean) = setEnabled(skill, !enabled, announce = false)

    /** スキルの詳細を開く（SKILL.md を読み、Markdown を一度だけ解析する）。 */
    fun openSkill(skill: SkillStatus) {
        detailJob?.cancel()
        val path = skill.filePath
        if (path == null || !supports("skills.files.get")) {
            _state.update { it.copy(skillDetail = SkillDetail.Failed(skill)) }
            return
        }
        _state.update { it.copy(skillDetail = SkillDetail.Loading(skill)) }
        detailJob = viewModelScope.launch {
            val text = runCatchingNonCancel { skills.readSkillFile(agentId, path) }
            val detail = if (text == null) SkillDetail.Failed(skill)
            else SkillDetail.Ready(skill, withContext(Dispatchers.Default) { markdownBlocks(text) })
            _state.update { if (it.skillDetail?.skill?.skillKey == skill.skillKey) it.copy(skillDetail = detail) else it }
        }
    }

    fun closeSkill() {
        detailJob?.cancel()
        _state.update { it.copy(skillDetail = null) }
    }

    private suspend fun <T> load(block: suspend () -> T): Load<T> = try {
        Load.Loaded(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: GatewayRpcException) {
        Load.Failed(unsupported = e.error.message.contains("unknown method", ignoreCase = true))
    } catch (_: Exception) {
        Load.Failed(unsupported = false)
    }

    /** 先に見せている切り替えのうち、読んだ状態がまだ追いついていないものだけを残す。 */
    private fun Map<String, Boolean>.unconfirmed(loaded: Load<List<SkillStatus>>): Map<String, Boolean> {
        val list = (loaded as? Load.Loaded)?.value ?: return this
        return filterNot { (key, enabled) -> list.firstOrNull { it.skillKey == key }?.enabled == enabled }
    }

    private fun Load<List<SkillStatus>>.withEnabled(key: String, enabled: Boolean): Load<List<SkillStatus>> =
        (this as? Load.Loaded)?.let { loaded ->
            Load.Loaded(loaded.value.map { s -> if (s.skillKey == key) s.copy(state = if (enabled) SkillState.ENABLED else SkillState.DISABLED) else s })
        } ?: this
}

/** `config.changed` が続けて届いたときに、まとめて 1 回だけ読み直すための間。 */
internal const val CONFIG_EVENT_DEBOUNCE_MS = 300L

/** 保存のあと `config.changed` を待つ長さ（Gateway は設定の書き込みから少し遅れて入れ替える）。 */
internal const val CONFIG_EVENT_WAIT_MS = 4_000L

/** 先に見せた値を、Gateway の状態が追いつくまで残す長さの上限（遅い回線で数 MB の一覧を取り直す時間も含む）。 */
internal const val CONFIRM_TIMEOUT_MS = 20_000L
