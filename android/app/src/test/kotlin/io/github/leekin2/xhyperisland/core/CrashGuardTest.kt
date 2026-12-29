package io.github.leekin2.xhyperisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashGuardTest {

    private val base = 1_700_000_000_000L
    private val minute = 60_000L

    private fun crashes(vararg times: Long) = times.map { CrashGuard.Crash(it) }

    private fun crash(startedAt: Long, endedAt: Long) =
        CrashGuard.Crash(endedAt, CrashGuard.livedMs(CrashGuard.startNote(startedAt), endedAt))

    @Test
    fun twoCrashesFarApartDoNotTripGuard() {
        val crashes = crashes(base, base + CrashGuard.QUICK_WINDOW_MS + 1L)
        assertNull(CrashGuard.trippedAt(crashes, ignoreBefore = 0L))
    }

    @Test
    fun aCrashRightAfterTheRestartTripsGuardBeforeLsposedTurnsAllModulesOff() {
        val second = base + 62_000L // System UI ran for almost a minute after a slow start
        assertEquals(second, CrashGuard.trippedAt(crashes(base, second), ignoreBefore = 0L))
        assertEquals(base + 5_000L, CrashGuard.trippedAt(crashes(base + 5_000L, base), ignoreBefore = 0L))
        assertNull(CrashGuard.trippedAt(crashes(base, second), ignoreBefore = base))
    }

    @Test
    fun oneCrashRightAfterTheStartIsEnoughBecauseLsposedAllowsOnlyOne() {
        assertEquals(base + 8_000L, CrashGuard.trippedAt(listOf(crash(base, base + 8_000L)), ignoreBefore = 0L))
        assertNull(CrashGuard.trippedAt(listOf(crash(base, base + 8_000L)), ignoreBefore = base + 9_000L))
        assertNull(CrashGuard.trippedAt(listOf(crash(base, base + 66_000L)), ignoreBefore = 0L))
        assertNull(CrashGuard.trippedAt(listOf(crash(base - 9 * minute, base)), ignoreBefore = 0L))
    }

    @Test
    fun anUnknownStartIsNotTakenForAnEarlyCrash() {
        assertEquals(5_000L, CrashGuard.livedMs(CrashGuard.startNote(base), base + 5_000L))
        assertNull(CrashGuard.livedMs(null, base))
        assertNull(CrashGuard.livedMs("something else".toByteArray(), base))
        assertNull(CrashGuard.livedMs(CrashGuard.startNote(base + 1L), base)) // the clock was set back
        assertTrue(CrashGuard.startNote(Long.MAX_VALUE).size <= 128)
        assertNull(CrashGuard.trippedAt(crashes(base), ignoreBefore = 0L))
    }

    @Test
    fun threeCrashesOutsideWindowDoNotTripGuard() {
        val crashes = crashes(
            base,
            base + 5 * minute,
            base + CrashGuard.WINDOW_MS + 1L,
        )
        assertNull(CrashGuard.trippedAt(crashes, ignoreBefore = 0L))
    }

    @Test
    fun crashesBeforeResetOrUpdateAreIgnored() {
        val resetAt = base + 3 * minute
        val crashes = crashes(
            base + minute,
            base + 2 * minute,
            resetAt, // equal to ignoreBefore is also ignored
            base + 5 * minute,
            base + 7 * minute,
        )
        assertNull(CrashGuard.trippedAt(crashes, ignoreBefore = resetAt))
    }

    @Test
    fun threeCrashesWithinWindowTripGuardAndReturnLatestMatchingTime() {
        val third = base + CrashGuard.WINDOW_MS
        val crashes = crashes(third, base, base + 4 * minute) // unsorted input
        assertEquals(third, CrashGuard.trippedAt(crashes, ignoreBefore = 0L))
    }

    @Test
    fun resetAndUpdateDeactivateGuardUntilNewCrashesOccur() {
        val firstTripped = CrashGuard.trippedAt(
            crashes(base + minute, base + 2 * minute, base + 3 * minute),
            ignoreBefore = 0L,
        )!!
        assertTrue(CrashGuard.isActive(trippedAt = firstTripped, resetAt = 0L, installedAt = 0L))

        val resetAt = firstTripped + 1_000L
        assertFalse(CrashGuard.isActive(trippedAt = firstTripped, resetAt = resetAt, installedAt = 0L))

        val updatedAt = firstTripped + 2_000L
        assertFalse(CrashGuard.isActive(trippedAt = firstTripped, resetAt = 0L, installedAt = updatedAt))

        val ignoreBefore = maxOf(resetAt, updatedAt)
        val secondTripped = CrashGuard.trippedAt(
            crashes(
                base + minute,
                base + 2 * minute,
                firstTripped,
                ignoreBefore + minute,
                ignoreBefore + 2 * minute,
                ignoreBefore + 3 * minute,
            ),
            ignoreBefore = ignoreBefore,
        )
        assertEquals(ignoreBefore + 3 * minute, secondTripped)
        assertTrue(CrashGuard.isActive(trippedAt = secondTripped!!, resetAt = resetAt, installedAt = updatedAt))
    }
}
