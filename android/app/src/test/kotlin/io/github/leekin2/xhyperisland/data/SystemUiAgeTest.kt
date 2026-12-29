package io.github.leekin2.xhyperisland.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SystemUiAgeTest {

    private fun output(uptime: String, startedTicks: Long, name: String = "ndroid.systemui"): String =
        "$uptime 81234.56\n7104 ($name) S 1201 1201 0 0 -1 1077936448 912 0 0 0 45 12 0 0 12 -8 96 0 " +
            "$startedTicks 21474836480 71234 18446744073709551615 1 1 0\n"

    @Test
    fun aFreshSystemUiHasToWaitUntilItIsOldEnough() {
        assertEquals(65, SystemUiAge.secondsToWait(output("500.10", 50_000)))
        assertEquals(46, SystemUiAge.secondsToWait(output("519.80", 50_000)))
        assertEquals(1, SystemUiAge.secondsToWait(output("564.00", 50_000)))
    }

    @Test
    fun anOldEnoughSystemUiMayRestartAtOnce() {
        assertEquals(0, SystemUiAge.secondsToWait(output("565.00", 50_000)))
        assertEquals(0, SystemUiAge.secondsToWait(output("98765.43", 50_000)))
    }

    @Test
    fun aProcessNameWithSpacesAndBracketsDoesNotShiftTheFields() {
        assertEquals(55, SystemUiAge.secondsToWait(output("510.00", 50_000, name = "system (ui) x")))
    }

    @Test
    fun anUnreadableAnswerNeverBlocksTheRestart() {
        listOf("", "cat: no such file", "510.00 1.0", "510.00 1.0\n7104 (x) S 1 2 3", "x\ny").forEach {
            assertEquals(it, 0, SystemUiAge.secondsToWait(it))
        }
    }

    @Test
    fun aClockThatRunsBackwardsNeverWaitsLongerThanNeeded() {
        assertEquals(SystemUiAge.SAFE_SECONDS, SystemUiAge.secondsToWait(output("400.00", 50_000)))
    }
}
