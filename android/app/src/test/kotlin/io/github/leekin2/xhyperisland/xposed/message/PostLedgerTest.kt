package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostLedgerTest {

    @Test
    fun removalThatOvertakesTheWorkerMarksThePostAsGone() {
        val ledger = PostLedger()
        ledger.posted("chat", 1_000L)
        assertFalse(ledger.isGone("chat", 1_000L))

        assertTrue(ledger.removed("chat", 1_000L))
        assertTrue(ledger.isGone("chat", 1_000L))
        assertTrue("older post of the same key is gone too", ledger.isGone("chat", 900L))
    }

    @Test
    fun repostAfterRemovalIsAliveAgain() {
        val ledger = PostLedger()
        ledger.posted("chat", 1_000L)
        ledger.removed("chat", 1_000L)
        ledger.posted("chat", 2_000L)
        assertFalse(ledger.isGone("chat", 2_000L))
    }

    @Test
    fun lateRemovalOfThePreviousPostIsIgnored() {
        val ledger = PostLedger()
        ledger.posted("chat", 1_000L)
        ledger.posted("chat", 2_000L)
        assertFalse(ledger.removed("chat", 1_000L))
        assertFalse(ledger.isGone("chat", 2_000L))
    }

    @Test
    fun updatesThatNeverReachedTheIslandDoNotBlockItsRemoval() {
        // A download posts ten updates, the island shows only some of them, then the notification goes away.
        val ledger = PostLedger()
        for (step in 1L..10L) ledger.posted("download", step * 100L)
        assertTrue(ledger.removed("download", 1_000L))
        assertTrue(ledger.isGone("download", 300L))
    }

    @Test
    fun notificationsFromBeforeTheRestartCanBeRemoved() {
        val ledger = PostLedger()
        assertFalse(ledger.isGone("old", 1_000L))
        assertTrue(ledger.removed("old", 1_000L))
        assertTrue(ledger.isGone("old", 1_000L))
    }

    @Test
    fun clockMovedBackwardsStillAllowsRemoval() {
        val ledger = PostLedger()
        ledger.posted("chat", 5_000L)
        ledger.posted("chat", 1_000L)
        assertTrue(ledger.removed("chat", 1_000L))
        assertTrue(ledger.isGone("chat", 1_000L))
    }

    @Test
    fun onlyTheNewestPostOnScreenIsCurrent() {
        val ledger = PostLedger()
        assertTrue(ledger.isCurrent("job", 100L))
        ledger.posted("job", 100L)
        assertTrue(ledger.isCurrent("job", 100L))
        ledger.posted("job", 200L)
        assertFalse(ledger.isCurrent("job", 100L))
        assertTrue(ledger.isCurrent("job", 200L))
        // The clock was set back; what counts is which post came last.
        ledger.posted("job", 50L)
        assertTrue(ledger.isCurrent("job", 50L))
        assertFalse(ledger.isCurrent("job", 200L))
        ledger.removed("job", 50L)
        assertFalse(ledger.isCurrent("job", 50L))
    }

    @Test
    fun latestPostIsKnownOnlyWhileItIsOnScreen() {
        val ledger = PostLedger()
        assertEquals(null, ledger.latestPost("chat"))
        ledger.posted("chat", 100L)
        assertEquals(100L, ledger.latestPost("chat"))
        ledger.posted("chat", 200L)
        assertEquals(200L, ledger.latestPost("chat"))
        ledger.removed("chat", 200L)
        assertEquals(null, ledger.latestPost("chat"))
    }

    @Test
    fun memoryIsBounded() {
        val ledger = PostLedger(maxEntries = 8)
        for (i in 0 until 100) ledger.posted("key-$i", i.toLong())
        assertEquals(8, ledger.size())
    }
}
