package jp.miyavi.android.sumahoclaw.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics

/**
 * 送って待っているあいだに応答が終わったら、1 回だけ指へ知らせる（AGENTS.md 2.12。マスター承認 2026-12-06）。
 *
 * 鳴らすのは次がそろったときだけ。応答の始まりや、文字が届くたびには鳴らさない（読んでいる最中は動かさない。2.8）。
 * - この端末から送った（[sent]）あと、画面に触れていない（触れたら見ているとみなして [touched] で取り消す）
 * - 会話の画面が前面にあり、送った会話を開いたまま
 * 裏にいるときは通知の振動に任せる（二重に鳴らさない）。
 */
internal class ReplyWaiter {
    private var waiting = false

    /** 送った会話。新しいチャットは送った時点では無いので null（最初に開いた会話を送った先とみなす）。 */
    private var sessionKey: String? = null

    fun sent(key: String?) {
        waiting = true
        sessionKey = key
    }

    fun touched() {
        waiting = false
    }

    /** 開いている会話が [key] に変わった。送った先でなければ待つのをやめる。 */
    fun opened(key: String?) {
        if (!waiting || key == sessionKey) return
        if (sessionKey == null) sessionKey = key else waiting = false
    }

    /** 実行が終わった。待っていたなら true を返して待つのをやめる。 */
    fun finished(key: String?): Boolean {
        if (!waiting || key != sessionKey) return false
        waiting = false
        return true
    }
}

@Composable
internal fun rememberReplyWaiter(): ReplyWaiter = remember { ReplyWaiter() }

/** 画面に触れたら（どこでも。押す前に見る）、待つのをやめる。 */
internal fun Modifier.replyWaiterTouches(waiter: ReplyWaiter): Modifier = pointerInput(waiter) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press) waiter.touched()
        }
    }
}

/**
 * 開いている会話の実行が、実行中から止まったに変わったら鳴らす。エラーで終わったときは失敗の感触にする
 * （エラーは前の実行のものが残っていることがあるので、実行中に見ていたものから変わったときだけ）。
 */
@Composable
internal fun ReplyDoneHaptics(waiter: ReplyWaiter, sessionKey: String?, running: Boolean, error: String?) {
    val haptics = LocalAppHaptics.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(Triple(sessionKey, running, error))
    LaunchedEffect(waiter, haptics, lifecycle) {
        var previousKey: String? = null
        var wasRunning = false
        var errorWhileRunning: String? = null
        snapshotFlow { current }.collect { (key, run, err) ->
            if (key != previousKey) {
                waiter.opened(key)
                previousKey = key
                wasRunning = run
                errorWhileRunning = err
                return@collect
            }
            if (run && !wasRunning) errorWhileRunning = err
            if (wasRunning && !run && waiter.finished(key) && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                if (err != null && err != errorWhileRunning) haptics.failure() else haptics.replyDone()
            }
            wasRunning = run
        }
    }
}
