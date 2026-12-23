package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.data.ConnectionPhase
import io.github.rinceyuan.pilot.service.IslandStatusSnapshot
import io.github.rinceyuan.pilot.service.renderIslandVisualState
import io.github.rinceyuan.pilot.service.shouldDispatchIslandUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandNotificationThrottleTest {

    private fun baseGeneratingSnapshot(
        activeToolName: String? = "Running command",
        usagePercent: Int? = 42,
        isWaitingForApproval: Boolean = false
    ) = IslandStatusSnapshot(
        sessionTitle = "Benchmark Run",
        phase = ConnectionPhase.CONNECTED,
        isGenerating = true,
        isWaitingForApproval = isWaitingForApproval,
        hasTurns = true,
        activeToolName = activeToolName,
        usagePercent = usagePercent,
        isReconnecting = false
    )

    @Test
    fun screenOffPauseRendersStaticPausedStateAndDispatchesImmediately() {
        val generating = renderIslandVisualState(baseGeneratingSnapshot(), isScreenInteractive = false)
        val paused = renderIslandVisualState(
            baseGeneratingSnapshot().copy(isPausedForScreenOff = true),
            isScreenInteractive = false
        )
        assertEquals("PAUSED", paused.coarseStatusKey)
        assertFalse(paused.isIndeterminate)
        assertTrue(shouldDispatchIslandUpdate(generating, paused, lastNotifyAtMs = 1_000L, nowMs = 1_001L))
    }

    @Test
    fun usagePercentTicksWhileGeneratingProduceIdenticalVisualState() {
        val first = renderIslandVisualState(baseGeneratingSnapshot(usagePercent = 41), isScreenInteractive = true)
        val second = renderIslandVisualState(baseGeneratingSnapshot(usagePercent = 58), isScreenInteractive = true)

        assertEquals(first, second)
        assertNull(first.progressPercent)
        assertFalse(shouldDispatchIslandUpdate(first, second, lastNotifyAtMs = 0L, nowMs = 10_000L))
    }

    @Test
    fun screenOffCollapsesToolNameFlipFlopsIntoSingleStableState() {
        val runningTool = renderIslandVisualState(
            baseGeneratingSnapshot(activeToolName = "Running command"),
            isScreenInteractive = false
        )
        val betweenTools = renderIslandVisualState(
            baseGeneratingSnapshot(activeToolName = null),
            isScreenInteractive = false
        )

        assertEquals(runningTool, betweenTools)
        assertEquals("执行中", runningTool.shortChip)
        assertFalse(shouldDispatchIslandUpdate(runningTool, betweenTools, lastNotifyAtMs = 1_000L, nowMs = 20_000L))
    }

    @Test
    fun screenOffStillSurfacesCoarseTransitionsImmediately() {
        val generating = renderIslandVisualState(
            baseGeneratingSnapshot(isWaitingForApproval = false),
            isScreenInteractive = false
        )
        val approval = renderIslandVisualState(
            baseGeneratingSnapshot(isWaitingForApproval = true),
            isScreenInteractive = false
        )

        assertEquals("待审批", approval.shortChip)
        assertTrue(shouldDispatchIslandUpdate(generating, approval, lastNotifyAtMs = 1_000L, nowMs = 1_050L))
    }

    @Test
    fun screenOnThrottlesRapidCosmeticToolChangesWithinThreeSeconds() {
        val toolA = renderIslandVisualState(
            baseGeneratingSnapshot(activeToolName = "Running command"),
            isScreenInteractive = true
        )
        val toolB = renderIslandVisualState(
            baseGeneratingSnapshot(activeToolName = "Read file"),
            isScreenInteractive = true
        )

        assertFalse(shouldDispatchIslandUpdate(toolA, toolB, lastNotifyAtMs = 1_000L, nowMs = 2_500L))
        assertTrue(shouldDispatchIslandUpdate(toolA, toolB, lastNotifyAtMs = 1_000L, nowMs = 4_500L))
    }
}
