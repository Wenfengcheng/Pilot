package io.github.rinceyuan.pilot.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object GhColors {
    val Bg = Color(0xFF0D1117)
    val Surface = Color(0xFF161B22)
    val SurfaceVariant = Color(0xFF21262D)
    val Border = Color(0xFF30363D)
    val Primary = Color(0xFF58A6FF)
    val PrimaryContainer = Color(0xFF1F3A5F)
    val Green = Color(0xFF3FB950)
    val Yellow = Color(0xFFD29922)
    val Red = Color(0xFFF85149)
    /** Finished-but-unread sessions (GitHub's "done" purple), distinct from running green. */
    val Purple = Color(0xFFA371F7)
    val TextPrimary = Color(0xFFE6EDF3)
    val TextSecondary = Color(0xFF8B949E)
    val UserBubble = Color(0xFF1F6FEB)
}

private val GitHubDarkColorScheme = darkColorScheme(
    primary = GhColors.Primary,
    onPrimary = Color(0xFF0D1117),
    primaryContainer = GhColors.PrimaryContainer,
    onPrimaryContainer = GhColors.TextPrimary,
    secondary = GhColors.Green,
    onSecondary = Color(0xFF0D1117),
    background = GhColors.Bg,
    onBackground = GhColors.TextPrimary,
    surface = GhColors.Surface,
    onSurface = GhColors.TextPrimary,
    surfaceVariant = GhColors.SurfaceVariant,
    onSurfaceVariant = GhColors.TextSecondary,
    outline = GhColors.Border,
    error = GhColors.Red,
    onError = Color.White
)

@Composable
fun PilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GitHubDarkColorScheme,
        content = content
    )
}
