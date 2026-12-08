package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
 * メッセージの下の行に、付いているリアクションのチップと、絵文字を選ぶボタン（顔のアイコン）。ボタンを押すとガラスのメニューに
 * 選べる絵文字（[REACTION_CHOICES]）が横に並び、押すと付け外しする。Gateway の `session.reactions.set` で付け外しし、
 * 付けたことはエージェントにも届く
 */
class MessageReactions(val byMessage: Map<String, List<ReactionSummary>>, val toggle: (messageId: String, emoji: String) -> Unit)

/** 会話の画面が渡す。無ければ（Gateway が対応していない）出さない。 */
val LocalReactions = compositionLocalOf<MessageReactions?> { null }

/** 選べるリアクション（見た・対応中。マスター指定 2026-12-08。要るなら増やす）。 */
val REACTION_CHOICES = listOf("✅", "⏳")

/** 絵文字の異体字セレクタ（U+FE0F）を除いて比べる（Control UI などで付けた「⏳️」と「⏳」を同じに扱う）。 */
fun sameReaction(a: String, b: String): Boolean = a.replace("️", "") == b.replace("️", "")

/** 記録の id が無い（仮の id の）メッセージには付けられない。 */
private val FALLBACK_MESSAGE_ID = Regex("i\\d+-\\d+")

/** メッセージの下の 1 行に置く、付いているリアクションのチップと、絵文字を選ぶボタン。 */
@Composable
fun MessageReactionControls(messageId: String, tint: Color, modifier: Modifier = Modifier) {
    val reactions = LocalReactions.current ?: return
    if (FALLBACK_MESSAGE_ID.matches(messageId)) return
    val current = reactions.byMessage[messageId].orEmpty()
    var picking by remember(messageId) { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        // 付いているリアクション（ほかの画面で付けたものも出す）。押すと外す
        current.forEach { reaction ->
            val removeLabel = stringResource(R.string.chat_reaction_remove_cd, reaction.emoji)
            ReactionChip(reaction.emoji, reaction.count, selected = true, label = removeLabel) { reactions.toggle(messageId, reaction.emoji) }
        }
        Box {
            IconButton(onClick = { picking = true }) {
                Icon(
                    painterResource(R.drawable.ic_huge_smile),
                    contentDescription = stringResource(R.string.chat_reaction_add_cd),
                    tint = tint,
                    modifier = Modifier.size(Dimens.smallIcon),
                )
            }
            GlassDropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                Row(
                    Modifier.padding(horizontal = Spacing.s),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    REACTION_CHOICES.forEach { emoji ->
                        val on = current.any { sameReaction(it.emoji, emoji) }
                        val label = stringResource(if (on) R.string.chat_reaction_remove_cd else R.string.chat_reaction_pick_cd, emoji)
                        ReactionChoice(emoji, selected = on, label = label) {
                            picking = false
                            reactions.toggle(messageId, current.firstOrNull { sameReaction(it.emoji, emoji) }?.emoji ?: emoji)
                        }
                    }
                }
            }
        }
    }
}

/** 付いているリアクションのチップ（`secondaryContainer`、full、32dp。2 人以上なら数も）。 */
@Composable
private fun ReactionChip(emoji: String, count: Int, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = Dimens.minTouchTarget), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = CircleShape,
            modifier = Modifier
                .heightIn(min = Dimens.compactTouchTarget)
                .widthIn(min = Dimens.compactTouchTarget)
                .semantics { contentDescription = label; this.selected = selected },
        ) {
            Row(
                Modifier.padding(horizontal = Spacing.s),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(emoji, style = MaterialTheme.typography.labelLarge)
                if (count > 1) Text(count.toString(), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** メニューの中の絵文字 1 つ（48dp の丸。付いていれば `secondaryContainer` で塗る）。 */
@Composable
private fun ReactionChoice(emoji: String, selected: Boolean, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        shape = CircleShape,
        modifier = Modifier
            .size(Dimens.minTouchTarget)
            .semantics { contentDescription = label; this.selected = selected },
    ) {
        Box(contentAlignment = Alignment.Center) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
    }
}
