package io.github.rinceyuan.pilot.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/**
 * Shared low-frequency (~5 FPS) animation clock for all indeterminate progress indicators.
 *
 * Replaces Material 3's 90/120 Hz [androidx.compose.animation.core.rememberInfiniteTransition]
 * spinners so long-running Copilot turns no longer pin LTPO displays at max refresh rate or burn
 * ~30% CPU in MainThread + RenderThread + SurfaceFlinger.
 *
 * - Runs only while at least one indicator is visible in [Lifecycle.State.STARTED].
 * - Synchronizes all visible spinners onto a single tick so N concurrent spinners still render
 *   at most 5 FPS total.
 * - Callers read [State.value] strictly inside [Canvas] draw scope (with an isolated
 *   [graphicsLayer]), avoiding any parent recomposition or relayout.
 */
internal object LowPowerAnimationClock {
    const val TICK_INTERVAL_MS: Long = 200L
    const val SPINNER_STEP_COUNT: Int = 8
    const val LINEAR_STEP_COUNT: Int = 10

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val stepFlow: StateFlow<Int> = flow {
        var step = 0
        while (true) {
            delay(TICK_INTERVAL_MS)
            step = (step + 1) and 0x7FFF_FFFF
            emit(step)
        }
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L),
        initialValue = 0
    )

    fun spinnerStartAngleDegrees(step: Int): Float =
        ((step and 0x7FFF_FFFF) % SPINNER_STEP_COUNT) * (360f / SPINNER_STEP_COUNT) - 90f

    const val BREATH_STEP_COUNT: Int = 10

    /** Triangle wave over [BREATH_STEP_COUNT] ticks (2 s at 5 FPS) between [minAlpha] and 1. */
    fun breathingAlpha(step: Int, minAlpha: Float = 0.3f): Float {
        val phase = (step and 0x7FFF_FFFF) % BREATH_STEP_COUNT
        val half = BREATH_STEP_COUNT / 2
        val t = if (phase <= half) phase.toFloat() / half else (BREATH_STEP_COUNT - phase).toFloat() / half
        return minAlpha + (1f - minAlpha) * t
    }

    fun linearBarStartFraction(step: Int, barWidthFraction: Float = 0.35f): Float {
        val phase = (step and 0x7FFF_FFFF) % LINEAR_STEP_COUNT
        val travel = (1f - barWidthFraction).coerceAtLeast(0f)
        return if (LINEAR_STEP_COUNT <= 1) 0f else (phase.toFloat() / (LINEAR_STEP_COUNT - 1)) * travel
    }
}

@Composable
private fun rememberLowPowerTickState(): State<Int> {
    val lifecycleOwner = LocalLifecycleOwner.current
    return produceState(initialValue = 0, key1 = lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            LowPowerAnimationClock.stepFlow.collect { value = it }
        }
    }
}

@Composable
fun LowPowerSpinner(
    modifier: Modifier = Modifier.size(20.dp),
    strokeWidth: Dp = 2.dp,
    color: Color = GhColors.Primary,
    trackColor: Color = color.copy(alpha = 0.22f)
) {
    val tickState = rememberLowPowerTickState()
    Canvas(modifier = modifier.graphicsLayer()) {
        val strokePx = strokeWidth.toPx().coerceAtLeast(1f)
        val inset = strokePx / 2f
        val diameter = (size.minDimension - strokePx).coerceAtLeast(1f)
        val topLeft = Offset(
            x = (size.width - diameter) / 2f,
            y = (size.height - diameter) / 2f
        )
        val arcSize = Size(diameter, diameter)
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)

        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )
        drawArc(
            color = color,
            startAngle = LowPowerAnimationClock.spinnerStartAngleDegrees(tickState.value),
            sweepAngle = 110f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke
        )
        // Keep inset referenced conceptually for half-stroke alignment
        if (inset < 0f) return@Canvas
    }
}

@Composable
fun LowPowerLinearProgressBar(
    modifier: Modifier = Modifier,
    color: Color = GhColors.Primary,
    trackColor: Color = GhColors.Surface
) {
    val tickState = rememberLowPowerTickState()
    Canvas(modifier = modifier.graphicsLayer()) {
        val corner = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = corner
        )
        val barWidthFraction = 0.35f
        val barWidth = size.width * barWidthFraction
        val startX = size.width * LowPowerAnimationClock.linearBarStartFraction(tickState.value, barWidthFraction)
        drawRoundRect(
            color = color,
            topLeft = Offset(startX, 0f),
            size = Size(barWidth, size.height),
            cornerRadius = corner
        )
    }
}

/** A status dot that slowly pulses on the shared 5 FPS clock (no high-refresh animation). */
@Composable
fun LowPowerBreathingDot(
    color: Color,
    modifier: Modifier = Modifier.size(10.dp)
) {
    val tickState = rememberLowPowerTickState()
    Canvas(modifier = modifier.graphicsLayer()) {
        val alpha = LowPowerAnimationClock.breathingAlpha(tickState.value)
        drawCircle(color = color.copy(alpha = color.alpha * 0.35f * alpha), radius = size.minDimension / 2f)
        drawCircle(color = color.copy(alpha = color.alpha * alpha), radius = size.minDimension * 0.36f)
    }
}
