package io.github.leekin2.xhyperisland.xposed.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarqueePaceTest {
    @Test
    fun longWaitingTextSpeedsUpButNeverPastTwiceTheChosenSpeed() {
        assertEquals(200f, scrollPace(chosenSpeed = 100, distance = 7_200f, islandWaits = true), 0f)
        assertEquals(288f, scrollPace(chosenSpeed = 200, distance = 7_200f, islandWaits = true), 0f)
        assertEquals(400f, scrollPace(chosenSpeed = 200, distance = 40_000f, islandWaits = true), 0f)
        assertEquals(200f, scrollPace(chosenSpeed = 200, distance = 900f, islandWaits = true), 0f)
        assertEquals(100f, scrollPace(chosenSpeed = 100, distance = 7_200f, islandWaits = false), 0f)
    }

    @Test
    fun waitingPassCapCutsOffOnlyAfter60SecondsWhenIslandWaits() {
        assertFalse(hasExceededWaitingPassCap(59_999L, islandWaits = true))
        assertTrue(hasExceededWaitingPassCap(MAX_WAITING_LOOP_MS, islandWaits = true))
        assertTrue(hasExceededWaitingPassCap(75_000L, islandWaits = true))
        assertFalse(hasExceededWaitingPassCap(MAX_WAITING_LOOP_MS, islandWaits = false))
    }

    @Test
    fun aHiddenTextIsLookedAtLessOftenWithTime() {
        assertEquals(MARQUEE_PAUSE_POLL_MS, hiddenMarqueePollMs(0L))
        assertEquals(MARQUEE_PAUSE_POLL_MS, hiddenMarqueePollMs(9_999L))
        assertEquals(1_000L, hiddenMarqueePollMs(MARQUEE_HIDDEN_LONG_MS))
    }

    @Test
    fun throttlesChoreographerDuringStartAndEndPausesOnly() {
        assertEquals(MARQUEE_PAUSE_POLL_MS, marqueeNextFrameDelayMs(state = 0, elapsedMs = 0L, startDelayMs = 1_500L, endPauseMs = 1_000L))
        assertEquals(50L, marqueeNextFrameDelayMs(state = 0, elapsedMs = 1_450L, startDelayMs = 1_500L, endPauseMs = 1_000L))
        assertEquals(0L, marqueeNextFrameDelayMs(state = 1, elapsedMs = 200L, startDelayMs = 1_500L, endPauseMs = 1_000L))
        assertEquals(MARQUEE_PAUSE_POLL_MS, marqueeNextFrameDelayMs(state = 2, elapsedMs = 100L, startDelayMs = 1_500L, endPauseMs = 1_000L))
        assertEquals(16L, marqueeNextFrameDelayMs(state = 2, elapsedMs = 995L, startDelayMs = 1_500L, endPauseMs = 1_000L))
    }
}
