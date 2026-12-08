package jp.miyavi.android.sumahoclaw.feature.chat.message

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.LearnedAction
import jp.miyavi.android.sumahoclaw.core.data.SystemNotice
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.LocalAppHaptics
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.expandEnter
import jp.miyavi.android.sumahoclaw.core.designsystem.shrinkExit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 学習の知らせを元に戻す操作（会話の画面が渡す。`skills.workshop.undo`）。戻せた・すでに戻してあったら返り、失敗は例外。
 * 渡されていなければ「元に戻す」を出さない。
 */
val LocalSkillUndo = staticCompositionLocalOf<(suspend (agentId: String, runId: String) -> Unit)?> { null }

private enum class UndoState { IDLE, UNDOING, DONE, FAILED }

/**
 * Skill Workshop がスキルを学習した知らせ（マスター指定 2026-12-08。Control UI の「学習済み」の行に倣う）。
 * リセット・圧縮と同じく、線のあいだに 1 行で出す: 電球・「学習済み」・変え方とスキルの名前・「元に戻す」。
 * 説明があれば、行を押すと下に開く。吹き出しにはしない
 */
@Composable
internal fun SkillLearnedNotice(notice: SystemNotice.SkillsLearned, modifier: Modifier = Modifier) {
    val undo = LocalSkillUndo.current
    val haptics = LocalAppHaptics.current
    val scope = rememberCoroutineScope()
    var state by rememberSaveable(notice.runId) { mutableStateOf(UndoState.IDLE) }
    var expanded by rememberSaveable(notice.runId) { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val summaries = notice.skills.filter { it.summary != null }
    val actionLabels = LearnedAction.entries.associateWith { stringResource(it.label()) }
    val skillsText = notice.skills.joinToString("、") { "${actionLabels.getValue(it.action)} ${it.name}" }
    val label = stringResource(R.string.chat_skill_learned_label)

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.compactTouchTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            HorizontalDivider(Modifier.weight(1f))
            Row(
                Modifier
                    .weight(LABEL_WEIGHT, fill = false)
                    .heightIn(min = Dimens.compactTouchTarget)
                    .then(
                        if (summaries.isEmpty()) Modifier else Modifier.clip(MaterialTheme.shapes.medium).clickable(
                            onClickLabel = stringResource(if (expanded) R.string.chat_notice_hide else R.string.chat_notice_show),
                        ) { expanded = !expanded },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                Icon(painterResource(R.drawable.ic_huge_bulb), contentDescription = null, tint = color, modifier = Modifier.size(Spacing.l))
                Text(
                    "$label · $skillsText",
                    style = MaterialTheme.typography.labelMedium,
                    color = color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (undo != null) {
                val busy = state == UndoState.UNDOING
                Row(
                    Modifier
                        .heightIn(min = Dimens.compactTouchTarget)
                        .clip(MaterialTheme.shapes.medium)
                        .then(
                            if (state == UndoState.IDLE || state == UndoState.FAILED) Modifier.clickable {
                                state = UndoState.UNDOING
                                scope.launch {
                                    state = try {
                                        undo(notice.agentId, notice.runId)
                                        UndoState.DONE
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        haptics.failure()
                                        UndoState.FAILED
                                    }
                                }
                            } else Modifier,
                        )
                        .padding(horizontal = Spacing.s)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    when {
                        busy -> CircularProgressIndicator(Modifier.size(Dimens.runningIndicator), color = color, strokeWidth = Dimens.runningIndicatorStroke)
                        state == UndoState.DONE -> Icon(painterResource(R.drawable.ic_huge_check), contentDescription = null, tint = color, modifier = Modifier.size(Spacing.l))
                        else -> Icon(painterResource(R.drawable.ic_huge_undo), contentDescription = null, tint = color, modifier = Modifier.size(Spacing.l))
                    }
                    Text(
                        stringResource(
                            when (state) {
                                UndoState.IDLE, UndoState.FAILED -> R.string.chat_skill_learned_undo
                                UndoState.UNDOING -> R.string.chat_skill_learned_undoing
                                UndoState.DONE -> R.string.chat_skill_learned_undone
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                        maxLines = 1,
                    )
                }
            }
            HorizontalDivider(Modifier.weight(1f))
        }
        if (state == UndoState.FAILED) {
            Text(
                stringResource(R.string.chat_skill_learned_undo_failed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        if (summaries.isNotEmpty()) {
            AnimatedVisibility(visible = expanded, enter = expandEnter(), exit = shrinkExit()) {
                Column(Modifier.padding(top = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    summaries.forEach { skill ->
                        Text(
                            "${skill.name}: ${skill.summary}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = color,
                        )
                    }
                }
            }
        }
    }
}

private fun LearnedAction.label(): Int = when (this) {
    LearnedAction.CREATED -> R.string.chat_skill_learned_created
    LearnedAction.UPDATED -> R.string.chat_skill_learned_updated
    LearnedAction.ARCHIVED -> R.string.chat_skill_learned_archived
    LearnedAction.RESTORED -> R.string.chat_skill_learned_restored
}

/** 学習済みの一言は、元に戻すより広く取る（線は残す）。 */
private const val LABEL_WEIGHT = 4f
