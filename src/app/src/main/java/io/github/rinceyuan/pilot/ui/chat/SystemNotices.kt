package io.github.rinceyuan.pilot.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rinceyuan.pilot.ui.GhColors

/** A `<system_notification>` the CLI prepended to the user's message (a background command or agent finished). */
internal data class SystemNotice(
    val summary: String,
    val detail: String,
    val isFailure: Boolean,
    val kind: SystemNoticeKind = SystemNoticeKind.OTHER,
    val isSuccess: Boolean = false
)

internal enum class SystemNoticeKind { SHELL, AGENT, OTHER }

internal data class UserTextWithNotices(val notices: List<SystemNotice>, val text: String)

private val NOTICE_BLOCK = Regex("""<system_notification>\s*(.*?)\s*</system_notification>""", RegexOption.DOT_MATCHES_ALL)
private val SHELL_NOTICE = Regex("""Shell command "(.+?)" \(shellId: [^)]*\) (.+)""", RegexOption.DOT_MATCHES_ALL)
private val AGENT_NOTICE = Regex("""Agent "(.+?)"(?: \([^)]*\))? (.+)""", RegexOption.DOT_MATCHES_ALL)
private val FAILURE_HINT = Regex("""fail|error|exit code [1-9]|non-zero|timed out""", RegexOption.IGNORE_CASE)

/**
 * Copilot CLI hands pending system notifications to the model by prepending them to the next user message, so they
 * are part of that message's text. Splits them out so the bubble shows only what the user typed.
 */
internal fun splitSystemNotices(userText: String): UserTextWithNotices {
    if (!userText.contains("<system_notification>")) return UserTextWithNotices(emptyList(), userText)
    val notices = NOTICE_BLOCK.findAll(userText).map { describeSystemNotice(it.groupValues[1]) }.toList()
    return UserTextWithNotices(notices, NOTICE_BLOCK.replace(userText, "").trim())
}

internal fun describeSystemNotice(raw: String): SystemNotice {
    val detail = raw.trim()
    SHELL_NOTICE.matchEntire(detail)?.let { m ->
        val name = m.groupValues[1]
        val outcome = m.groupValues[2]
        val succeeded = outcome.contains("completed successfully", ignoreCase = true)
        val failed = !succeeded && FAILURE_HINT.containsMatchIn(outcome)
        val summary = when {
            succeeded -> "后台命令「$name」已完成"
            failed -> "后台命令「$name」失败"
            else -> "后台命令「$name」已结束"
        }
        return SystemNotice(summary, detail, failed, SystemNoticeKind.SHELL, succeeded)
    }
    AGENT_NOTICE.matchEntire(detail)?.let { m ->
        val name = m.groupValues[1]
        val outcome = m.groupValues[2]
        val failed = FAILURE_HINT.containsMatchIn(outcome)
        val done = !failed && (outcome.contains("finished", ignoreCase = true) || outcome.contains("idle", ignoreCase = true))
        val summary = when {
            failed -> "子 agent「$name」出错"
            done -> "子 agent「$name」已完成"
            else -> "子 agent「$name」有新状态"
        }
        return SystemNotice(summary, detail, failed, SystemNoticeKind.AGENT, done)
    }
    val failed = FAILURE_HINT.containsMatchIn(detail)
    return SystemNotice(detail.lineSequence().firstOrNull().orEmpty().take(60), detail, failed)
}

/**
 * The notices above the user's bubble, styled like a tool step: a full-width card with a status icon, a title and a
 * chevron; tap to show the original text. Used to be a small right-aligned 11 sp line with an emoji that looked like
 * part of the user's message.
 */
@Composable
internal fun SystemNoticesRow(notices: List<SystemNotice>, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    var expanded by rememberSaveable(notices) { mutableStateOf(false) }
    val anyFailure = remember(notices) { notices.any { it.isFailure } }
    val single = notices.singleOrNull()
    val tint = when {
        anyFailure -> GhColors.Yellow
        notices.all { it.isSuccess } -> GhColors.Green
        else -> GhColors.TextSecondary
    }
    val icon = when {
        anyFailure -> Icons.Default.Error
        single?.kind == SystemNoticeKind.SHELL -> Icons.Default.Terminal
        single?.kind == SystemNoticeKind.AGENT -> Icons.Default.SmartToy
        else -> Icons.Default.Notifications
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        colors = CardDefaults.cardColors(
            containerColor = if (anyFailure) GhColors.Yellow.copy(alpha = 0.06f) else GhColors.SurfaceVariant.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, if (anyFailure) GhColors.Yellow.copy(alpha = 0.45f) else GhColors.Border),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = single?.summary ?: "${notices.size} 条系统通知",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = GhColors.TextPrimary,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (single != null) "系统通知" else notices.joinToString("；") { it.summary },
                        style = MaterialTheme.typography.bodySmall,
                        color = GhColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = GhColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    notices.forEach { notice ->
                        if (single == null) {
                            Text(
                                text = notice.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (notice.isFailure) GhColors.Yellow else GhColors.TextSecondary
                            )
                        }
                        SelectionContainer {
                            Text(
                                text = notice.detail,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = GhColors.TextSecondary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(GhColors.Bg, RoundedCornerShape(6.dp))
                                    .padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
