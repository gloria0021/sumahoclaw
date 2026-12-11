package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.ReactionSummary
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassDropdownMenu
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing

/**
 * 会話のメッセージへのリアクション（マスター指定 2026-12-08。Control UI のリアクションに倣う）。
 * メッセージの下の行に 1 つだけ置く: 付いていなければ顔のアイコン、付いていればその絵文字（背景なし）。
 * 押すとガラスのメニューに選べる絵文字（[REACTION_CHOICES]）が横に並び、選ぶと付け替える（1 つのメッセージに 1 つ）。
 * Gateway の `session.reactions.set` で付け外しし、付けたことはエージェントにも届く
 */
class MessageReactions(val byMessage: Map<String, List<ReactionSummary>>, val pick: (messageId: String, emoji: String) -> Unit)

/** 会話の画面が渡す。無ければ（Gateway が対応していない）出さない。 */
val LocalReactions = compositionLocalOf<MessageReactions?> { null }

/** 選べるリアクション（見た・対応中。マスター指定 2026-12-08。要るなら増やす）。 */
val REACTION_CHOICES = listOf("✅", "⏳")

/** 絵文字の異体字セレクタ（U+FE0F）を除いて比べる（Control UI などで付けた「⏳️」と「⏳」を同じに扱う）。 */
fun sameReaction(a: String, b: String): Boolean = a.replace("️", "") == b.replace("️", "")

/** 記録の id が無い（仮の id の）メッセージには付けられない。 */
private val FALLBACK_MESSAGE_ID = Regex("i\\d+-\\d+")

/**
 * メッセージの下の 1 行に置くリアクション。ほかの操作と同じ 48dp の 1 つ分だけを使い、行を折り返させない
 * （マスター指摘 2026-12-08: チップとボタンを並べると 2 行目に落ち、チップの濃い丸の背景も重かった）
 */
@Composable
fun MessageReactionControls(messageId: String, tint: Color, modifier: Modifier = Modifier) {
    val reactions = LocalReactions.current ?: return
    if (FALLBACK_MESSAGE_ID.matches(messageId)) return
    val current = reactions.byMessage[messageId].orEmpty().firstOrNull()?.emoji
    var picking by remember(messageId) { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { picking = true }) {
            if (current == null) {
                Icon(
                    painterResource(R.drawable.ic_huge_smile_plus),
                    contentDescription = stringResource(R.string.chat_reaction_add_cd),
                    tint = tint,
                    modifier = Modifier.size(Dimens.smallIcon),
                )
            } else {
                val label = stringResource(R.string.chat_reaction_change_cd, current)
                Text(current, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { contentDescription = label })
            }
        }
        ReactionMenu(reactions, messageId, current, expanded = picking) { picking = false }
    }
}

/** 選べる絵文字を横に並べたガラスのメニュー。選ぶと付け替え、付いているものを選ぶと外す。 */
@Composable
private fun ReactionMenu(reactions: MessageReactions, messageId: String, current: String?, expanded: Boolean, onDismiss: () -> Unit) {
    GlassDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Row(
            Modifier.padding(horizontal = Spacing.s),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            REACTION_CHOICES.forEach { emoji ->
                val on = current != null && sameReaction(current, emoji)
                val label = stringResource(if (on) R.string.chat_reaction_remove_cd else R.string.chat_reaction_pick_cd, emoji)
                ReactionChoice(emoji, selected = on, label = label) {
                    onDismiss()
                    reactions.pick(messageId, emoji)
                }
            }
        }
    }
}

/**
 * 応答の吹き出し 1 つ分のリアクション（マスター指定 2026-12-08）。つながった応答では下の 1 行が最後にしかないので、途中の吹き出しにも付けられるようにする。
 * - 吹き出しの文字を長押しして出るメニュー（コピー・プロンプトに入力）に「リアクション」を足し、選ぶと吹き出しの所に絵文字のメニューを出す
 *   （長押しは文字の選択が受けるので、吹き出しに別の長押しを付けない）
 * - [badge] のとき（下の 1 行を出さない吹き出し）、付いているリアクションを吹き出しの右下の角に絵文字で出す。押すと同じメニュー
 */
@Composable
internal fun BubbleReactions(messageId: String, badge: Boolean, content: @Composable () -> Unit) {
    val reactions = LocalReactions.current
    if (reactions == null || FALLBACK_MESSAGE_ID.matches(messageId)) return content()
    val current = reactions.byMessage[messageId].orEmpty().firstOrNull()?.emoji
    var picking by remember(messageId) { mutableStateOf(false) }
    val label = stringResource(R.string.chat_reaction_menu_label)
    Box(
        Modifier.appendTextContextMenuComponents {
            item(key = ReactionKey, label = label) {
                close()
                picking = true
            }
        },
    ) {
        content()
        if (badge && current != null) {
            val cd = stringResource(R.string.chat_reaction_change_cd, current)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(Dimens.compactTouchTarget)
                    .clip(CircleShape)
                    .clickable { picking = true }
                    .semantics { contentDescription = cd },
                contentAlignment = Alignment.Center,
            ) { Text(current, style = MaterialTheme.typography.titleSmall) }
        }
        // 吹き出しの右下から開く
        Box(Modifier.align(Alignment.BottomEnd)) {
            ReactionMenu(reactions, messageId, current, expanded = picking) { picking = false }
        }
    }
}

private object ReactionKey

/** メニューの中の絵文字 1 つ（48dp の丸。付いているものは、押したときと同じ薄い面を敷く）。 */
@Composable
private fun ReactionChoice(emoji: String, selected: Boolean, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        // M3 の押した状態の層と同じ濃さ（onSurface の 12%）。濃い色の丸は重いので使わない
        color = if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = SELECTED_LAYER_ALPHA) else Color.Transparent,
        shape = CircleShape,
        modifier = Modifier
            .size(Dimens.minTouchTarget)
            .semantics { contentDescription = label; this.selected = selected },
    ) {
        Box(contentAlignment = Alignment.Center) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
    }
}

private const val SELECTED_LAYER_ALPHA = 0.12f
