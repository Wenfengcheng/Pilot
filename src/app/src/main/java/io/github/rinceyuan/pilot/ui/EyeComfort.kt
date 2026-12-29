package io.github.rinceyuan.pilot.ui

import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.inspector.WindowInspector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import java.time.LocalTime
import java.util.WeakHashMap
import kotlinx.coroutines.delay

/**
 * Blue-light filter strength as a white point of about 4500 K / 3500 K / 2700 K (sRGB of a blackbody
 * source): red is kept, green and blue are scaled down. 2700 K is close to Android Night Light's default.
 */
enum class EyeComfortLevel(val key: String, val label: String, val kelvin: Int, val greenScale: Float, val blueScale: Float) {
    LOW("low", "弱", 4500, 0.86f, 0.73f),
    MEDIUM("medium", "中", 3500, 0.77f, 0.54f),
    HIGH("high", "强", 2700, 0.66f, 0.34f);

    companion object {
        fun fromKey(key: String?): EyeComfortLevel = entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

data class EyeComfortConfig(
    val enabled: Boolean = false,
    val level: EyeComfortLevel = EyeComfortLevel.MEDIUM,
    val scheduled: Boolean = false,
    val startMinute: Int = DEFAULT_START_MINUTE,
    val endMinute: Int = DEFAULT_END_MINUTE
) {
    /** Whether the filter is on at [minuteOfDay]; a window whose end is not after its start spans midnight. */
    fun isActiveAt(minuteOfDay: Int): Boolean {
        if (!enabled) return false
        if (!scheduled || startMinute == endMinute) return true
        return if (startMinute < endMinute) {
            minuteOfDay in startMinute until endMinute
        } else {
            minuteOfDay >= startMinute || minuteOfDay < endMinute
        }
    }

    companion object {
        const val DEFAULT_START_MINUTE = 22 * 60
        const val DEFAULT_END_MINUTE = 7 * 60
    }
}

fun formatMinuteOfDay(minute: Int): String {
    val m = ((minute % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
    return "%02d:%02d".format(m / 60, m % 60)
}

private const val MINUTES_PER_DAY = 24 * 60

/** Row-major 4x5 matrix for [android.graphics.ColorMatrix]. */
fun eyeComfortColorMatrix(level: EyeComfortLevel): FloatArray = floatArrayOf(
    1f, 0f, 0f, 0f, 0f,
    0f, level.greenScale, 0f, 0f, 0f,
    0f, 0f, level.blueScale, 0f, 0f,
    0f, 0f, 0f, 1f, 0f
)

/**
 * The level to apply now, re-evaluated at every minute boundary. A [preview] (settings dialog open)
 * shows its strength right away, ignoring the schedule.
 */
@Composable
fun rememberActiveEyeComfortLevel(config: EyeComfortConfig, preview: EyeComfortConfig?): EyeComfortLevel? {
    if (preview != null) return preview.level.takeIf { preview.enabled }
    var level by remember { mutableStateOf(config.activeLevelNow()) }
    LaunchedEffect(config) {
        while (true) {
            level = config.activeLevelNow()
            if (!config.enabled || !config.scheduled) break
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    return level
}

private fun EyeComfortConfig.activeLevelNow(): EyeComfortLevel? {
    val now = LocalTime.now()
    return level.takeIf { isActiveAt(now.hour * 60 + now.minute) }
}

/** Applies [level] (null = off) to every window of the app: the activity, dialogs, sheets and menus. */
@Composable
fun EyeComfortWindowFilter(level: EyeComfortLevel?) {
    val view = LocalView.current
    DisposableEffect(view, level) {
        EyeComfortWindows.setLevel(view.rootView, level)
        onDispose { }
    }
}

/**
 * Dialogs, bottom sheets and dropdown menus are separate windows. A new one takes focus from the window
 * below it, so every filtered window listens for focus changes and re-scans the app's windows
 * ([WindowInspector], API 29+; older devices filter only the activity window).
 */
private object EyeComfortWindows {
    private var paint: Paint? = null
    private val filtered = WeakHashMap<View, Boolean>()
    private val hooked = WeakHashMap<View, Boolean>()
    private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { applyAll(null) }

    fun setLevel(fallbackRoot: View, level: EyeComfortLevel?) {
        paint = level?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(eyeComfortColorMatrix(it)) } }
        applyAll(fallbackRoot)
    }

    private fun applyAll(fallbackRoot: View?) {
        val roots = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { WindowInspector.getGlobalWindowViews() }.getOrDefault(emptyList()) + listOfNotNull(fallbackRoot)
        } else {
            listOfNotNull(fallbackRoot)
        }
        for (root in roots.distinct()) {
            applyTo(root)
            if (hooked.put(root, true) == null) {
                root.viewTreeObserver.takeIf { it.isAlive }?.addOnWindowFocusChangeListener(focusListener)
            }
        }
    }

    private fun applyTo(root: View) {
        val p = paint
        if (p != null) {
            root.setLayerType(View.LAYER_TYPE_HARDWARE, p)
            filtered[root] = true
        } else if (filtered.remove(root) != null) {
            root.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }
}
