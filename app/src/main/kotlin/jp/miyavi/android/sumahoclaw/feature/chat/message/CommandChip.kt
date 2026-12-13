package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.BaselineShift
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens

/**
 * 利用者のメッセージの頭のスラッシュコマンド（マスター指定 2026-12-13）。[name] は `/` を除いた打ったままの名前、[args] はその後ろ（無ければ空）。
 */
internal data class CommandHead(val name: String, val args: String)

/**
 * 文の頭が `/名前` で、その名前がそのエージェントのコマンド（[names]。小文字の名前と別名）にあるときだけコマンドとみなす。
 * `/home/mi/...` のようなパスや、知らない名前はコマンドにしない。
 */
internal fun commandHead(text: String, names: Set<String>): CommandHead? {
    if (names.isEmpty() || !text.startsWith("/")) return null
    val end = text.indexOfFirst(Char::isWhitespace).let { if (it < 0) text.length else it }
    val name = text.substring(1, end)
    if (name.isEmpty() || name.lowercase() !in names) return null
    return CommandHead(name, text.substring(end).trim())
}

/** 今の会話のエージェントのコマンドの名前（小文字。別名を含む）。まだ読んでいなければ空（コマンドの形にしない）。 */
internal val LocalCommandNames = compositionLocalOf { emptySet<String>() }

/**
 * コマンド名の前に置く文字（左右の余白の代わりの半角の空白。面の左右の余白になる）と、引数とのあいだの空白。
 * 面は本文と同じ行に描くので、字の高さも並びも本文とそろう（別の部品として置くと縦がずれた）。
 */
internal fun commandPrefix(name: String, hasArgs: Boolean): String = "$COMMAND_PAD$name$COMMAND_PAD" + if (hasArgs) " " else ""

/** [commandPrefix] のうち、面を塗る文字の数。 */
internal fun commandChipLength(name: String): Int = name.length + 2

/**
 * コマンド名の字。本文より一回り小さく（面の上下に余白を作る）、テーマの色。小さくしたぶん下に寄って見えるので、字の大きさの割合だけ上げて
 * 面の真ん中に置く（マスター指定 2026-12-13）。
 */
@Composable
internal fun commandSpanStyle(): SpanStyle = SpanStyle(
    color = MaterialTheme.colorScheme.primary,
    fontSize = MaterialTheme.typography.bodyMedium.fontSize,
    baselineShift = BaselineShift(COMMAND_BASELINE_SHIFT),
)

/** コマンド名の面の色（会話の背景の色で吹き出しをくり抜いたように見せる）。 */
@Composable
internal fun commandChipColor(): Color = MaterialTheme.colorScheme.surface

/** コマンド名の面の形（角 4dp。マスター指定 2026-12-13）。 */
@Composable
internal fun commandChipShape(): Shape = MaterialTheme.shapes.extraSmall

/**
 * 文の先頭 [length] 文字の後ろに面を塗る。面は行の高さから上下 [Dimens.hairline] だけ内側。折り返して 2 行にまたがるときは塗らない。
 */
internal fun DrawScope.drawCommandChip(layout: TextLayoutResult, length: Int, color: Color, shape: Shape) {
    if (length <= 0 || layout.layoutInput.text.length < length) return
    val line = layout.getLineForOffset(0)
    if (layout.getLineForOffset(length - 1) != line) return
    val left = layout.getBoundingBox(0).left
    val right = layout.getBoundingBox(length - 1).right
    val inset = Dimens.hairline.toPx()
    val top = layout.getLineTop(line) + inset
    val bottom = layout.getLineBottom(line) - inset
    if (right <= left || bottom <= top) return
    val outline = shape.createOutline(Size(right - left, bottom - top), layoutDirection, this)
    translate(left, top) { drawOutline(outline, color) }
}

private const val COMMAND_PAD = ' '

/** コマンド名の字を上げる割合（字の大きさに対して）。小さい字が行の下に寄るぶんを戻し、面の真ん中に置く。 */
private const val COMMAND_BASELINE_SHIFT = 0.18f
