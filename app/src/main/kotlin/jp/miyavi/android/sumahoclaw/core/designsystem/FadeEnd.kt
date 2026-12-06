package jp.miyavi.android.sumahoclaw.core.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

/**
 * 1 行の文字が入りきらないときだけ、右端の [width] を透明へ溶かして切る（省略記号にしない）。
 * 文字は `maxLines = 1`・`softWrap = false`・`TextOverflow.Clip` にし、`onTextLayout` の `hasVisualOverflow` を [overflow] で渡す。
 * [overflow] は描くときに読む（はみ出しが変わっても組み直さない）。
 */
fun Modifier.fadeEndOnOverflow(overflow: () -> Boolean, width: Dp = Spacing.xl): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (overflow()) {
            val fade = width.toPx().coerceAtMost(size.width)
            drawRect(
                brush = Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - fade, endX = size.width),
                blendMode = BlendMode.DstIn,
            )
        }
    }
