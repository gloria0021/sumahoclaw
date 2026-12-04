package jp.miyavi.android.sumahoclaw.feature.terminal

import jp.miyavi.android.sumahoclaw.core.data.AppMarker
import jp.miyavi.android.sumahoclaw.core.data.TerminalBrowserHook

/** 出力の読み取りの段が見つけたもの（spec 010、data-model の `ScanEvent`）。 */
sealed interface ScanEvent {
    /** OSC 8 で文字に埋め込まれた URL と、その見えている文字。 */
    data class LinkText(val text: String, val url: String) : ScanEvent
    /** CLI がブラウザで開こうとした URL（合言葉の合うアプリの印）。 */
    data class CliOpen(val url: String) : ScanEvent
    /** シェルがプロンプトを出した（コマンドが終わった）。 */
    data object Prompt : ScanEvent
    /** ログインのコードと、同じコマンドの出力の URL（無ければ null）。 */
    data class LoginCode(val code: String, val url: String?) : ScanEvent
    /** スマホのブラウザでも終われるログインの URL（[ManualLoginUrlFinder]）。改行で続いたときは、つなぐたびに出し直す。 */
    data class LoginUrl(val url: String) : ScanEvent
}

/** 1 塊を読んだ結果。[text] はエミュレータへ渡す出力（アプリの印だけを除いたもの）。 */
data class ScanResult(val text: String, val events: List<ScanEvent>)

/**
 * Gateway からの出力を、エミュレータへ渡す前に読む段（research R5）。
 *
 * - アプリの印（OSC 7770。合言葉が合うものだけ）を取り除き、出来事にする
 * - OSC 8 の文字と URL を覚える（Termux v0.118.3 のエミュレータは OSC 8 を扱わないため。research R4）
 * - 色・移動の制御を除いた行で、ログインのコードを探す（[LoginCodeFinder]）
 *
 * アプリの印以外は 1 文字も変えずに通す。制御の並びが塊の境目で切れても読めるよう、`ESC` と OSC の途中だけを持ち越す。
 * 1 つずつ順に呼ぶ（同時に呼ばない）。
 */
class TerminalOutputScanner(@Volatile var nonce: String? = null) {
    private enum class State { NORMAL, ESC, ESC_INTERMEDIATE, CSI, OSC, OSC_ESC }

    private var state = State.NORMAL
    /** 持ち越している `ESC` か OSC の途中。 */
    private val pending = StringBuilder()
    private val line = StringBuilder()
    private var carriageReturn = false
    private var linkUrl: String? = null
    private val linkText = StringBuilder()
    private val codes = LoginCodeFinder()
    private val loginUrls = ManualLoginUrlFinder()

    fun scan(chunk: String): ScanResult {
        val out = StringBuilder(chunk.length)
        val events = mutableListOf<ScanEvent>()
        for (c in chunk) {
            when (state) {
                State.NORMAL -> if (c == ESC) {
                    pending.append(c)
                    state = State.ESC
                } else {
                    out.append(c)
                    onText(c, events)
                }
                State.ESC -> {
                    if (c == ']') {
                        pending.append(c)
                        state = State.OSC
                    } else {
                        out.append(pending).append(c)
                        pending.clear()
                        state = when (c) {
                            '[' -> State.CSI
                            '(', ')', '*', '+', '#', '%' -> State.ESC_INTERMEDIATE
                            else -> State.NORMAL
                        }
                    }
                }
                State.ESC_INTERMEDIATE -> {
                    out.append(c)
                    state = State.NORMAL
                }
                State.CSI -> {
                    out.append(c)
                    if (c.code in CSI_FINAL) state = State.NORMAL
                }
                State.OSC -> {
                    pending.append(c)
                    when {
                        c == BEL -> finishOsc(pending.length - 1, out, events)
                        c == ESC -> state = State.OSC_ESC
                        pending.length > MAX_PENDING -> giveUp(out)
                    }
                }
                State.OSC_ESC -> {
                    pending.append(c)
                    if (c == '\\') finishOsc(pending.length - 2, out, events) else giveUp(out)
                }
            }
        }
        return ScanResult(out.toString(), events)
    }

    /** 新しいコマンドの出力が始まる（プロンプトの印のあと）。ログインのコードを探し直す。 */
    fun newCommand() {
        codes.reset()
        loginUrls.reset()
    }

    /** ターミナルを開き直した。持ち越しも行も捨てる。 */
    fun reset() {
        state = State.NORMAL
        pending.clear()
        line.clear()
        carriageReturn = false
        linkUrl = null
        linkText.clear()
        codes.reset()
        loginUrls.reset()
    }

    /** OSC を読み終えた。[bodyEnd] は終わりの印の位置（`ESC ]` の後ろから、ここまでが中身）。 */
    private fun finishOsc(bodyEnd: Int, out: StringBuilder, events: MutableList<ScanEvent>) {
        val body = pending.substring(2, bodyEnd)
        when (val marker = TerminalBrowserHook.parseMarker(body, nonce)) {
            is AppMarker.Open -> events += ScanEvent.CliOpen(marker.url)
            AppMarker.Prompt -> {
                completeLine(events)
                codes.reset()
                loginUrls.reset()
                events += ScanEvent.Prompt
            }
            null -> {
                if (body.startsWith("8;")) onHyperlink(body, events)
                out.append(pending)
            }
        }
        pending.clear()
        state = State.NORMAL
    }

    /** 長すぎる・崩れた OSC は、読まずにそのまま通す。 */
    private fun giveUp(out: StringBuilder) {
        out.append(pending)
        pending.clear()
        state = State.NORMAL
    }

    /** `8 ; 引数 ; URI`。URI が空なら終わり。 */
    private fun onHyperlink(body: String, events: MutableList<ScanEvent>) {
        val uri = body.split(';', limit = 3).getOrNull(2).orEmpty()
        val open = linkUrl
        if (open != null) {
            val text = linkText.toString().trim()
            if (text.isNotEmpty()) events += ScanEvent.LinkText(text, open)
        }
        linkText.clear()
        linkUrl = uri.takeIf { it.isNotEmpty() && TerminalBrowserHook.isWebUrl(it) }
    }

    private fun onText(c: Char, events: MutableList<ScanEvent>) {
        when {
            c == '\n' -> completeLine(events)
            c == '\r' -> carriageReturn = true
            c == '\b' -> if (line.isNotEmpty()) line.setLength(line.length - 1)
            c < ' ' || c == DEL -> Unit
            else -> {
                // 改行の無い \r のあとの文字は、行の頭から書き直す（進み具合の表示など）
                if (carriageReturn) { line.clear(); carriageReturn = false }
                line.append(c)
                if (linkUrl != null && linkText.length < MAX_LINK_TEXT) linkText.append(c)
                if (line.length >= MAX_LINE) completeLine(events)
            }
        }
    }

    private fun completeLine(events: MutableList<ScanEvent>) {
        carriageReturn = false
        if (line.isEmpty()) return
        val text = line.toString()
        codes.onLine(text)?.let { events += it }
        loginUrls.onLine(text)?.let { events += it }
        line.clear()
    }

    private companion object {
        const val ESC = '\u001b'
        const val BEL = '\u0007'
        const val DEL = '\u007f'
        val CSI_FINAL = 0x40..0x7E
        const val MAX_PENDING = 8 * 1024
        const val MAX_LINE = 4_096
        const val MAX_LINK_TEXT = 512
    }
}
