package io.github.rinceyuan.pilot.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.rinceyuan.pilot.network.LiveSessionState
import io.github.rinceyuan.pilot.ui.GhColors
import java.util.Locale

/** AI credits used by this session and the account's `auto` tiers (with promo / availability). */
@Composable
internal fun SessionCreditsAndTiersSection(
    liveState: LiveSessionState,
    onSelectAutoTier: (String?) -> Unit = {}
) {
    val credits = liveState.sessionCredits
    val quota = liveState.premiumQuota
    val tiers = liveState.autoTiers?.tiers?.filter { it.pickerVisible }.orEmpty()
    if (credits == null && quota == null && tiers.isEmpty()) return
    Surface(
        color = GhColors.Bg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, GhColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            quota?.let { q ->
                val low = !q.unlimited && (q.percentRemaining ?: 100.0) < 10.0
                Text(
                    text = formatPremiumQuota(q),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (low) GhColors.Yellow else GhColors.TextPrimary
                )
            }
            credits?.let { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "本会话已用 AI 点数：${c.credits?.let(::formatCredits) ?: "—"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = GhColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    when (c.aiCreditsStatus) {
                        "partial" -> "部分统计"
                        "unavailable" -> "暂不可用"
                        else -> null
                    }?.let { Text(it, fontSize = 11.sp, color = GhColors.TextSecondary) }
                }
            }
            if (tiers.isNotEmpty()) {
                val isAuto = liveState.selectedModelId == "auto"
                val defaultTier = liveState.autoTiers?.defaultTier
                val selected = liveState.selectedAutoTier
                    ?: liveState.effectiveAutoTier?.takeIf { e -> e != "default" && tiers.any { it.id == e } }
                    ?: defaultTier
                val effective = liveState.effectiveAutoTier?.let { e -> tiers.firstOrNull { it.id == e }?.displayName ?: e }
                Text(
                    text = "Auto 档位" + (effective?.let { "（当前生效：$it）" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = GhColors.TextPrimary
                )
                if (!isAuto) {
                    Text("模型选为 auto 时可切换档位", fontSize = 11.sp, color = GhColors.TextSecondary)
                }
                tiers.forEach { tier ->
                    val isSelected = isAuto && tier.id == selected
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) GhColors.Primary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable(enabled = isAuto && tier.enabled) {
                                onSelectAutoTier(tier.id)
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isAuto) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null,
                                    enabled = tier.enabled,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = tier.displayName + if (tier.id == defaultTier) "（默认）" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (tier.enabled) GhColors.TextPrimary else GhColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            tier.discountPercent?.takeIf { it > 0 }?.let {
                                Text("${it}% off", fontSize = 11.sp, color = GhColors.Green)
                            }
                            if (!tier.enabled) Text("不可用", fontSize = 11.sp, color = GhColors.Yellow)
                        }
                        val detail = listOfNotNull(
                            tier.description.takeIf { it.isNotBlank() },
                            tier.promoMessage?.takeIf { it.isNotBlank() && tier.showPromoBanner },
                            (tier.statusMessage ?: tier.disabledReason)?.takeIf { !tier.enabled && it.isNotBlank() }
                        ).joinToString(" · ")
                        if (detail.isNotBlank()) Text(detail, fontSize = 11.sp, color = GhColors.TextSecondary)
                    }
                }
            }
        }
    }
}

internal fun formatPremiumQuota(q: io.github.rinceyuan.pilot.data.PremiumQuota): String = buildString {
    append(if (q.tokenBased) "账号 AI 点数额度：" else "Premium 请求：")
    if (q.unlimited) {
        append("不限量")
        return@buildString
    }
    append("剩余 ")
    val pct = q.percentRemaining?.let { String.format(Locale.US, "%.0f%%", it) }
    // Token-based quantities are in an internal credit unit; the percentage is what is meaningful there.
    val counts = if (q.tokenBased && pct != null) null else if (q.remaining != null && (q.entitlement ?: 0.0) > 0.0) {
        "${q.remaining.toLong()}/${q.entitlement!!.toLong()}"
    } else q.remaining?.toLong()?.toString()
    append(listOfNotNull(pct, counts?.let { if (pct != null) "（$it）" else it }).joinToString(""))
    q.resetAt?.let { Regex("""(\d{4})-(\d{2})-(\d{2})""").find(it) }?.let { m ->
        append(" · ${m.groupValues[2].toInt()}/${m.groupValues[3].toInt()} 重置")
    }
    q.overageCount?.takeIf { it > 0 }?.let { append(" · 已超额 ${it.toLong()}") }
}

private fun formatCredits(v: Double): String = when {
    v >= 100 -> String.format(Locale.US, "%.0f", v)
    v >= 1 -> String.format(Locale.US, "%.2f", v)
    else -> String.format(Locale.US, "%.3f", v)
}
