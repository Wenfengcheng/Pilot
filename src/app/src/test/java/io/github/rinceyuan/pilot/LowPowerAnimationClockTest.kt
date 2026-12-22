package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.ui.LowPowerAnimationClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LowPowerAnimationClockTest {

    @Test
    fun tickIntervalTargetsFiveFpsOrLess() {
        assertTrue(LowPowerAnimationClock.TICK_INTERVAL_MS >= 200L)
    }

    @Test
    fun spinnerStartAnglesWrapCleanlyEveryFullRevolution() {
        assertEquals(-90f, LowPowerAnimationClock.spinnerStartAngleDegrees(0), 0.001f)
        assertEquals(-45f, LowPowerAnimationClock.spinnerStartAngleDegrees(1), 0.001f)
        assertEquals(0f, LowPowerAnimationClock.spinnerStartAngleDegrees(2), 0.001f)
        assertEquals(
            LowPowerAnimationClock.spinnerStartAngleDegrees(0),
            LowPowerAnimationClock.spinnerStartAngleDegrees(LowPowerAnimationClock.SPINNER_STEP_COUNT),
            0.001f
        )
    }

    @Test
    fun linearBarTravelStaysWithinBounds() {
        for (step in 0 until 24) {
            val start = LowPowerAnimationClock.linearBarStartFraction(step, barWidthFraction = 0.35f)
            assertTrue("start=$start must be >= 0", start >= 0f)
            assertTrue("start+width must be <= 1", start + 0.35f <= 1.0001f)
        }
    }
}
