package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardHoldTest {
    private var now = 1_000L
    private val hold = CardHold(longestMs = 60_000L) { now }
    private val key = "0|com.android.systemui|1212|null|1000"

    @Test
    fun anIslandWhoseCardIsClosedGoesAtOnce() {
        assertFalse(hold.waits(key, open = false))
        assertFalse(hold.isWaiting(1212))
    }

    @Test
    fun anOpenCardKeepsItsIslandUntilTheUserClosesIt() {
        assertTrue(hold.waits(key, open = true))
        assertTrue(hold.isWaiting(1212))
        assertFalse(hold.isWaiting(12))
        now += 20_000L
        assertTrue(hold.waits(key, open = true))
        now += 2_000L
        assertFalse(hold.waits(key, open = false))
        assertFalse(hold.isWaiting(1212))
    }

    @Test
    fun aForgottenOpenCardDoesNotStayForever() {
        assertTrue(hold.waits(key, open = true))
        now += 59_999L
        assertTrue(hold.waits(key, open = true))
        now += 1L
        assertFalse(hold.waits(key, open = true))
        assertFalse(hold.isWaiting(1212))
    }

    @Test
    fun anIslandThatWentAnotherWayIsNotWaitedForAnyMore() {
        assertTrue(hold.waits(key, open = true))
        now += 59_999L
        assertTrue(hold.isWaiting(1212))
        now += 1L
        assertFalse(hold.isWaiting(1212))
        assertTrue(hold.waits(key, open = true))
    }

    @Test
    fun theIdIsReadFromAnyNotificationKey() {
        assertEquals(1212, notificationIdOf(key))
        assertEquals(-7, notificationIdOf("0|com.android.systemui|-7|a|b|1000"))
        assertNull(notificationIdOf("something else"))
    }

    @Test
    fun newContentStartsTheLimitAgain() {
        assertTrue(hold.waits(key, open = true))
        now += 50_000L
        hold.forget(key)
        assertTrue(hold.waits(key, open = true))
        now += 50_000L
        assertTrue(hold.waits(key, open = true))
    }
}
