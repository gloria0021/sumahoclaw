package jp.miyavi.android.sumahoclaw.core.data

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import jp.miyavi.android.sumahoclaw.core.gateway.ClientInfo
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayRpcException
import jp.miyavi.android.sumahoclaw.testing.FakeGateway
import jp.miyavi.android.sumahoclaw.testing.InMemorySecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** 承認の一覧と決定の送信。設定変更（system-agent）だけ、決定の送り先と結果の読み方が違う。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ApprovalsRepositoryTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private lateinit var client: GatewayClient
    private lateinit var repo: ApprovalsRepository

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        scope.cancel()
        gateway.shutdown()
        Dispatchers.resetMain()
        main.close()
    }

    private fun systemRow(id: String = ID, ttlMs: Long = 600_000) = buildJsonObject {
        put("approvalKind", "system-agent")
        put("id", id)
        put("createdAtMs", System.currentTimeMillis())
        put("expiresAtMs", System.currentTimeMillis() + ttlMs)
        put("request", buildJsonObject {
            put("title", "OpenClaw change")
            put("description", "Set tools.exec.reviewer.model")
            put("allowedDecisions", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("allow-once")); add(kotlinx.serialization.json.JsonPrimitive("deny")) })
        })
    }

    private fun recorded(applied: Boolean, status: String, decision: String?) = buildJsonObject {
        put("applied", applied)
        put("approval", buildJsonObject {
            put("id", ID)
            put("status", status)
            decision?.let { put("decision", it) }
        })
    }

    private suspend fun connect(systemRows: () -> JsonArray = { JsonArray(emptyList()) }) {
        gateway.handlers["exec.approval.list"] = { JsonArray(emptyList()) }
        gateway.handlers["plugin.approval.list"] = { JsonArray(emptyList()) }
        gateway.handlers["openclaw.approval.list"] = { systemRows() }
        gateway.handlers.putIfAbsent("exec.approval.resolve") { buildJsonObject { put("ok", true) } }
        gateway.handlers.putIfAbsent("approval.resolve") { recorded(true, "allowed", "allow-once") }
        gateway.start()
        gateway.enqueue(FakeGateway.ConnectBehavior.Accept())
        val secrets = InMemorySecretStore()
        client = GatewayClient(
            scope = scope,
            httpClient = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build(),
            identities = DeviceIdentityRepository(secrets),
            secrets = secrets,
            clientInfo = ClientInfo(version = "test", modelIdentifier = null, displayName = null),
        )
        repo = withContext(Dispatchers.Main) { ApprovalsRepository(client, scope) }
        withTimeout(10_000) {
            client.connect(gateway.url, "t")
            client.awaitConnected()
            repo.loadedKinds.first { it == ApprovalKind.entries.toSet() }
        }
    }

    private suspend fun awaitCount(count: Int) = withTimeout(10_000) { repo.requests.first { it.size == count } }

    private suspend fun decide(decision: ApprovalDecision) =
        withContext(Dispatchers.Main) { repo.resolve(repo.requests.value.single(), decision) }

    @Test fun showsOnRequestAndSendsTheDecisionToTheSharedMethod() = runBlocking {
        connect()
        gateway.emit("openclaw.approval.requested", systemRow())
        assertEquals("Set tools.exec.reviewer.model", awaitCount(1).single().detail)

        assertTrue(decide(ApprovalDecision.ONCE))

        val (_, params) = gateway.requests.single { it.first == "approval.resolve" }
        assertEquals(buildJsonObject { put("id", ID); put("kind", "system-agent"); put("decision", "allow-once") }, params)
        assertTrue(repo.requests.value.isEmpty())
    }

    /** 名乗らない接続には、Gateway がプラグインと設定変更の承認のイベントを送らない（canDeliverApprovals）。 */
    @Test fun advertisesThatItCanHandleApprovals() = runBlocking {
        connect()
        val caps = gateway.connectParams.last()["caps"] as JsonArray
        assertTrue(kotlinx.serialization.json.JsonPrimitive("approvals") in caps)
    }

    @Test fun readsPendingOnesAfterReconnect() = runBlocking {
        var rows = JsonArray(emptyList())
        connect { rows }
        rows = JsonArray(listOf(systemRow()))
        gateway.enqueue(FakeGateway.ConnectBehavior.Accept())
        gateway.closeAll()
        assertEquals(ApprovalKey(ApprovalKind.SYSTEM_AGENT, ID), awaitCount(1).single().key)
    }

    @Test fun reportsWhenAnotherAnswerWasRecordedFirst() = runBlocking {
        gateway.handlers["approval.resolve"] = { recorded(false, "denied", "deny") }
        connect()
        gateway.emit("openclaw.approval.requested", systemRow())
        awaitCount(1)
        assertFalse(decide(ApprovalDecision.ONCE))
        assertTrue(repo.requests.value.isEmpty())

        // 取り消し・期限切れは決定が付かない
        gateway.handlers["approval.resolve"] = { recorded(false, "cancelled", null) }
        gateway.emit("openclaw.approval.requested", systemRow())
        awaitCount(1)
        assertFalse(decide(ApprovalDecision.DENY))

        // もう記録が無い
        gateway.handlers["approval.resolve"] = { throw FakeGateway.RpcError("INVALID_REQUEST", buildJsonObject { put("reason", "APPROVAL_NOT_FOUND") }) }
        gateway.emit("openclaw.approval.requested", systemRow())
        awaitCount(1)
        assertFalse(decide(ApprovalDecision.ONCE))
        assertTrue(repo.requests.value.isEmpty())
    }

    @Test fun keepsTheCardWhenTheDecisionCouldNotBeSent() = runBlocking {
        gateway.handlers["approval.resolve"] = { throw FakeGateway.RpcError("UNAVAILABLE") }
        connect()
        gateway.emit("openclaw.approval.requested", systemRow())
        awaitCount(1)
        try {
            decide(ApprovalDecision.ONCE)
            fail("should throw")
        } catch (_: GatewayRpcException) {
        }
        assertEquals(1, repo.requests.value.size)
    }

    @Test fun disappearsWhenResolvedElsewhereCancelledOrExpired() = runBlocking {
        connect()
        gateway.emit("openclaw.approval.requested", systemRow())
        awaitCount(1)
        gateway.emit("openclaw.approval.resolved", buildJsonObject { put("id", ID); put("decision", "deny"); put("terminalStatus", "cancelled") })
        awaitCount(0)

        gateway.emit("openclaw.approval.requested", systemRow(ttlMs = 1_500))
        awaitCount(1)
        awaitCount(0)
        assertTrue(gateway.requests.none { it.first == "approval.resolve" })
    }

    @Test fun execStillUsesItsOwnMethod() = runBlocking {
        connect()
        gateway.emit("exec.approval.requested", buildJsonObject {
            put("id", "e1")
            put("createdAtMs", System.currentTimeMillis())
            put("expiresAtMs", System.currentTimeMillis() + 60_000)
            put("request", buildJsonObject { put("command", "git status") })
        })
        awaitCount(1)
        assertTrue(decide(ApprovalDecision.DENY))
        val (_, params) = gateway.requests.single { it.first == "exec.approval.resolve" }
        assertEquals(buildJsonObject { put("id", "e1"); put("decision", "deny") }, params)
        assertTrue(gateway.requests.none { it.first == "approval.resolve" })
    }

    private companion object {
        const val ID = "system-agent:0b1c-22"
    }
}
