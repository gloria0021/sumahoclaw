package jp.miyavi.android.sumahoclaw.core.data

import java.util.concurrent.Executors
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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 設定の「Claude にログイン」: 決まったコマンドを動かし、URL を読み、コードを同じプロセスに渡す。 */
class ClaudeLoginSessionTest {
    private val gateway = FakeGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** 画面のスレッドの代わり（ClaudeLoginSession は 1 つのスレッドから使う）。 */
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val mainScope = CoroutineScope(SupervisorJob() + main)
    private lateinit var client: GatewayClient
    private val codeUrl = "https://claude.ai/oauth/authorize?code=true&client_id=x&redirect_uri=https%3A%2F%2Fplatform.claude.com%2Foauth%2Fcode%2Fcallback&code_challenge=y&state=z"
    @Volatile private var loginResult = "Login successful.\r\n" to 0

    @Before fun setUp() {
        gateway.handlers["terminal.open"] = {
            buildJsonObject { put("sessionId", "pty-1"); put("agentId", "a"); put("shell", "/bin/bash"); put("cwd", "/home"); put("confined", false) }
        }
        gateway.handlers["terminal.close"] = { null }
        gateway.handlers["terminal.input"] = { params ->
            val data = params?.string("data").orEmpty()
            if (data == ClaudeLoginSession.COMMAND) {
                emit("Opening browser to sign in…\r\nIf the browser didn't open, visit:\r\n")
                emit(codeUrl.take(60))
                emit(codeUrl.drop(60) + "\r\nPaste code here if prompted > ")
            } else {
                emit(loginResult.first)
                gateway.emit("terminal.exit", buildJsonObject { put("sessionId", "pty-1"); put("reason", "process_exit"); put("exitCode", loginResult.second) })
            }
            null
        }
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
        await { client.connect(gateway.url, "t"); client.awaitConnected() }
    }

    @After fun tearDown() {
        mainScope.cancel()
        scope.cancel()
        main.close()
        gateway.shutdown()
    }

    private var seq = 0L
    private fun emit(data: String) = gateway.emit("terminal.data", buildJsonObject { put("sessionId", "pty-1"); put("seq", ++seq); put("data", data) })

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }
    private fun <T> onMain(block: () -> T): T = runBlocking { withContext(main) { block() } }

    @Test fun login_succeeds_andClosesPty() {
        val login = ClaudeLoginSession(TerminalRepository(client, NoTerminalIdStore), mainScope, agentId = { "main" })
        onMain { login.start() }
        val ready = await { login.state.first { it is ClaudeLoginState.Ready } } as ClaudeLoginState.Ready
        assertEquals(codeUrl, ready.url)
        // 形の違うコードは送らない
        assertFalse(onMain { login.submit("bad code") })
        assertTrue(onMain { login.submit(" abc#xyz \n") })
        assertEquals(ClaudeLoginState.Succeeded, await { login.state.first { it is ClaudeLoginState.Succeeded || it is ClaudeLoginState.Failed } })
        await { while (gateway.requests.none { it.first == "terminal.close" }) kotlinx.coroutines.delay(20) }
        val inputs = gateway.requests.filter { it.first == "terminal.input" }.map { it.second?.string("data") }
        assertEquals(listOf(ClaudeLoginSession.COMMAND, "abc#xyz\r"), inputs)
        // エージェントが複数ある Gateway は、指定の無い terminal.open を断る
        assertEquals("main", gateway.requests.first { it.first == "terminal.open" }.second?.string("agentId"))
    }

    @Test fun wrongCode_fails() {
        loginResult = "OAuth error: Invalid code\r\n" to 1
        val login = ClaudeLoginSession(TerminalRepository(client, NoTerminalIdStore), mainScope)
        onMain { login.start() }
        await { login.state.first { it is ClaudeLoginState.Ready } }
        onMain { login.submit("abc") }
        assertEquals(ClaudeLoginState.Failed(ClaudeLoginFailure.REJECTED), await { login.state.first { it is ClaudeLoginState.Failed || it is ClaudeLoginState.Succeeded } })
    }

    @Test fun cancel_closesPty() {
        val login = ClaudeLoginSession(TerminalRepository(client, NoTerminalIdStore), mainScope)
        onMain { login.start() }
        await { login.state.first { it is ClaudeLoginState.Ready } }
        onMain { login.cancel() }
        assertEquals(ClaudeLoginState.Idle, login.state.value)
        await { while (gateway.requests.none { it.first == "terminal.close" }) kotlinx.coroutines.delay(20) }
    }

    @Test fun expires() {
        val login = ClaudeLoginSession(TerminalRepository(client, NoTerminalIdStore), mainScope, limitMs = 500)
        onMain { login.start() }
        assertEquals(ClaudeLoginState.Failed(ClaudeLoginFailure.EXPIRED), await { login.state.first { it is ClaudeLoginState.Failed } })
        await { while (gateway.requests.none { it.first == "terminal.close" }) kotlinx.coroutines.delay(20) }
    }
}
