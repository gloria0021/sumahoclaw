package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayRpcException
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.settings.AgentLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Claws Office と共有する設定を端末に置く所（[jp.miyavi.android.sumahoclaw.core.settings.SettingsStore]）。 */
interface ClawsOfficeStore {
    /** バーチャルオフィスのキャラクター（エージェントの id → 番号）。 */
    val avatars: Flow<Map<String, Int>>
    suspend fun setAvatar(agentId: String, preset: Int)
    suspend fun replaceAvatars(avatars: Map<String, Int>)

    /** サイドパネルのタブとオフィスの席に出すエージェントの並び（設定 → エージェント）。 */
    val layout: Flow<AgentLayout>
    suspend fun setLayout(layout: AgentLayout)
}

/**
 * キャラクターの選択と、タブ・オフィスの席に出すエージェントの並びを、Gateway の Claws Office プラグイン（`office-plugin/`）と共有する
 * （spec 009「Web 版」。マスター指定 2026-12-09）。
 * - プラグインがあれば Gateway が正。つながるたびに読み、Gateway に無いものだけ端末の値を上げる（`avatars.seed`・`layout.seed`）。
 *   読んだ結果は端末にも写すので、つながっていないあいだも同じ顔ぶれ・姿で描ける。読む側（サイドパネル・オフィスなど）は端末の設定だけを見る
 * - プラグインが無い（`unknown plugin session action`）・Gateway が `plugins.sessionAction` を持たない（`UNKNOWN_METHOD`）ときは、
 *   今までどおり端末だけで動く。判定はつなぐたびにやり直す（あとからプラグインを入れたら、次につないだときから共有になる）
 * - 変えたら先に端末へ書き、Gateway へは後から送る。送れなかった変更は覚えておき、次につないだときに Gateway より先に送る
 *   （プロセスが終わると忘れ、Gateway の値に戻る）
 * - 並びはまるごと 1 件で、後から送ったほうが残る
 * - Web 版や別の端末で変えると `plugin.claws-office.avatars_changed`・`layout_changed` が届き、端末の写しを差し替える
 */
