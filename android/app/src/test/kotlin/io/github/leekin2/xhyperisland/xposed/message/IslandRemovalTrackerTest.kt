package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IslandRemovalTrackerTest {

    @Test
    fun `maps non-user removal reasons and suppresses user dismissals`() {
        assertNull(IslandRemovalTracker.reasonLabel(1))
        assertNull(IslandRemovalTracker.reasonLabel(2))
        assertNull(IslandRemovalTracker.reasonLabel(3))
        assertNull(IslandRemovalTracker.reasonLabel(-1))

        assertEquals("package_stopped", IslandRemovalTracker.reasonLabel(5))
        assertEquals("app_cancelled", IslandRemovalTracker.reasonLabel(8))
        assertEquals("app_cancelled", IslandRemovalTracker.reasonLabel(9))
        assertEquals("listener", IslandRemovalTracker.reasonLabel(10))
        assertEquals("listener", IslandRemovalTracker.reasonLabel(11))
        assertEquals("timeout", IslandRemovalTracker.reasonLabel(19))
        assertEquals("reason_12", IslandRemovalTracker.reasonLabel(12))
    }

    @Test
    fun `reports GONE only for shown islands removed within 30 seconds for non-user reasons`() {
        val tracker = IslandRemovalTracker()
        tracker.recordShown("k1", "com.example.chat", "MESSAGE", monoMs = 10_000L)
        assertEquals(
            IslandRemovalTracker.Removal("com.example.chat", "MESSAGE", "app_cancelled 2s"),
            tracker.onRemoved("k1", reason = 8, monoMs = 12_400L),
        )
        // Consumed on first removal.
        assertNull(tracker.onRemoved("k1", reason = 8, monoMs = 13_000L))

        tracker.recordShown("k2", "com.example.chat", "MESSAGE", monoMs = 10_000L)
        assertNull(tracker.onRemoved("k2", reason = 2, monoMs = 11_000L))

        tracker.recordShown("k3", "com.example.chat", "LIVE", monoMs = 10_000L)
        assertNull(tracker.onRemoved("k3", reason = 19, monoMs = 40_001L))

        tracker.recordShown("k4", "com.example.chat", "LIVE", monoMs = 10_000L)
        assertEquals(
            IslandRemovalTracker.Removal("com.example.chat", "LIVE", "timeout 30s"),
            tracker.onRemoved("k4", reason = 19, monoMs = 40_000L),
        )

        // Unknown notification keys (e.g. our own island proxy) are never reported.
        assertNull(tracker.onRemoved("own-proxy-key", reason = 19, monoMs = 11_000L))
    }
}
