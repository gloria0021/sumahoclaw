package jp.miyavi.android.sumahoclaw.feature.chat

/**
 * サイドパネルの開け閉めの触覚（AGENTS.md 2.12）。指が「開く・閉じる」を決めた瞬間に 1 回だけ鳴らす。
 *
 * - ゆっくり引く: 真ん中（離せば近い方へ戻る位置）を越えた瞬間
 * - 素早く払う: 真ん中に届く前に離しても、払いの速さで行き先が変わるので、離した瞬間（引き出しが動き出したとき）。
 *   引いているあいだにもう鳴らした行き先と同じなら、重ねて鳴らさない（1 つの出来事に 1 回）
 * - 指で触れていない動き（ボタン・戻る・会話の側を押して閉じる・初回の案内）では鳴らさない
 *
 * 描画のたびに [onFrame] へ引き出しの位置を渡し、鳴らすべきときだけ true を返す。
 */
internal class PanelGestureHaptics {
    /** 指が最後に感じた側（true = 開く側）。まだ見ていなければ null。 */
    private var felt: Boolean? = null
    private var lastOffset = Float.NaN
    private var wasAnimating = false
    /** 引き出しが止まっているあいだに位置が変わった（= 指で引いている）。 */
    private var dragged = false

    /**
     * @param openSide 今の位置が真ん中より開く側か
     * @param animating 引き出しが自分で動いているか（離したあと・ボタンで開閉）
     * @param targetOpen 動いている先が開く側か（[animating] のときだけ使う）
     */
    fun onFrame(offset: Float, openSide: Boolean, animating: Boolean, targetOpen: Boolean): Boolean {
        var play = false
        when {
            felt == null -> felt = openSide
            animating && !wasAnimating -> {
                // 動き出した。指で引いたあとなら離した瞬間で、行き先が最後に感じた側と違えば鳴らす
                if (dragged && targetOpen != felt) play = true
                felt = targetOpen
                dragged = false
            }
            !animating && wasAnimating -> {
                // 動き終わった・指でつかんで止めた。ここから新しく数える
                felt = openSide
                dragged = false
            }
            !animating && offset != lastOffset -> {
                dragged = true
                if (openSide != felt) {
                    play = true
                    felt = openSide
                }
            }
        }
        lastOffset = offset
        wasAnimating = animating
        return play
    }
}
