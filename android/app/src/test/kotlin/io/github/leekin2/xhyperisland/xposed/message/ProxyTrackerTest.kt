package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyTrackerTest {

    @Test
    fun slotTakeoverImmediatelyDropsPreviousOwner() {
        val tracker = ProxyTracker(maxEntries = 10)
        assertNull(tracker.record(sourceKey = "src_a", proxyId = 100, isLive = false))
        assertNull(tracker.record(sourceKey = "src_b", proxyId = 100, isLive = false))

        assertNull(tracker.proxyIdOf("src_a"))
        assertEquals(100, tracker.proxyIdOf("src_b"))
        assertNull(tracker.removeForSource("src_a"))
        assertEquals(100, tracker.removeForSource("src_b"))
        assertFalse(tracker.isActiveProxyId(100))
    }

    @Test
    fun movingSourceToNewSlotReturnsAbandonedOldSlotForCancellation() {
        val tracker = ProxyTracker(maxEntries = 10)
        assertNull(tracker.record(sourceKey = "job_1", proxyId = 0x3000_0001, isLive = true))
        assertTrue(tracker.isActiveLiveSource("job_1"))

        val abandoned = tracker.record(sourceKey = "job_1", proxyId = 0x4000_0001, isLive = false)
        assertEquals(0x3000_0001, abandoned)
        assertFalse(tracker.isActiveProxyId(0x3000_0001))
        assertTrue(tracker.isActiveProxyId(0x4000_0001))
        assertFalse(tracker.isActiveLiveSource("job_1"))
    }

    @Test
    fun capacityOverflowEvictsOldestPlainEntriesBeforeLiveEntries() {
        val tracker = ProxyTracker(maxEntries = 5)
        tracker.record("live_1", 1001, isLive = true)
        tracker.record("live_2", 1002, isLive = true)
        tracker.record("plain_1", 2001, isLive = false)
        tracker.record("plain_2", 2002, isLive = false)
        tracker.record("plain_3", 2003, isLive = false)

        // Adding plain_4 and plain_5 must evict plain_1 and plain_2, never clearing everything or dropping live entries.
        tracker.record("plain_4", 2004, isLive = false)
        tracker.record("plain_5", 2005, isLive = false)

        assertEquals(5, tracker.size())
        assertTrue(tracker.isActiveLiveSource("live_1"))
        assertTrue(tracker.isActiveLiveSource("live_2"))
        assertTrue(tracker.isActiveProxyId(1001))
        assertTrue(tracker.isActiveProxyId(1002))
        assertNull(tracker.proxyIdOf("plain_1"))
        assertNull(tracker.proxyIdOf("plain_2"))
        assertFalse(tracker.isActiveProxyId(2001))
        assertFalse(tracker.isActiveProxyId(2002))
        assertEquals(2005, tracker.proxyIdOf("plain_5"))
    }
}
