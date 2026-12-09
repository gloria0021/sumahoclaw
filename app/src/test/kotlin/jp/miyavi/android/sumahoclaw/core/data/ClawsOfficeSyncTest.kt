package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.ClientInfo
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.gateway.string
import jp.miyavi.android.sumahoclaw.core.settings.AgentLayout
import jp.miyavi.android.sumahoclaw.testing.FakeGateway
import jp.miyavi.android.sumahoclaw.testing.InMemorySecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

/** キャラクターと並びを Gateway のプラグインと共有し、プラグインが無ければ端末だけで動くこと（spec 009「Web 版」）。 */
class ClawsOfficeSyncTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() {
        scope.cancel()
        gateway.shutdown()
    }

    private class MemoryStore(initial: Map<String, Int>, layout: AgentLayout = AgentLayout()) : ClawsOfficeStore {
        override val avatars = MutableStateFlow(initial)
        override suspend fun setAvatar(agentId: String, preset: Int) { avatars.value = avatars.value + (agentId to preset) }
        override suspend fun replaceAvatars(avatars: Map<String, Int>) { this.avatars.value = avatars }
        override val layout = MutableStateFlow(layout)
        override suspend fun setLayout(layout: AgentLayout) { this.layout.value = layout }
    }

    /** プラグインの保存先の代わり（avatars.get / set / seed）。 */
    private class Remote(val avatars: MutableMap<String, Int> = mutableMapOf(), var layout: JsonObject? = null)

    private fun installPlugin(remote: Remote) {
        gateway.handlers[ClawsOfficeSync.METHOD] = { params ->
            val payload = params?.obj("payload") ?: JsonObject(emptyMap())
            val action = params?.string("actionId")!!
            when (action) {
                ClawsOfficeSync.OP_AVATARS_SET -> remote.avatars[payload.string("agentId")!!] = payload["preset"]!!.jsonPrimitive.int
                ClawsOfficeSync.OP_AVATARS_SEED -> payload.obj("avatars")!!.forEach { (id, v) -> remote.avatars.putIfAbsent(id, v.jsonPrimitive.int) }
                ClawsOfficeSync.OP_LAYOUT_SET -> remote.layout = payload["layout"] as? JsonObject
                ClawsOfficeSync.OP_LAYOUT_SEED -> if (remote.layout == null) remote.layout = payload.obj("layout")
            }
            buildJsonObject {
                put("ok", true)
                put(
                    "result",
                    if (action.startsWith("layout.")) buildJsonObject { put("layout", remote.layout ?: JsonNull) }
                    else buildJsonObject { put("avatars", JsonObject(remote.avatars.mapValues { JsonPrimitive(it.value) })) },
                )
            }
        }
    }

    private suspend fun connect(): GatewayClient {
        gateway.start()
        gateway.enqueue(FakeGateway.ConnectBehavior.Accept())
        val secrets = InMemorySecretStore()
        val client = GatewayClient(
            scope = scope,
            httpClient = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build(),
            identities = DeviceIdentityRepository(secrets),
            secrets = secrets,
            clientInfo = ClientInfo(version = "test", modelIdentifier = null, displayName = null),
        )
        withTimeout(10_000) { client.connect(gateway.url, "t"); client.awaitConnected() }
        return client
    }

    private suspend fun until(what: String, check: () -> Boolean) {
        runCatching { withTimeout(10_000) { while (!check()) delay(20) } }.onFailure { throw AssertionError("timed out: $what") }
    }

    @Test fun sharesWithPluginGatewayWinsAndLocalFillsGaps() = runBlocking {
        val remote = Remote(mutableMapOf("oracle" to 7))
        installPlugin(remote)
        val client = connect()
        // 端末: oracle は Gateway と違う（Gateway が正）、blue は Gateway に無い（端末から上げる）
        val store = MemoryStore(mapOf("oracle" to 2, "blue" to 16))
        val sync = ClawsOfficeSync(client, store, scope).also { it.start() }
        until("shared") { sync.mode.value == ClawsOfficeSync.Mode.SHARED }
        assertEquals(mapOf("oracle" to 7, "blue" to 16), remote.avatars)
        // 端末で並びを決めていない（既定）ので、Gateway には上げない
        assertEquals(null, remote.layout)
        assertEquals(mapOf("oracle" to 7, "blue" to 16), store.avatars.value)

        // 選ぶと Gateway にも送る
        sync.chooseAvatar("architect", 19)
        until("sent") { remote.avatars["architect"] == 19 }
        assertEquals(19, store.avatars.value["architect"])

        // Web 版で変わった知らせで、端末の写しを差し替える
        gateway.emit(ClawsOfficeSync.EVENT_AVATARS, buildJsonObject { put("avatars", buildJsonObject { put("oracle", 3) }) })
        until("event applied") { store.avatars.value == mapOf("oracle" to 3) }
    }

    @Test fun sharesLayoutGatewayWinsAndLocalSeedsWhenEmpty() = runBlocking {
        val remote = Remote()
        installPlugin(remote)
        val client = connect()
        // Gateway に並びが無い: 端末の並びを上げる
        val mine = AgentLayout(order = listOf("blue", "oracle"), hidden = setOf("codeholder"))
        val store = MemoryStore(emptyMap(), mine)
        val sync = ClawsOfficeSync(client, store, scope).also { it.start() }
        until("shared") { sync.mode.value == ClawsOfficeSync.Mode.SHARED }
        assertEquals(mine, ClawsOfficeSync.parseLayout(buildJsonObject { put("layout", remote.layout!!) }))

        // 設定で変えると Gateway にも送る
        val next = AgentLayout(order = listOf("oracle", "blue"), hidden = emptySet())
        sync.changeLayout(next)
        assertEquals(next, store.layout.value)
        until("layout sent") { ClawsOfficeSync.parseLayout(buildJsonObject { put("layout", remote.layout!!) }) == next }

        // Web 版で変わった知らせで、端末の並びを差し替える
        gateway.emit(
            ClawsOfficeSync.EVENT_LAYOUT,
            buildJsonObject {
                put("layout", buildJsonObject { put("order", buildJsonArray { add(JsonPrimitive("architect")) }); put("hidden", buildJsonArray { }) })
            },
        )
        until("layout event") { store.layout.value == AgentLayout(order = listOf("architect")) }
    }

    @Test fun gatewayLayoutReplacesLocal() = runBlocking {
        val gatewayLayout = AgentLayout(order = listOf("codeholder"), hidden = setOf("blue"))
        val remote = Remote(
            layout = buildJsonObject {
                put("order", buildJsonArray { add(JsonPrimitive("codeholder")) }); put("hidden", buildJsonArray { add(JsonPrimitive("blue")) })
            },
        )
        installPlugin(remote)
        val client = connect()
        val store = MemoryStore(emptyMap(), AgentLayout(order = listOf("oracle")))
        val sync = ClawsOfficeSync(client, store, scope).also { it.start() }
        until("shared") { sync.mode.value == ClawsOfficeSync.Mode.SHARED }
        assertEquals(gatewayLayout, store.layout.value)
        assertEquals(0, gateway.requests.count { it.second?.string("actionId") == ClawsOfficeSync.OP_LAYOUT_SEED })
    }

    @Test fun staysLocalWithoutPlugin() = runBlocking {
        gateway.handlers[ClawsOfficeSync.METHOD] = {
            throw FakeGateway.RpcError("UNAVAILABLE", text = "unknown plugin session action: claws-office/avatars.get")
        }
        val client = connect()
        val store = MemoryStore(mapOf("oracle" to 2))
        val sync = ClawsOfficeSync(client, store, scope).also { it.start() }
        until("local") { sync.mode.value == ClawsOfficeSync.Mode.LOCAL }
        sync.chooseAvatar("blue", 5)
        sync.changeLayout(AgentLayout(order = listOf("blue")))
        delay(200)
        assertEquals(AgentLayout(order = listOf("blue")), store.layout.value)
        assertEquals(mapOf("oracle" to 2, "blue" to 5), store.avatars.value)
        assertEquals(1, gateway.requests.count { it.first == ClawsOfficeSync.METHOD })
    }

    @Test fun parsesOnlyNonNegativeIntegers() {
        val parsed = ClawsOfficeSync.parseAvatars(
            buildJsonObject {
                put("avatars", buildJsonObject { put("a", 3); put("b", "x"); put("c", -1) })
            },
        )
        assertEquals(mapOf("a" to 3), parsed)
    }
}
