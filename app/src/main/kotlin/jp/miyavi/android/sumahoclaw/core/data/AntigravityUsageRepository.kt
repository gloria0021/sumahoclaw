package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.core.gateway.array
import jp.miyavi.android.sumahoclaw.core.gateway.asObject
import jp.miyavi.android.sumahoclaw.core.gateway.obj
import jp.miyavi.android.sumahoclaw.core.gateway.string
import jp.miyavi.android.sumahoclaw.core.security.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.util.UUID

/**
 * Antigravity（`agy`）の使用枠。ホストの CLI の `agy -p /usage --output-format json` から取る
 * （モデルのターンは使わない。マスター指定 2026-12-01）。
 * ホストに `agy` が無いときは Missing（設定をオフにする）。ログインしていないなどの失敗は行を出さず、5 分は覚えて CLI を続けて起動しない。
 */
class AntigravityUsageRepository(
    private val terminal: TerminalRepository,
    private val secrets: SecretStore,
    private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val lock = Mutex()
    private val cache = mutableMapOf<Pair<String, String?>, Pair<Long, CliUsageResult>>()

    suspend fun load(agentId: String?): ProviderUsage? = loadResult(agentId).usage

    /** [CliUsageResult.Missing] はホストに `agy` が無い（設定をオフにする合図。マスター指定 2026-12-01）。 */
    suspend fun loadResult(agentId: String?): CliUsageResult = lock.withLock {
        val host = secrets.loadConnection()?.url ?: return@withLock CliUsageResult.Failed
        val key = host to agentId
        cache[key]?.takeIf { elapsedMillis() - it.first < REFRESH_MS }?.let { return@withLock it.second }
        val nonce = UUID.randomUUID().toString()
        val result = try {
            terminal.runOnce(agentId, agyUsageCommand(nonce), 30_000) { output ->
                cliUsageResult(output, nonce) { parseAgyUsageOutput(output, nonce) }
            } ?: CliUsageResult.Failed
        } catch (_: TimeoutCancellationException) {
            CliUsageResult.Failed
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            CliUsageResult.Failed
        }.let { if (it is CliUsageResult.Loaded) CliUsageResult.Loaded(it.value.copy(fetchedAt = System.currentTimeMillis())) else it }
        // 無いと分かったときは覚えない（設定がオフになるので起動は続かない）
        if (result != CliUsageResult.Missing) cache[key] = elapsedMillis() to result
        result
    }

    private companion object {
        const val REFRESH_MS = 5 * 60_000L
    }
}

/** この使用量に当たるプロバイダの id（OpenClaw 側の呼び名が決まっていないので、CLI の名前も含める）。 */
internal val ANTIGRAVITY_PROVIDER_IDS = listOf("agy-p", "agy", "antigravity")

internal fun agyUsageCommand(nonce: String): String {
    val script = """cd "${'$'}{TMPDIR:-/tmp}" || exit; output=${'$'}(agy -p /usage --output-format json </dev/null 2>/dev/null); code=${'$'}?; printf '\036%s:start\036\n%s\n\036%s:end:%s\036\n' "${'$'}1" "${'$'}output" "${'$'}1" "${'$'}code""""
    return "unset HISTFILE\rstty -echo; sh -c ${shellQuote(script)} sumahoclaw-agy-usage ${shellQuote(nonce)}\r"
}

/** null は出力待ち、空リストは終了したが取得失敗。エコーされたコマンドは印として扱わない。 */
internal fun parseAgyUsageOutput(output: String, nonce: String): List<ProviderUsage>? {
    val start = "\u001e$nonce:start\u001e"
    val from = output.indexOf(start).takeIf { it >= 0 } ?: return null
    val end = Regex("\u001e${Regex.escape(nonce)}:end:(\\d+)\u001e").find(output, from + start.length) ?: return null
    if (end.groupValues[1] != "0") return emptyList()
    val text = output.substring(from + start.length, end.range.first).replace("\r", "")
    return parseAgyUsage(text)?.let(::listOf) ?: emptyList()
}

/**
 * `{"status":"SUCCESS","command":{"name":"usage","data":{"groups":[{"name":"Gemini Models","buckets":[
 * {"window":"5h","remaining_fraction":0.97,"reset_time":"2026-12-01T17:29:41Z"}, …]}]}}}`。
 * グループ（モデルの組）ごとに 5 時間・週間の 2 つの枠があり、残りの割合で届く。
 * 使っていない枠はリセットが 1970-01-01 で届くので、リセットなしとして扱う。
 */
internal fun parseAgyUsage(text: String): ProviderUsage? = runCatching {
    val json = text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)
    val root = Json.parseToJsonElement(json).asObject() ?: return null
    if (root.string("status") != "SUCCESS") return null
    val groups = root.obj("command")?.obj("data")?.array("groups")?.mapNotNull { it.asObject() } ?: return null
    val windows = groups.flatMap { group ->
        val name = group.string("name")?.let(::agyGroupLabel)
        group.array("buckets").mapNotNull { it.asObject() }.mapNotNull { bucket ->
            val window = bucket.string("window") ?: return@mapNotNull null
            val remaining = (bucket["remaining_fraction"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val reset = bucket.string("reset_time")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            UsageWindow(window, (1 - remaining).toFloat().coerceIn(0f, 1f), reset?.takeIf { it > 0 }, group = name)
        }.sortedBy { AGY_WINDOW_ORDER.indexOf(it.label).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }
    windows.takeIf { it.isNotEmpty() }?.let { ProviderUsage("Antigravity", it, ids = ANTIGRAVITY_PROVIDER_IDS) }
}.getOrNull()

/** 「Gemini Models」→「Gemini」、「Claude and GPT models」→「Claude/GPT」（帯に入る長さに。マスター指定 2026-12-01）。 */
internal fun agyGroupLabel(name: String): String =
    name.trim().replace(Regex("\\s+models$", RegexOption.IGNORE_CASE), "").replace(Regex("\\s+and\\s+", RegexOption.IGNORE_CASE), "/")

private val AGY_WINDOW_ORDER = listOf("5h", "weekly")
