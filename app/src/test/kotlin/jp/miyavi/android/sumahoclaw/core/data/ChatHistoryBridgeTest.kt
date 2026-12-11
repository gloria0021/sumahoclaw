package jp.miyavi.android.sumahoclaw.core.data

import java.util.concurrent.TimeUnit
import jp.miyavi.android.sumahoclaw.core.gateway.ClientInfo
import jp.miyavi.android.sumahoclaw.core.gateway.DeviceIdentityRepository
import jp.miyavi.android.sumahoclaw.core.gateway.GatewayClient
import jp.miyavi.android.sumahoclaw.core.gateway.string
import jp.miyavi.android.sumahoclaw.testing.FakeGateway
import jp.miyavi.android.sumahoclaw.testing.InMemorySecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 日次リセットをまたいで遡る（目印からの読み足し）。通信の失敗で目印を捨てない・読み切れない継ぎ目を隠さない（コードレビュー 2026-12-11）。 */
class ChatHistoryBridgeTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var client: GatewayClient

    private class MemoryStore(var value: HistoryBridges?) : HistoryBridgeStore {
        override fun load(sessionKey: String) = value
        override fun save(sessionKey: String, value: HistoryBridges?) { this.value = value }
    }

    private val anchor = BridgeAnchor("old-5", 5_000)
    private val store = MemoryStore(HistoryBridges("sid", bridges = listOf(anchor)))

    /** 前の記録: old-1〜old-9。目印から後ろは [newerPages] ページに分けて返す。 */
    @Volatile private var failAnchor = false
    @Volatile private var rejectAnchor = false
    /** 次の続きの目印（n<k>）を一度だけ切らせる（windowReset）。 */
    @Volatile private var expireOnce = false
    @Volatile private var newerPages = 1
    @Volatile private var failNewer = false

    private fun msg(id: String, t: Long) = buildJsonObject {
        put("role", "assistant"); put("content", id); put("timestamp", t)
        put("__openclaw", buildJsonObject { put("id", id) })
    }

    private fun page(ids: IntRange, newer: String?, older: String? = null): JsonObject = buildJsonObject {
        put("sessionId", "sid")
        put("messages", buildJsonArray { ids.forEach { add(msg("old-$it", it * 1_000L)) } })
        newer?.let { put("newerCursor", it) }
        older?.let { put("olderCursor", it) }
    }

    @Before fun setUp() {
        gateway.handlers["sessions.messages.subscribe"] = { null }
        gateway.handlers["chat.history"] = { params ->
            when {
                params?.string("messageId") == anchor.messageId -> {
                    if (rejectAnchor) throw FakeGateway.RpcError("UNAVAILABLE")
                    if (failAnchor) {
                        gateway.closeAll()
                        null
                    } else page(4..6, newer = "n1", older = "o1")
                }
                params?.string("cursor") == "n1" -> when {
                    failNewer -> { gateway.closeAll(); null }
                    newerPages > 1 -> page(7..7, newer = "n2")
                    else -> page(7..9, newer = null)
                }
                // 最後に読めたメッセージからの引き直し: その 1 件と、次の目印
                params?.string("messageId")?.startsWith("old-") == true -> {
                    val k = params.string("messageId")!!.removePrefix("old-").toInt()
                    page(k..k, newer = "n${k - 5}")
                }
                params?.string("cursor")?.startsWith("n") == true && expireOnce -> {
                    expireOnce = false
                    buildJsonObject { put("windowReset", true) }
                }
                // 長い前の記録: n<k> は 1 件ずつ、n30 で今の記録の先頭（new-1）と重なる
                params?.string("cursor")?.startsWith("n") == true -> {
                    val k = params.string("cursor")!!.drop(1).toInt()
                    if (k >= 30) buildJsonObject {
                        put("sessionId", "sid")
                        put("messages", buildJsonArray { add(msg("old-${6 + k}", (6 + k) * 1_000L)); add(msg("new-1", 20_000)) })
                    } else page(6 + k..6 + k, newer = "n${k + 1}")
                }
                // 末尾の窓: リセット後の記録（それより前へはつながらない）
                else -> buildJsonObject {
                    put("sessionId", "sid")
                    put("messages", buildJsonArray { add(msg("new-1", 20_000)); add(msg("new-2", 21_000)) })
                }
            }
        }
        gateway.start()
        repeat(4) { gateway.enqueue(FakeGateway.ConnectBehavior.Accept()) }
        val secrets = InMemorySecretStore()
        client = GatewayClient(
            scope = scope,
            httpClient = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build(),
            identities = DeviceIdentityRepository(secrets),
            secrets = secrets,
            clientInfo = ClientInfo(version = "test", modelIdentifier = null, displayName = null),
        )
    }

    @After fun tearDown() {
        scope.cancel()
        gateway.shutdown()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(15_000) { block() } }

    private fun openChat(): ChatSession {
        await { client.connect(gateway.url, "t"); client.awaitConnected() }
        val chat = ChatSession(client, scope, "agent:a:s1", "a", store)
        chat.open()
        await { chat.state.first { !it.loading && it.messages.isNotEmpty() } }
        assertTrue(chat.state.value.hasOlder)
        return chat
    }

    @Test fun connectionLost_keepsAnchor_andRetryReadsAcross() {
        val chat = openChat()
        failAnchor = true
        await { chat.loadOlder() }
        // 失敗として扱い（再試行を出す）、目印は残す
        assertTrue(chat.state.value.olderFailed)
        assertEquals(listOf(anchor), store.value?.bridges)
        failAnchor = false
        await { client.awaitConnected() }
        await { chat.loadOlder(retry = true) }
        assertFalse(chat.state.value.olderFailed)
        assertEquals((4..9).map { "old-$it" } + listOf("new-1", "new-2"), chat.state.value.messages.map { it.id })
        chat.close()
    }

    @Test fun newerSideLost_failsWithoutJoining() {
        val chat = openChat()
        failNewer = true
        await { chat.loadOlder() }
        assertTrue(chat.state.value.olderFailed)
        assertEquals(listOf("new-1", "new-2"), chat.state.value.messages.map { it.id })
        assertEquals(listOf(anchor), store.value?.bridges)
        chat.close()
    }

    @Test fun notReadToTheEnd_leavesGapRow_andTapReadsTheRest() {
        val chat = openChat()
        // 前の記録の終わりまでページが続き、上限で止まる
        newerPages = 99
        await { chat.loadOlder() }
        val ids = chat.state.value.messages.map { it.id }
        val gap = chat.state.value.messages.firstOrNull { it.notice == SystemNotice.HistoryGap }
        assertNotNull(gap)
        // 継ぎ目は読めた前の記録と今の記録のあいだ
        assertEquals(ids.indexOf("new-1") - 1, ids.indexOf(gap!!.id))
        // 継ぎ目を押すと続きを読み、今の記録と重なったら継ぎ目を消す
        await { chat.fillGap(gap.id) }
        val after = chat.state.value.messages.map { it.id }
        assertTrue(after.none { it == gap.id })
        assertEquals((4..36).map { "old-$it" } + listOf("new-1", "new-2"), after)
        chat.close()
    }

    @Test fun expiredCursor_restartsFromLastReadMessage_insteadOfJoining() {
        val chat = openChat()
        newerPages = 99
        await { chat.loadOlder() }
        val gap = chat.state.value.messages.first { it.notice == SystemNotice.HistoryGap }
        // 続きの目印が切れた: 最後に読めたメッセージの次から引き直し、抜けを作らない
        expireOnce = true
        await { chat.fillGap(gap.id) }
        assertEquals((4..36).map { "old-$it" } + listOf("new-1", "new-2"), chat.state.value.messages.map { it.id })
        chat.close()
    }

    @Test fun gatewayError_keepsAnchor() {
        val chat = openChat()
        rejectAnchor = true
        await { chat.loadOlder() }
        assertTrue(chat.state.value.olderFailed)
        assertEquals(listOf(anchor), store.value?.bridges)
        chat.close()
    }
}
