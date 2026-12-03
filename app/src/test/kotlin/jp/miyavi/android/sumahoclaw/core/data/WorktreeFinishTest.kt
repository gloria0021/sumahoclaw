package jp.miyavi.android.sumahoclaw.core.data

import java.util.concurrent.TimeUnit
import jp.miyavi.android.sumahoclaw.core.gateway.ClientInfo
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.testing.FakeGateway
import jp.miyavi.android.sumahoclaw.testing.InMemorySecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * 「マージを依頼して終える」の判断。差分が 0 に見えるだけでは終えない
 * （集計中の差分を 0 件と取り違え、マージされていないワークツリーを片付けたことがある。2026-12-03）。
 */
class WorktreeFinishTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var repo: SessionsRepository
    private val session = SessionSummary(
        key = "agent:a:wt", agentId = "a", sessionId = null, title = "wt", cwd = "/w/wt/minimap", model = null, thinkingLevel = null,
        running = false, unread = false, archived = false, isAutomation = false, updatedAt = 1,
        contextTokens = null, totalTokens = null, preview = null,
    )
    /** sessions.diff が集計中を返す回数（残り）。 */
    @Volatile private var computingLeft = 0

    @Before fun setUp() {
        gateway.handlers["sessions.diff"] = {
            if (computingLeft > 0) {
                computingLeft--
                buildJsonObject { put("files", buildJsonArray { }); put("additions", 0); put("deletions", 0); put("computing", true) }
            } else {
                buildJsonObject { put("files", buildJsonArray { }); put("additions", 12); put("deletions", 3); put("branch", "openclaw/minimap") }
            }
        }
        gateway.handlers["sessions.list"] = { buildJsonObject { put("sessions", buildJsonArray { }) } }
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
        repo = SessionsRepository(client, scope, diffPollMs = 1)
        runBlocking { withTimeout(10_000) { client.connect(gateway.url, "t"); client.awaitConnected() } }
    }

    @After fun tearDown() {
        scope.cancel()
        gateway.shutdown()
    }

    @Test fun diff_stillComputingAfterAllPolls_isUnknownNotEmpty() {
        computingLeft = Int.MAX_VALUE
        assertNull(runBlocking { withTimeout(10_000) { repo.diff(session, summaryOnly = true) } })
    }

    @Test fun diff_computingThenReady_returnsCounts() {
        computingLeft = 2
        val diff = runBlocking { withTimeout(10_000) { repo.diff(session, summaryOnly = true) } }
        assertEquals(12, diff?.additions)
        assertEquals(3, diff?.deletions)
    }

    private fun diff(additions: Int = 0, deletions: Int = 0, unavailable: String? = null) =
        SessionDiff(null, null, null, additions, deletions, emptyList(), unavailable, false)

    private fun decide(diff: SessionDiff?, merged: Boolean?): Boolean? = runBlocking { worktreeMerged(diff) { merged } }

    @Test fun decision_emptyDiffNeedsBranchInDefault() {
        assertEquals(true, decide(diff(), merged = true))
        assertEquals(false, decide(diff(), merged = false))
        assertNull(decide(diff(), merged = null))
    }

    @Test fun decision_remainingChangesAreUnmerged() {
        assertEquals(false, decide(diff(additions = 1), merged = true))
        assertEquals(false, decide(diff(deletions = 1), merged = null))
    }

    @Test fun decision_unknownDiffIsNotMerged() {
        assertNull(decide(null, merged = true))
        assertNull(decide(diff(unavailable = "workspace_stopped"), merged = true))
    }

    @Test fun decision_worktreeGone_stopsOnlyWhenBranchIsKnownUnmerged() {
        assertEquals(true, decide(diff(unavailable = NOT_GIT), merged = true))
        assertEquals(true, decide(diff(unavailable = NOT_GIT), merged = null))
        assertEquals(false, decide(diff(unavailable = NOT_GIT), merged = false))
    }
}