class ClawsOfficeSync(
    private val gateway: GatewayClient,
    private val local: ClawsOfficeStore,
    private val scope: CoroutineScope,
) {
    enum class Mode { UNKNOWN, SHARED, LOCAL }

    private val _mode = MutableStateFlow(Mode.UNKNOWN)
    /** 今の保存先（つながる前は UNKNOWN）。 */
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    private val mutex = Mutex()
    /** 端末では選んだが、まだ Gateway に届いていないキャラクター。 */
    private val pendingAvatars = LinkedHashMap<String, Int>()
    /** 端末では変えたが、まだ Gateway に届いていない並び。 */
    private var pendingLayout: AgentLayout? = null

    fun start() {
        scope.launch {
            gateway.state.map { it is ConnectionState.Connected }.distinctUntilChanged().filter { it }.collect {
                runCatching { sync() }
            }
        }
        scope.launch {
            gateway.events.filter { it.name == EVENT_AVATARS || it.name == EVENT_LAYOUT }.collect { event ->
                mutex.withLock {
                    if (_mode.value != Mode.SHARED) return@withLock
                    if (event.name == EVENT_AVATARS) {
                        parseAvatars(event.payload)?.let { local.replaceAvatars(it + pendingAvatars) }
                    } else if (pendingLayout == null) {
                        parseLayout(event.payload)?.let { local.setLayout(it) }
                    }
                }
            }
        }
    }

    /** キャラクターを選ぶ。端末にはすぐ書き、Gateway と共有しているなら送る。 */
    suspend fun chooseAvatar(agentId: String, preset: Int) {
        local.setAvatar(agentId, preset)
        if (_mode.value == Mode.LOCAL) return
        mutex.withLock { pendingAvatars[agentId] = preset }
        syncSoon()
    }

    /** 並びを変える（設定 → エージェント）。端末にはすぐ書き、Gateway と共有しているなら送る。 */
    suspend fun changeLayout(layout: AgentLayout) {
        local.setLayout(layout)
        if (_mode.value == Mode.LOCAL) return
        mutex.withLock { pendingLayout = layout }
        syncSoon()
    }

    private fun syncSoon() {
        if (gateway.state.value is ConnectionState.Connected) scope.launch { runCatching { sync() } }
    }

    private suspend fun sync() = mutex.withLock {
        // 古い Gateway（plugins.sessionAction が無い）は UNKNOWN_METHOD で返るので、同じく端末だけにする
        var avatars = try {
            parseAvatars(call(OP_AVATARS_GET, JsonObject(emptyMap()))) ?: return@withLock
        } catch (e: GatewayRpcException) {
            if (isPluginMissing(e)) standalone()
            return@withLock
        }
        // 端末で選んだまま届いていなかったものを先に送る（Gateway の値で上書きしない）
        for ((agentId, preset) in pendingAvatars.toList()) {
            avatars = parseAvatars(call(OP_AVATARS_SET, buildJsonObject { put("agentId", agentId); put("preset", preset) })) ?: avatars
            pendingAvatars.remove(agentId)
        }
        // Gateway に無いエージェントだけ、端末の選択を上げる（初めてプラグインを入れたとき）
        val missing = local.avatars.first().filterKeys { it !in avatars }
        if (missing.isNotEmpty()) avatars = parseAvatars(call(OP_AVATARS_SEED, buildJsonObject { put("avatars", avatarsJson(missing)) })) ?: avatars
        local.replaceAvatars(avatars)

        // 並び: 届いていない変更 → Gateway の値 → （Gateway に無ければ）端末の並びを上げる。決めていない端末（既定）からは上げない
        var layout = pendingLayout?.let { pending ->
            parseLayout(call(OP_LAYOUT_SET, buildJsonObject { put("layout", layoutJson(pending)) })).also { pendingLayout = null }
        } ?: parseLayout(call(OP_LAYOUT_GET, JsonObject(emptyMap())))
        if (layout == null) {
            val mine = local.layout.first()
            if (mine != AgentLayout()) layout = parseLayout(call(OP_LAYOUT_SEED, buildJsonObject { put("layout", layoutJson(mine)) }))
        }
        layout?.let { local.setLayout(it) }
        _mode.value = Mode.SHARED
    }

    private fun standalone() {
        pendingAvatars.clear()
        pendingLayout = null
        _mode.value = Mode.LOCAL
    }

    /** 操作を呼び、結果（`result`）を返す。 */
    private suspend fun call(actionId: String, payload: JsonObject): JsonObject {
        val response = gateway.request(
            METHOD,
            buildJsonObject {
                put("pluginId", PLUGIN_ID)
                put("actionId", actionId)
                put("payload", payload)
            },
        ) as? JsonObject
        val ok = (response?.get("ok") as? JsonPrimitive)?.content == "true"
        val result = response?.obj("result")
        if (!ok || result == null) throw IllegalStateException("claws-office $actionId failed")
        return result
    }

    companion object {
        const val PLUGIN_ID = "claws-office"
        const val METHOD = "plugins.sessionAction"
        const val OP_AVATARS_GET = "avatars.get"
        const val OP_AVATARS_SET = "avatars.set"
        const val OP_AVATARS_SEED = "avatars.seed"
        const val OP_LAYOUT_GET = "layout.get"
        const val OP_LAYOUT_SET = "layout.set"
        const val OP_LAYOUT_SEED = "layout.seed"
        const val EVENT_AVATARS = "plugin.$PLUGIN_ID.avatars_changed"
        const val EVENT_LAYOUT = "plugin.$PLUGIN_ID.layout_changed"

        /** プラグインが入っていない・その操作が無い。 */
        fun isPluginMissing(e: GatewayRpcException): Boolean =
            e.error.code == "UNKNOWN_METHOD" || e.error.message.contains("unknown plugin session action", ignoreCase = true)

        /** `{ avatars: { agentId: preset } }` を読む。番号でない値は捨てる。 */
        fun parseAvatars(payload: JsonElement?): Map<String, Int>? {
            val avatars = (payload as? JsonObject)?.obj("avatars") ?: return null
            return avatars.mapNotNull { (id, v) -> (v as? JsonPrimitive)?.takeUnless { it is JsonNull }?.intOrNull?.takeIf { it >= 0 }?.let { id to it } }.toMap()
        }

        /** `{ layout: { order: [...], hidden: [...] } | null }` を読む。まだ誰も決めていなければ null。 */
        fun parseLayout(payload: JsonElement?): AgentLayout? {
            val layout = (payload as? JsonObject)?.obj("layout") ?: return null
            fun ids(key: String) = (layout[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
            return AgentLayout(order = ids("order").distinct(), hidden = ids("hidden").toSet())
        }

        private fun avatarsJson(avatars: Map<String, Int>) = buildJsonObject { avatars.forEach { (id, preset) -> put(id, preset) } }

        private fun layoutJson(layout: AgentLayout) = buildJsonObject {
            put("order", JsonArray(layout.order.distinct().map(::JsonPrimitive)))
            put("hidden", JsonArray(layout.hidden.sorted().map(::JsonPrimitive)))
        }
    }
}
