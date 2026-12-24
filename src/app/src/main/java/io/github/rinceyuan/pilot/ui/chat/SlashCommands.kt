package io.github.rinceyuan.pilot.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rinceyuan.pilot.ui.GhColors

enum class SlashCommandAction {
    INSERT_PROMPT,
    OPEN_DIFF,
    OPEN_MODEL
}

data class SlashCommandItem(
    val command: String,
    val title: String,
    val description: String,
    val promptTemplate: String = "",
    val action: SlashCommandAction = SlashCommandAction.INSERT_PROMPT
)

val DefaultSlashCommands: List<SlashCommandItem> = listOf(
    SlashCommandItem(
        command = "/plan",
        title = "制定方案",
        description = "先输出实现计划与改动清单，不直接改代码",
        promptTemplate = "请先制定详细的实现方案和改动清单，先不要修改代码，等我确认后再动手。"
    ),
    SlashCommandItem(
        command = "/test",
        title = "运行测试",
        description = "执行相关单元测试并定位/修复失败项",
        promptTemplate = "请运行相关单元测试并回报完整结果，如有失败请直接定位根因并修复。"
    ),
    SlashCommandItem(
        command = "/review",
        title = "代码审查",
        description = "检查当前 git diff 并按严重程度列问题",
        promptTemplate = "请对当前工作区的 git diff 做一次严格的代码审查，按严重程度列出问题与修复建议。"
    ),
    SlashCommandItem(
        command = "/fix",
        title = "排查修复",
        description = "定位报错根因并给出最小化修复",
        promptTemplate = "请排查以下报错的根因并给出最小化修复方案，修完跑测试验证：\n"
    ),
    SlashCommandItem(
        command = "/status",
        title = "进展汇总",
        description = "总结当前改动、验证结果与剩余事项",
        promptTemplate = "请简要总结当前任务进展、已改动的文件、测试验证结果以及剩余事项。"
    ),
    SlashCommandItem(
        command = "/explain",
        title = "原理解释",
        description = "结合源码解释实现逻辑与边界条件",
        promptTemplate = "请结合源码详细解释这部分的实现逻辑和关键边界条件：\n"
    ),
    SlashCommandItem(
        command = "/compact",
        title = "压缩上下文",
        description = "向宿主机 Copilot CLI 发送 /compact 压缩上下文",
        promptTemplate = "/compact"
    ),
    SlashCommandItem(
        command = "/diff",
        title = "查看代码变更",
        description = "打开当前会话的 Diff 变更预览",
        action = SlashCommandAction.OPEN_DIFF
    ),
    SlashCommandItem(
        command = "/model",
        title = "切换模型",
        description = "打开模型 / 思考深度 / 上下文窗口设置",
        action = SlashCommandAction.OPEN_MODEL
    )
)

internal fun filterSlashCommands(
    input: String,
    commands: List<SlashCommandItem> = DefaultSlashCommands
): List<SlashCommandItem> {
    if (!input.startsWith("/") || input.contains(' ') || input.contains('\n')) {
        return emptyList()
    }
    val query = input.removePrefix("/").trim().lowercase()
    if (query.isEmpty()) return commands
    return commands.filter { item ->
        item.command.removePrefix("/").lowercase().contains(query) ||
            item.title.lowercase().contains(query) ||
            item.description.lowercase().contains(query)
    }
}

@Composable
internal fun SlashCommandPanel(
    commands: List<SlashCommandItem>,
    onSelect: (SlashCommandItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (commands.isEmpty()) return
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
        color = GhColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, GhColors.Primary.copy(alpha = 0.45f)),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 216.dp)
                .verticalScroll(rememberScrollState())
        ) {
            commands.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = GhColors.Border.copy(alpha = 0.5f))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(item) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    Surface(
                        color = GhColors.Primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = item.command,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = GhColors.Primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = GhColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.description,
                            fontSize = 11.sp,
                            color = GhColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
