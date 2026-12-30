package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallIslandTrackerTest {

    @Test
    fun lockedCallIsReevaluatedOnceOnUnlock() {
        val tracker = CallIslandTracker()
        assertTrue(tracker.markPendingUnlock("0|com.whatsapp|23|null|100", 1000L, CallIslandTracker.PendingReason.BLOCKED_BY_LOCK))
        assertTrue(tracker.hasPendingUnlock())

        val first = tracker.drainPendingUnlock()
        assertEquals(1, first.size)
        assertEquals("0|com.whatsapp|23|null|100", first[0].key)
        assertEquals(1000L, first[0].postTime)
        assertEquals(CallIslandTracker.PendingReason.BLOCKED_BY_LOCK, first[0].reason)

        // Second unlock must not re-trigger or open a duplicate island.
        assertFalse(tracker.hasPendingUnlock())
        assertTrue(tracker.drainPendingUnlock().isEmpty())
    }

    @Test
    fun userDismissedCallNeverReappearsOnUnlockOrRenewalUntilNewCall() {
        val tracker = CallIslandTracker()
        val key = "0|com.whatsapp|23|null|100"
        tracker.markActive(key)
        tracker.markUserDismissed(key, monoMs = 5000L)

        assertTrue(tracker.isUserDismissed(key))
        assertFalse(tracker.isActive(key))
        assertFalse(tracker.markPendingUnlock(key, 1000L, CallIslandTracker.PendingReason.BLOCKED_BY_LOCK))
        assertFalse(tracker.markPendingUnlock(key, 1000L, CallIslandTracker.PendingReason.RENEWAL_DEFERRED))
        assertFalse(tracker.hasPendingUnlock())
        assertTrue(tracker.drainPendingUnlock().isEmpty())

        // Once the source call ends, a future call with the same key works normally again.
        tracker.onCallRemoved(key)
        assertFalse(tracker.isUserDismissed(key))
        assertTrue(tracker.markPendingUnlock(key, 2000L, CallIslandTracker.PendingReason.BLOCKED_BY_LOCK))
        assertEquals(1, tracker.drainPendingUnlock().size)
    }

    @Test
    fun deferredRenewalPreservesActiveStateAndResumesOnUnlock() {
        val tracker = CallIslandTracker()
        val key = "0|com.whatsapp|23|null|100"
        tracker.markActive(key)

        assertTrue(tracker.markPendingUnlock(key, 1000L, CallIslandTracker.PendingReason.RENEWAL_DEFERRED))
        assertTrue(tracker.isActive(key))
        assertTrue(tracker.hasPendingUnlock())

        val drained = tracker.drainPendingUnlock()
        assertEquals(1, drained.size)
        assertEquals(CallIslandTracker.PendingReason.RENEWAL_DEFERRED, drained[0].reason)
        assertTrue(tracker.isActive(key))
        assertFalse(tracker.hasPendingUnlock())
    }

    @Test
    fun disablingSettingDrainsBothActiveAndPendingKeysForImmediateCancel() {
        val tracker = CallIslandTracker()
        tracker.markActive("0|com.whatsapp|23|null|100")
        tracker.markPendingUnlock("0|org.telegram.messenger|201|null|101", 2000L, CallIslandTracker.PendingReason.BLOCKED_BY_LOCK)

        val keysToCancel = tracker.drainAllAndClear()
        assertEquals(
            setOf("0|com.whatsapp|23|null|100", "0|org.telegram.messenger|201|null|101"),
            keysToCancel,
        )
        assertFalse(tracker.isActive("0|com.whatsapp|23|null|100"))
        assertFalse(tracker.hasPendingUnlock())
    }

    @Test
    fun removingPendingCallBeforeUnlockClearsPendingQueue() {
        val tracker = CallIslandTracker()
        val key = "0|com.whatsapp|23|null|100"
        tracker.markPendingUnlock(key, 1000L, CallIslandTracker.PendingReason.BLOCKED_BY_LOCK)
        assertTrue(tracker.hasPendingUnlock())

        tracker.onCallRemoved(key)
        assertFalse(tracker.hasPendingUnlock())
        assertTrue(tracker.drainPendingUnlock().isEmpty())
    }
}
