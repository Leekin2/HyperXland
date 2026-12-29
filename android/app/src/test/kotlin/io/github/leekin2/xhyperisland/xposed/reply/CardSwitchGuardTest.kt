package io.github.leekin2.xhyperisland.xposed.reply

import io.github.leekin2.xhyperisland.xposed.islanddispatch.ButtonIsland
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSwitchGuardTest {

    // ── Item 2: ButtonIsland chat-scoped identifier/requestCode & bounded intent tracker ──

    @Test
    fun buttonIslandIdentifierAndRequestCodeSeparateChatsOnSameSourceKey() {
        val chatA = ButtonIsland(sourceKey = "0|chat.app|1|null|1000", notifId = 100, restyled = false, chat = 1L)
        val chatB = ButtonIsland(sourceKey = "0|chat.app|1|null|1000", notifId = 100, restyled = false, chat = 2L)
        val noChat = ButtonIsland(sourceKey = "0|chat.app|1|null|1000", notifId = 100, restyled = false, chat = 0L)

        assertEquals("0|chat.app|1|null|1000#1", chatA.intentIdentifier())
        assertEquals("0|chat.app|1|null|1000#2", chatB.intentIdentifier())
        assertEquals("0|chat.app|1|null|1000", noChat.intentIdentifier())
        assertNotEquals(chatA.intentIdentifier(), chatB.intentIdentifier())
        assertNotEquals(chatA.requestCode(0x48595200), chatB.requestCode(0x48595200))
    }

    @Test
    fun replyIntentTrackerKeepsPreviousChatAliveUntilSupersededAndBoundsTotal() {
        val tracker = ReplyIntentTracker<String>(maxTotal = 4, maxPerSourceAction = 2)

        assertTrue(tracker.track("REPLY", "k1", 1L, "pi_k1_1").isEmpty())
        // Chat 2 on same sourceKey keeps chat 1 alive so an already-visible card hits the mismatch guard.
        assertTrue(tracker.track("REPLY", "k1", 2L, "pi_k1_2").isEmpty())
        // Chat 3 evicts the oldest chat (chat 1) on that sourceKey.
        assertEquals(listOf("pi_k1_1"), tracker.track("REPLY", "k1", 3L, "pi_k1_3"))
        assertEquals(2, tracker.size())

        // Global LRU bound evicts oldest across keys.
        assertTrue(tracker.track("REPLY", "k2", 10L, "pi_k2_10").isEmpty())
        assertTrue(tracker.track("REPLY", "k3", 20L, "pi_k3_20").isEmpty())
        assertEquals(listOf("pi_k1_2"), tracker.track("REPLY", "k4", 30L, "pi_k4_30"))
        assertEquals(4, tracker.size())

        val cleared = tracker.clear()
        assertEquals(4, cleared.size)
        assertEquals(0, tracker.size())
    }

    @Test
    fun buttonsOfRemovedNotificationsDoNotPushOutACardStillInThePanel() {
        val tracker = ReplyIntentTracker<String>(maxTotal = 4, maxPerSourceAction = 2)
        tracker.track("REPLY", "waiting", 1L, "waiting")
        repeat(20) {
            assertTrue(tracker.track("REPLY", "k$it", it + 10L, "pi$it").isEmpty())
            tracker.forgetSource("k$it")
        }
        assertEquals(listOf("waiting"), tracker.clear())
    }

    // ── Item 3: 700 ms tap guard when an open card switches to another chat/app ──

    @Test
    fun firstCardHasNoTapDelay() {
        val guard = CardSwitchGuard()
        guard.onCardShown(
            sourceKey = "kA",
            packageName = "com.app.a",
            chat = 1L,
            timeoutMs = 5_000L,
            nowMs = 1_000L,
        )
        assertFalse(guard.shouldIgnoreTap("kA", nowMs = 1_050L))
        assertFalse(guard.shouldIgnoreTap("kA", nowMs = 1_200L))
    }

    @Test
    fun sameChatNewMessageHasNoTapDelay() {
        val guard = CardSwitchGuard()
        guard.onCardShown("kA", "com.app.a", chat = 1L, timeoutMs = 5_000L, nowMs = 1_000L)
        guard.onCardShown("kA", "com.app.a", chat = 1L, timeoutMs = 5_000L, nowMs = 2_000L)

        assertFalse(guard.shouldIgnoreTap("kA", nowMs = 2_100L))
    }

    @Test
    fun openCardSwitchingToAnotherChatIgnoresTapWithin700MsAndAllowsAfter() {
        val guard = CardSwitchGuard()
        guard.onCardShown("kA", "com.app.a", chat = 1L, timeoutMs = 5_000L, nowMs = 1_000L)
        // While A is still open (2400 < 6000), B replaces it.
        guard.onCardShown("kB", "com.app.b", chat = 2L, timeoutMs = 5_000L, nowMs = 2_400L)

        // Tap at +200 ms is ignored (card stays open).
        assertTrue(guard.shouldIgnoreTap("kB", nowMs = 2_600L))
        assertTrue(guard.shouldIgnoreTap("kA", nowMs = 2_600L))
        assertTrue(guard.shouldIgnoreTap("kB", nowMs = 3_099L))
        // Unrelated older card in the shade is not blocked.
        assertFalse(guard.shouldIgnoreTap("kOldShade", nowMs = 2_600L))
        // Tap at >= 700 ms (and +1200 ms) is accepted for B.
        assertFalse(guard.shouldIgnoreTap("kB", nowMs = 3_100L))
        assertFalse(guard.shouldIgnoreTap("kB", nowMs = 3_600L))
    }

    @Test
    fun singleNotificationAppSwitchingChatIdTriggers700MsGuard() {
        val guard = CardSwitchGuard()
        guard.onCardShown("shared", "chat.app", chat = 1L, timeoutMs = 5_000L, nowMs = 1_000L)
        guard.onCardShown("shared", "chat.app", chat = 2L, timeoutMs = 5_000L, nowMs = 2_000L)

        assertTrue(guard.shouldIgnoreTap("shared", nowMs = 2_200L))
        assertFalse(guard.shouldIgnoreTap("shared", nowMs = 3_200L))
    }

    @Test
    fun cardOpenedAfterPreviousExpiredOrClosedHasNoDelay() {
        val guard = CardSwitchGuard()
        guard.onCardShown("kA", "com.app.a", chat = 1L, timeoutMs = 5_000L, nowMs = 1_000L)
        // After 5 s expiry, B is a fresh card -> no delay.
        guard.onCardShown("kB", "com.app.b", chat = 2L, timeoutMs = 5_000L, nowMs = 6_500L)
        assertFalse(guard.shouldIgnoreTap("kB", nowMs = 6_600L))

        // Explicitly closing B clears active card -> next card C has no delay.
        guard.onCardClosed("kB")
        guard.onCardShown("kC", "com.app.c", chat = 3L, timeoutMs = 5_000L, nowMs = 7_000L)
        assertFalse(guard.shouldIgnoreTap("kC", nowMs = 7_100L))
    }

    @Test
    fun userHeldCardPastNominalTimeoutStillTriggersGuardOnSwitch() {
        val guard = CardSwitchGuard()
        guard.onCardShown("kA", "com.app.a", chat = 1L, timeoutMs = 5_000L, nowMs = 1_000L)
        // Nominal timeout passed (12 s), but HyperOS OpenCardHook reports the card is still held open.
        guard.onCardShown(
            sourceKey = "kB",
            packageName = "com.app.b",
            chat = 2L,
            timeoutMs = 5_000L,
            nowMs = 13_000L,
            stillOpenInUi = true,
        )
        assertTrue(guard.shouldIgnoreTap("kB", nowMs = 13_200L))
        assertFalse(guard.shouldIgnoreTap("kB", nowMs = 14_200L))
    }
}
