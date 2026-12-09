package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.ClientInfo
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.gateway.string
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

/** キャラクターの選択を Gateway のプラグインと共有し、プラグインが無ければ端末だけで動くこと（spec 009「Web 版」）。 */
class OfficeAvatarSyncTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() {
        scope.cancel()
        gateway.shutdown()
    }

    private class MemoryStore(initial: Map<String, Int>) : OfficeAvatarStore {
        override val avatars = MutableStateFlow(initial)
        override suspend fun setAvatar(agentId: String, preset: Int) { avatars.value = avatars.value + (agentId to preset) }
        override suspend fun replaceAvatars(avatars: Map<String, Int>) { this.avatars.value = avatars }
    }

    /** プラグインの保存先の代わり（avatars.get / set / seed）。 */
    private fun installPlugin(remote: MutableMap<String, Int>) {
        gateway.handlers[OfficeAvatarSync.METHOD] = { params ->
            val payload = params?.obj("payload") ?: JsonObject(emptyMap())
            when (params?.string("actionId")) {
                OfficeAvatarSync.OP_GET -> Unit
                OfficeAvatarSync.OP_SET -> remote[payload.string("agentId")!!] = payload["preset"]!!.jsonPrimitive.int
                OfficeAvatarSync.OP_SEED -> payload.obj("avatars")!!.forEach { (id, v) -> remote.putIfAbsent(id, v.jsonPrimitive.int) }
            }
            buildJsonObject {
                put("ok", true)
                put("result", buildJsonObject { put("avatars", JsonObject(remote.mapValues { JsonPrimitive(it.value) })) })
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
        val remote = mutableMapOf("oracle" to 7)
        installPlugin(remote)
        val client = connect()
        // 端末: oracle は Gateway と違う（Gateway が正）、blue は Gateway に無い（端末から上げる）
        val store = MemoryStore(mapOf("oracle" to 2, "blue" to 16))
        val sync = OfficeAvatarSync(client, store, scope).also { it.start() }
        until("shared") { sync.mode.value == OfficeAvatarSync.Mode.SHARED }
        assertEquals(mapOf("oracle" to 7, "blue" to 16), remote)
        assertEquals(mapOf("oracle" to 7, "blue" to 16), store.avatars.value)

        // 選ぶと Gateway にも送る
        sync.choose("architect", 19)
        until("sent") { remote["architect"] == 19 }
        assertEquals(19, store.avatars.value["architect"])

        // Web 版で変わった知らせで、端末の写しを差し替える
        gateway.emit(OfficeAvatarSync.EVENT_CHANGED, buildJsonObject { put("avatars", buildJsonObject { put("oracle", 3) }) })
        until("event applied") { store.avatars.value == mapOf("oracle" to 3) }
    }

    @Test fun staysLocalWithoutPlugin() = runBlocking {
        gateway.handlers[OfficeAvatarSync.METHOD] = {
            throw FakeGateway.RpcError("UNAVAILABLE", text = "unknown plugin session action: claws-office/avatars.get")
        }
        val client = connect()
        val store = MemoryStore(mapOf("oracle" to 2))
        val sync = OfficeAvatarSync(client, store, scope).also { it.start() }
        until("local") { sync.mode.value == OfficeAvatarSync.Mode.LOCAL }
        sync.choose("blue", 5)
        delay(200)
        assertEquals(mapOf("oracle" to 2, "blue" to 5), store.avatars.value)
        assertEquals(1, gateway.requests.count { it.first == OfficeAvatarSync.METHOD })
    }

    @Test fun parsesOnlyNonNegativeIntegers() {
        val parsed = OfficeAvatarSync.parseAvatars(
            buildJsonObject {
                put("avatars", buildJsonObject { put("a", 3); put("b", "x"); put("c", -1) })
            },
        )
        assertEquals(mapOf("a" to 3), parsed)
    }
}
