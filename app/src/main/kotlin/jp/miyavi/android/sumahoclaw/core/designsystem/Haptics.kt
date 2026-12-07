package jp.miyavi.android.sumahoclaw.core.designsystem

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import jp.miyavi.android.sumahoclaw.core.settings.HapticKind
import jp.miyavi.android.sumahoclaw.core.settings.HapticSettings

/**
 * 触感フィードバック（AGENTS.md 2.12）。指の下で何かが「起きた瞬間」にだけ鳴らす。普通のタップは鳴らさない（ripple で足りる）。
 *
 * 画面は `HapticFeedbackType` を直接使わず、意味の名前で呼ぶ（色・動きのトークンと同じ）。種類ごとに設定
 * （設定 → 機能 → 触感フィードバック）で切れる。強さと波形は端末の定義に任せ、端末の「タッチ時のバイブレーション」にも従う。
 */
@Stable
class AppHaptics internal constructor(
    private val feedback: HapticFeedback?,
    private val settings: State<HapticSettings>,
) {
    private var lastFrequentAt = 0L

    /** 指で引いて「離せば決まる」境目を越えた（サイドパネルの開け閉め）。 */
    fun threshold() = play(HapticKind.GESTURE, HapticFeedbackType.GestureThresholdActivate)

    /** 段のあるスライダーの段が変わった。 */
    fun detent() = play(HapticKind.DETENT, HapticFeedbackType.SegmentTick)

    /** 高速スクロールの吹き出しの見出しが変わった（細かく続く目盛り。続けて鳴りすぎないよう間引く）。 */
    fun frequentDetent() {
        val now = SystemClock.uptimeMillis()
        if (now - lastFrequentAt < FREQUENT_TICK_INTERVAL_MS) return
        lastFrequentAt = now
        play(HapticKind.DETENT, HapticFeedbackType.SegmentFrequentTick)
    }

    /** スイッチを切り替えた。 */
    fun toggle(on: Boolean) = play(HapticKind.TOGGLE, if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

    /** 1 つを選ぶ切り替えで、別のものを選んだ。 */
    fun select() = play(HapticKind.TOGGLE, HapticFeedbackType.SegmentTick)

    /** 長押しで切り替えている途中の刻み（チャット ⇔ 開発。押しているあいだ一定の間隔で鳴らし、長押しが進んでいると伝える）。 */
    fun holdTick() = play(HapticKind.TOGGLE, HapticFeedbackType.SegmentTick)

    /** 長押しで切り替わった瞬間（途中の刻みより強く、終わったと分かる）。 */
    fun holdDone() = play(HapticKind.TOGGLE, HapticFeedbackType.LongPress)

    /** 長押しでメニューが開いた。 */
    fun longPress() = play(HapticKind.LONG_PRESS, HapticFeedbackType.LongPress)

    /** 承認の確認で承認した。 */
    fun approve() = play(HapticKind.APPROVAL, HapticFeedbackType.Confirm)

    /** 承認の確認で拒否した。 */
    fun deny() = play(HapticKind.APPROVAL, HapticFeedbackType.Reject)

    /** 送って待っているあいだに応答が終わった。 */
    fun replyDone() = play(HapticKind.REPLY_DONE, HapticFeedbackType.Confirm)

    /** 操作が失敗した（送れない・保存できない）。 */
    fun failure() = play(HapticKind.FAILURE, HapticFeedbackType.Reject)

    /** 設定でその種類をオンにしたとき、どんな感触かを 1 回だけ試す（全体がオフなら鳴らさない）。 */
    fun preview(kind: HapticKind) {
        if (!settings.value.enabled) return
        feedback?.performHapticFeedback(sample(kind))
    }

    private fun play(kind: HapticKind, type: HapticFeedbackType) {
        if (settings.value.allows(kind)) feedback?.performHapticFeedback(type)
    }

    companion object {
        /** 何も鳴らさない（プレビュー・テスト用。アプリでは [ProvideAppHaptics] の下で使う）。 */
        val None = AppHaptics(null, mutableStateOf(HapticSettings()))

        private fun sample(kind: HapticKind): HapticFeedbackType = when (kind) {
            HapticKind.GESTURE -> HapticFeedbackType.GestureThresholdActivate
            HapticKind.DETENT -> HapticFeedbackType.SegmentTick
            HapticKind.TOGGLE -> HapticFeedbackType.ToggleOn
            HapticKind.LONG_PRESS -> HapticFeedbackType.LongPress
            HapticKind.APPROVAL -> HapticFeedbackType.Confirm
            HapticKind.REPLY_DONE -> HapticFeedbackType.Confirm
            HapticKind.FAILURE -> HapticFeedbackType.Reject
        }
    }
}

val LocalAppHaptics = staticCompositionLocalOf { AppHaptics.None }

/** アプリの根で 1 回だけ置く。設定は呼ぶときに読むので、設定が変わっても下の画面を作り直さない。 */
@Composable
fun ProvideAppHaptics(settings: HapticSettings, content: @Composable () -> Unit) {
    val feedback = LocalHapticFeedback.current
    val current = rememberUpdatedState(settings)
    val haptics = remember(feedback) { AppHaptics(feedback, current) }
    CompositionLocalProvider(LocalAppHaptics provides haptics, content = content)
}

/** スイッチの切り替えに触覚を添える（オン・オフで感触が違う）。 */
@Composable
fun withToggleHaptics(onChange: (Boolean) -> Unit): (Boolean) -> Unit {
    val haptics = LocalAppHaptics.current
    val latest = rememberUpdatedState(onChange)
    return remember(haptics) { { on -> haptics.toggle(on); latest.value(on) } }
}

/**
 * 段のある値の目盛り。指で動かして段が変わったときだけ鳴らす（同じ段で何度も鳴らさない）。
 * 保存の往復を待たずに比べるため、最後に鳴らした段を自分で持つ。
 */
class DetentFeedback internal constructor(private val haptics: AppHaptics, private var last: Int) {
    fun onValue(value: Int) {
        if (value == last) return
        last = value
        haptics.detent()
    }
}

@Composable
fun rememberDetentFeedback(initial: Int): DetentFeedback {
    val haptics = LocalAppHaptics.current
    return remember(haptics) { DetentFeedback(haptics, initial) }
}

/** 細かく続く目盛りの最短の間隔（これより速い連続は 1 回にまとめる）。 */
private const val FREQUENT_TICK_INTERVAL_MS = 30L
