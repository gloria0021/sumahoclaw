package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.ClientInfo
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.array
import jp.miyavi.android.sumahoclaw.core.gateway.bool
import jp.miyavi.android.sumahoclaw.testing.FakeGateway
import jp.miyavi.android.sumahoclaw.testing.InMemorySecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** ピン留めを利用者ごとのもので読み書きし、Web 版とそろえる（マスター指定 2026-12-26）。 */
class PersonalPinsTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var pinnedOnGateway = true

    @After fun tearDown() {
        scope.cancel()
        gateway.shutdown()
    }

    private fun row(label: String, pinned: Boolean?) = buildJsonObject {
        put("key", KEY); put("agentId", "a"); put("sessionId", "s1"); put("label", label)
        pinned?.let { put("pinned", it) }
    }

    private suspend fun connect(): SessionsRepository {
        gateway.handlers["agents.list"] = { JsonObject(emptyMap()) }
        gateway.handlers["sessions.subscribe"] = { JsonObject(emptyMap()) }
        gateway.handlers["sessions.patch"] = { params ->
            pinnedOnGateway = params?.bool("pinned") == true
            JsonObject(emptyMap())
        }
        gateway.handlers["sessions.list"] = { params ->
            buildJsonObject {
                put("sessions", buildJsonArray { if (params?.bool("archived") != true) add(row("before", pinnedOnGateway)) })
            }
        }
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
        val repo = SessionsRepository(client, scope)
        withTimeout(10_000) { client.connect(gateway.url, "t"); client.awaitConnected() }
        repo.refresh("a")
        return repo
    }

    private suspend fun SessionsRepository.await(check: (SessionSummary) -> Boolean) = withTimeout(10_000) {
        sessions.first { all -> all["a"]?.sessions?.singleOrNull()?.let(check) == true }
    }

    @Test fun advertisesPersonalPins() = runBlocking {
        connect()
        assertTrue(JsonPrimitive("personal-session-pins") in gateway.connectParams.last().array("caps"))
    }

    @Test fun eventWithoutPinKeepsIt_eventWithPinWins() = runBlocking {
        val repo = connect()
        repo.await { it.pinned }
        gateway.emit("sessions.changed", buildJsonObject { put("session", row("after", null)) })
        repo.await { it.title == "after" }
        assertTrue(repo.find(KEY)!!.pinned)
        // 古い Gateway はイベントの行に共有のピンを載せる
        gateway.emit("sessions.changed", buildJsonObject { put("session", row("legacy", false)) })
        repo.await { it.title == "legacy" && !it.pinned }
        Unit
    }

    @Test fun pinChangedElsewhereRefreshesList_otherPreferencesDoNot() = runBlocking {
        val repo = connect()
        repo.await { it.pinned }
        delay(300)
        val before = gateway.requests.count { it.first == "sessions.list" }
        gateway.emit("users.prefs.changed", prefs("ui.accent"))
        delay(300)
        assertEquals(before, gateway.requests.count { it.first == "sessions.list" })
        pinnedOnGateway = false
        gateway.emit("users.prefs.changed", prefs("ui.railShortcuts"))
        repo.await { !it.pinned }
        Unit
    }

    @Test fun pinIsSentAlone() = runBlocking {
        val repo = connect()
        repo.await { it.pinned }
        repo.setPinned(repo.find(KEY)!!, false)
        val sent = gateway.requests.last { it.first == "sessions.patch" }.second!!
        assertEquals(setOf("key", "agentId", "expectedSessionId", "pinned"), sent.keys)
        repo.await { !it.pinned }
        Unit
    }

    private fun prefs(key: String) = buildJsonObject {
        put("profileId", "p1")
        put("keys", buildJsonArray { add(JsonPrimitive(key)) })
    }

    private companion object {
        const val KEY = "agent:a:x"
    }
}
