package io.github.rinceyuan.pilot.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BandAlertCoalescerTest {
    @Test
    fun repeatWithinWindowIsDropped_hostPrefixIgnored_laterRepeatSent() {
        val c = BandAlertCoalescer(dedupMs = 30_000L)
        assertEquals(BandAlertCoalescer.Offer.QUEUED_FIRST, c.offer("已完成 · A", "done", 0L))
        assertEquals("已完成 · A" to "done", c.drain())
        assertEquals(BandAlertCoalescer.Offer.DUPLICATE, c.offer("[PC] 已完成 · A", "done", 5_000L))
        assertNull(c.drain())
        assertEquals(BandAlertCoalescer.Offer.QUEUED_FIRST, c.offer("已完成 · A", "done", 31_000L))
    }

    @Test
    fun alertsArrivingTogetherAreSentAsOne() {
        val c = BandAlertCoalescer()
        assertEquals(BandAlertCoalescer.Offer.QUEUED_FIRST, c.offer("[PC] 已完成 · A", "x", 0L))
        assertEquals(BandAlertCoalescer.Offer.QUEUED, c.offer("[PC] 已完成 · B", "y", 10L))
        assertEquals("2 个会话有更新" to "已完成 · A\n已完成 · B", c.drain())
    }
}
