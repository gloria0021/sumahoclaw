package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.ConnectionState
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayRpcException
import jp.miyavi.android.sumahoclaw.core.gateway.obj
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** バーチャルオフィスのキャラクターの選択を端末に置く所（[jp.miyavi.android.sumahoclaw.core.settings.SettingsStore]）。 */
interface OfficeAvatarStore {
    val avatars: Flow<Map<String, Int>>
    suspend fun setAvatar(agentId: String, preset: Int)
    suspend fun replaceAvatars(avatars: Map<String, Int>)
}

/**
 * キャラクターの選択を、Gateway の Claws Office プラグイン（`office-plugin/`）と共有する（spec 009「Web 版」。マスター指定 2026-12-09）。
 * - プラグインがあれば Gateway が正。つながるたびに読み、Gateway に無いエージェントだけ端末の選択を上げる（`avatars.seed`）。
 *   読んだ結果は端末にも写すので、つながっていないあいだも同じキャラクターで描ける
 * - プラグインが無い（`unknown plugin session action`）・Gateway が `plugins.sessionAction` を持たない（`UNKNOWN_METHOD`）ときは、今までどおり端末だけで動く。
 *   その判定はつなぐたびにやり直す（あとからプラグインを入れたら、次につないだときから共有になる）
 * - 選んだら先に端末へ書き、Gateway へは後から送る。送れなかった選択は覚えておき、次につないだときに Gateway より先に送る
 * - Web 版や別の端末で変えると `plugin.claws-office.avatars_changed` が届き、端末の写しを差し替える
 */
class OfficeAvatarSync(
    private val gateway: GatewayClient,
    private val local: OfficeAvatarStore,
    private val scope: CoroutineScope,
) {
    enum class Mode { UNKNOWN, SHARED, LOCAL }

    private val _mode = MutableStateFlow(Mode.UNKNOWN)
    /** 今の保存先（つながる前は UNKNOWN）。 */
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    private val mutex = Mutex()
    /** 端末では選んだが、まだ Gateway に届いていない選択（プロセスが終わると消える。そのときは Gateway の値に戻る）。 */
    private val pending = LinkedHashMap<String, Int>()

    fun start() {
        scope.launch {
            gateway.state.map { it is ConnectionState.Connected }.distinctUntilChanged().filter { it }.collect {
                runCatching { sync() }
            }
        }
        scope.launch {
            gateway.events.filter { it.name == EVENT_CHANGED }.collect { event ->
                val remote = parseAvatars(event.payload) ?: return@collect
                mutex.withLock {
                    if (_mode.value == Mode.SHARED) local.replaceAvatars(remote + pending)
                }
            }
        }
    }

    /** キャラクターを選ぶ。端末にはすぐ書き、Gateway と共有しているなら送る。 */
    suspend fun choose(agentId: String, preset: Int) {
        local.setAvatar(agentId, preset)
        if (_mode.value == Mode.LOCAL) return
        mutex.withLock { pending[agentId] = preset }
        if (gateway.state.value is ConnectionState.Connected) scope.launch { runCatching { sync() } }
    }

    private suspend fun sync() = mutex.withLock {
        // 古い Gateway（plugins.sessionAction が無い）は UNKNOWN_METHOD で返るので、同じく端末だけにする
        var current = try {
            call(OP_GET, JsonObject(emptyMap()))
        } catch (e: GatewayRpcException) {
            if (isPluginMissing(e)) standalone()
            return@withLock
        }
        // 端末で選んだまま届いていなかったものを先に送る（Gateway の値で上書きしない）
        for ((agentId, preset) in pending.toList()) {
            current = call(OP_SET, buildJsonObject { put("agentId", agentId); put("preset", preset) })
            pending.remove(agentId)
        }
        // Gateway に無いエージェントだけ、端末の選択を上げる（初めてプラグインを入れたとき）
        val missing = local.avatars.first().filterKeys { it !in current }
        if (missing.isNotEmpty()) current = call(OP_SEED, buildJsonObject { put("avatars", avatarsJson(missing)) })
        local.replaceAvatars(current)
        _mode.value = Mode.SHARED
    }

    private fun standalone() {
        pending.clear()
        _mode.value = Mode.LOCAL
    }

    private suspend fun call(actionId: String, payload: JsonObject): Map<String, Int> {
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
        return parseAvatars(result) ?: throw IllegalStateException("claws-office $actionId returned no avatars")
    }

    companion object {
        const val PLUGIN_ID = "claws-office"
        const val METHOD = "plugins.sessionAction"
        const val OP_GET = "avatars.get"
        const val OP_SET = "avatars.set"
        const val OP_SEED = "avatars.seed"
        const val EVENT_CHANGED = "plugin.$PLUGIN_ID.avatars_changed"

        /** プラグインが入っていない・その操作が無い。 */
        fun isPluginMissing(e: GatewayRpcException): Boolean =
            e.error.code == "UNKNOWN_METHOD" || e.error.message.contains("unknown plugin session action", ignoreCase = true)

        /** `{ avatars: { agentId: preset } }` を読む。番号でない値は捨てる。 */
        fun parseAvatars(payload: JsonElement?): Map<String, Int>? {
            val avatars = (payload as? JsonObject)?.obj("avatars") ?: return null
            return avatars.mapNotNull { (id, v) -> (v as? JsonPrimitive)?.takeUnless { it is JsonNull }?.intOrNull?.takeIf { it >= 0 }?.let { id to it } }.toMap()
        }

        private fun avatarsJson(avatars: Map<String, Int>) = buildJsonObject { avatars.forEach { (id, preset) -> put(id, preset) } }
    }
}
