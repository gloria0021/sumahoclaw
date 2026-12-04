package jp.miyavi.android.sumahoclaw.feature.terminal

import java.security.MessageDigest
import jp.miyavi.android.sumahoclaw.core.data.OAuthLoginUrl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 帯に出す 1 件（spec 010、data-model の `BrowserRequest`）。 */
data class BrowserRequest(
    val url: String?,
    val code: String?,
    val source: Source,
    val openFailed: Boolean = false,
) {
    enum class Source {
        /** CLI がブラウザで開こうとした（US2）。 */
        CLI_OPEN,
        /** 出力からログインのコードを見つけた（US1）。 */
        LOGIN_CODE,
        /** 出力から、スマホでも終われるログインの URL を見つけた（コードを出す URL）。 */
        LOGIN_URL,
        /** 押した URL をブラウザで開けなかった。 */
        TAP,
    }

    /** 閉じたことを覚える鍵（コードがあればコード、無ければ URL から）。 */
    val key: String get() = browserRequestKey(code ?: url.orEmpty())
}

/**
 * ターミナルの帯と、OSC 8 の文字を持つ（spec 010 US1・US2）。出来事を順に受け、帯を出す・差し替える・閉じる。
 * 帯の中身は保存せず、閉じた鍵だけを [saveDismissed] で残す（research R9）。メインスレッドで使う。
 */
class TerminalBrowserState(
    private val loadDismissed: () -> List<String>,
    private val saveDismissed: (List<String>) -> Unit,
) {
    private val _request = MutableStateFlow<BrowserRequest?>(null)
    val request: StateFlow<BrowserRequest?> = _request.asStateFlow()

    private val _links = ArrayDeque<TerminalLink>()
    /** OSC 8 の文字（古い順）。 */
    val links: List<TerminalLink> get() = _links.toList()

    fun onEvents(events: List<ScanEvent>) = events.forEach(::onEvent)

    private fun onEvent(event: ScanEvent) {
        when (event) {
            is ScanEvent.LinkText -> {
                val link = TerminalLink(event.text, event.url)
                _links.remove(link)
                _links.addLast(link)
                while (_links.size > MAX_TERMINAL_LINKS) _links.removeFirst()
            }
            is ScanEvent.CliOpen -> {
                // 自動で戻る URL（redirect_uri が localhost）は Gateway のマシンでしか終われない。
                // コードを出す URL をもう出していれば、そちらを残す
                val keep = _request.value?.source == BrowserRequest.Source.LOGIN_URL && OAuthLoginUrl.isLoopbackRedirect(event.url)
                if (!keep) show(BrowserRequest(event.url, null, BrowserRequest.Source.CLI_OPEN))
            }
            is ScanEvent.LoginUrl -> {
                val current = _request.value
                val replace = current == null || current.source == BrowserRequest.Source.LOGIN_URL ||
                    current.source == BrowserRequest.Source.TAP ||
                    current.source == BrowserRequest.Source.CLI_OPEN && current.url?.let(OAuthLoginUrl::isLoopbackRedirect) == true
                if (replace) show(BrowserRequest(event.url, null, BrowserRequest.Source.LOGIN_URL))
            }
            is ScanEvent.LoginCode -> {
                val current = _request.value
                // 同じコードの URL が後から分かったときは、帯を差し替えずに URL だけ足す
                if (current?.source == BrowserRequest.Source.LOGIN_CODE && current.code == event.code) {
                    if (current.url == null) _request.value = current.copy(url = event.url)
                } else {
                    show(BrowserRequest(event.url, event.code, BrowserRequest.Source.LOGIN_CODE))
                }
            }
            ScanEvent.Prompt -> _request.value = null
        }
    }

    private fun show(request: BrowserRequest) {
        if (request.key in loadDismissed()) return
        _request.value = request
    }

    /** 押した URL をブラウザで開けなかった。帯で知らせ、URL のコピーを出す。 */
    fun openFailed(url: String) {
        val current = _request.value
        _request.value = if (current?.url == url) current.copy(openFailed = true)
        else BrowserRequest(url, null, BrowserRequest.Source.TAP, openFailed = true)
    }

    /** 自分で閉じる。同じ依頼は、出力を読み直しても出さない。 */
    fun dismiss() {
        val current = _request.value ?: return
        _request.value = null
        if (current.source == BrowserRequest.Source.TAP) return
        saveDismissed((loadDismissed() - current.key + current.key).takeLast(MAX_DISMISSED))
    }

    /** ターミナルを開き直した・出力を読み直す。帯と文字を捨てる（閉じた鍵は残す）。 */
    fun clear() {
        _request.value = null
        _links.clear()
    }

    private companion object {
        const val MAX_DISMISSED = 16
    }
}

internal fun browserRequestKey(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
