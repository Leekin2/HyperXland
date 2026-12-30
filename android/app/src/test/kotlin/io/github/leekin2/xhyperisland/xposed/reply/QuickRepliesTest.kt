package io.github.leekin2.xhyperisland.xposed.reply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickRepliesTest {

    // ── Sanitization & limits ──

    @Test
    fun sanitizeItemStripsLineBreaksControlCharsAndTrims() {
        assertEquals("Merhaba dünya", QuickReplies.sanitizeItem("  Merhaba\n\rdünya  "))
        assertEquals("Satır 1 Satır 2", QuickReplies.sanitizeItem("Satır 1\r\n\r\nSatır 2"))
        assertEquals("A B", QuickReplies.sanitizeItem("A\u2028B\u0000\u0007"))
        assertNull(QuickReplies.sanitizeItem("   \n\t\r  "))
        assertNull(QuickReplies.sanitizeItem(""))
    }

    @Test
    fun sanitizeItemEnforces60CharLimitWithoutSplittingSurrogatePairs() {
        val exact60 = "a".repeat(60)
        assertEquals(exact60, QuickReplies.sanitizeItem(exact60))

        val over60 = "a".repeat(80)
        assertEquals(60, QuickReplies.sanitizeItem(over60)!!.length)

        // 59 ASCII chars + 2-char surrogate emoji -> must truncate to 59 instead of leaving lone high surrogate.
        val withBoundaryEmoji = "x".repeat(59) + "\uD83D\uDE00"
        val cleaned = QuickReplies.sanitizeItem(withBoundaryEmoji)!!
        assertEquals(59, cleaned.length)
        assertFalse(Character.isHighSurrogate(cleaned.last()))
    }

    @Test
    fun sanitizeListDropsBlanksAndCapsAtThree() {
        val result = QuickReplies.sanitizeList(listOf("", "  ", "Tamam", "\n", "Yoldayım", "Sonra ararım", "Dördüncü"))
        assertEquals(listOf("Tamam", "Yoldayım", "Sonra ararım"), result)
    }

    @Test
    fun sanitizeDraftInputPreservesTrailingSpaceWhileStrippingNewlinesAndCappingLength() {
        assertEquals("Yoldayım ", QuickReplies.sanitizeDraftInput("Yoldayım "))
        assertEquals("A B", QuickReplies.sanitizeDraftInput("A\nB"))
        assertEquals(60, QuickReplies.sanitizeDraftInput("z".repeat(75)).length)
    }

    @Test
    fun encodeDecodeAndValidateHandleValidAndBrokenInputs() {
        val encoded = QuickReplies.encode(listOf("  Tamam\n", "", "Yoldayım", "Sonra ararım", "Fazla"))
        assertEquals(listOf("Tamam", "Yoldayım", "Sonra ararım"), QuickReplies.decode(encoded))
        assertEquals(emptyList<String>(), QuickReplies.decode("[]"))
        assertEquals(emptyList<String>(), QuickReplies.decode(""))
        assertEquals(emptyList<String>(), QuickReplies.decode("not json"))

        assertEquals(encoded, QuickReplies.validateEncoded("""["  Tamam\n", "", "Yoldayım", "Sonra ararım", "Fazla"]"""))
        assertEquals("[]", QuickReplies.validateEncoded("[]"))
        assertNull(QuickReplies.validateEncoded("not json"))
        assertNull(QuickReplies.validateEncoded("""[123]"""))
    }

    // ── 400 ms open guard, double-tap lock & chat switch ──

    @Test
    fun guardIgnoresTapsWithin400MsOfOpeningAndAcceptsAt400Ms() {
        val guard = QuickReplyTapGuard(openGuardMs = 400L)
        guard.onBoxShown(chat = 1L, nowMs = 1_000L)

        assertFalse(guard.tryConsumeTap(chat = 1L, nowMs = 1_000L))
        assertFalse(guard.tryConsumeTap(chat = 1L, nowMs = 1_200L))
        assertFalse(guard.tryConsumeTap(chat = 1L, nowMs = 1_399L))
        // Still unlocked after ignored early taps.
        assertFalse(guard.isLocked())

        assertTrue(guard.tryConsumeTap(chat = 1L, nowMs = 1_400L))
        assertTrue(guard.isLocked())
    }

    @Test
    fun guardLocksAfterFirstAcceptedTapPreventingDoubleSend() {
        val guard = QuickReplyTapGuard(openGuardMs = 400L)
        guard.onBoxShown(chat = 7L, nowMs = 5_000L)

        assertTrue(guard.tryConsumeTap(chat = 7L, nowMs = 5_500L))
        assertFalse(guard.tryConsumeTap(chat = 7L, nowMs = 5_501L))
        assertFalse(guard.tryConsumeTap(chat = 7L, nowMs = 6_500L))
        assertTrue(guard.isLocked())
    }

    @Test
    fun sameChatUpdatePreservesTimerAndLockWhileChatSwitchRestarts400MsGuard() {
        val guard = QuickReplyTapGuard(openGuardMs = 400L)
        guard.onBoxShown(chat = 1L, nowMs = 1_000L)
        // New message in the same chat at +300 ms does NOT restart the 400 ms timer.
        guard.onChatUpdated(chat = 1L, nowMs = 1_300L)
        assertTrue(guard.tryConsumeTap(chat = 1L, nowMs = 1_400L))
        // Another update in the same chat does NOT unlock after send.
        guard.onChatUpdated(chat = 1L, nowMs = 1_500L)
        assertTrue(guard.isLocked())
        assertFalse(guard.tryConsumeTap(chat = 1L, nowMs = 2_000L))

        // Switching the box to chat 2 unlocks and starts a fresh 400 ms window for chat 2.
        guard.onChatUpdated(chat = 2L, nowMs = 2_100L)
        assertFalse(guard.isLocked())
        // Stale tap targeting chat 1 is always rejected.
        assertFalse(guard.tryConsumeTap(chat = 1L, nowMs = 3_000L))
        // Tap targeting chat 2 within 400 ms is rejected.
        assertFalse(guard.tryConsumeTap(chat = 2L, nowMs = 2_499L))
        // Tap targeting chat 2 at >= 400 ms succeeds once.
        assertTrue(guard.tryConsumeTap(chat = 2L, nowMs = 2_500L))
        assertFalse(guard.tryConsumeTap(chat = 2L, nowMs = 2_600L))
    }

    @Test
    fun manualLockAndResetBehaveCleanly() {
        val guard = QuickReplyTapGuard(openGuardMs = 400L)
        guard.onBoxShown(chat = 3L, nowMs = 100L)
        guard.lock()
        assertFalse(guard.tryConsumeTap(chat = 3L, nowMs = 1_000L))

        guard.reset()
        assertFalse(guard.isLocked())
        assertFalse(guard.tryConsumeTap(chat = 3L, nowMs = 1_000L))
    }

    @Test
    fun rearmAfterFailureRestarts400MsGuardAndAllowsRetryWithoutDoubleSend() {
        val guard = QuickReplyTapGuard(openGuardMs = 400L)
        guard.onBoxShown(chat = 10L, nowMs = 1_000L)

        // First tap accepted and locked.
        assertTrue(guard.tryConsumeTap(chat = 10L, nowMs = 1_500L))
        assertTrue(guard.isLocked())

        // Rearm for wrong chat fails and keeps lock.
        assertFalse(guard.rearm(chat = 99L, nowMs = 1_510L))
        assertTrue(guard.isLocked())

        // Rearm for active chat unlocks with a fresh 400 ms shield.
        assertTrue(guard.rearm(chat = 10L, nowMs = 1_510L))
        assertFalse(guard.isLocked())
        assertFalse(guard.tryConsumeTap(chat = 10L, nowMs = 1_510L))
        assertFalse(guard.tryConsumeTap(chat = 10L, nowMs = 1_909L))
        assertFalse(guard.isLocked())

        // After 400 ms, retry succeeds once and locks again.
        assertTrue(guard.tryConsumeTap(chat = 10L, nowMs = 1_910L))
        assertTrue(guard.isLocked())
        assertFalse(guard.tryConsumeTap(chat = 10L, nowMs = 2_500L))

        // After reset, rearm cannot reopen a closed guard.
        guard.reset()
        assertFalse(guard.rearm(chat = 10L, nowMs = 3_000L))
    }

    @Test
    fun shouldRebuildPillsPreservesViewsOnSameChatAndSameItems() {
        val items = listOf("Tamam", "Yoldayım")
        assertFalse(
            QuickReplies.shouldRebuildPills(
                previousChat = 5L,
                previousItems = items,
                previousRtl = false,
                nextChat = 5L,
                nextItems = listOf("Tamam", "Yoldayım"),
                nextRtl = false,
                hasViews = true,
            ),
        )
        assertTrue(
            QuickReplies.shouldRebuildPills(
                previousChat = 5L,
                previousItems = items,
                previousRtl = false,
                nextChat = 6L,
                nextItems = items,
                nextRtl = false,
                hasViews = true,
            ),
        )
        assertTrue(
            QuickReplies.shouldRebuildPills(
                previousChat = 5L,
                previousItems = items,
                previousRtl = false,
                nextChat = 5L,
                nextItems = listOf("Tamam", "Başka"),
                nextRtl = false,
                hasViews = true,
            ),
        )
        assertTrue(
            QuickReplies.shouldRebuildPills(
                previousChat = 5L,
                previousItems = items,
                previousRtl = false,
                nextChat = 5L,
                nextItems = items,
                nextRtl = true,
                hasViews = true,
            ),
        )
        assertTrue(
            QuickReplies.shouldRebuildPills(
                previousChat = 5L,
                previousItems = items,
                previousRtl = false,
                nextChat = 5L,
                nextItems = items,
                nextRtl = false,
                hasViews = false,
            ),
        )
    }

    @Test
    fun initialScrollXHandlesLtrAndRtlWithoutFocusSteal() {
        assertEquals(0, QuickReplies.initialScrollX(isRtl = false, contentWidth = 900, viewportWidth = 400))
        assertEquals(500, QuickReplies.initialScrollX(isRtl = true, contentWidth = 900, viewportWidth = 400))
        assertEquals(0, QuickReplies.initialScrollX(isRtl = true, contentWidth = 300, viewportWidth = 400))
    }

    @Test
    fun defaultsForPackageUsesFallbackOutsideModuleContext() {
        var loaded = false
        val foreign = QuickReplies.defaultsForPackage("com.android.systemui") {
            loaded = true
            "System UI string"
        }
        assertFalse(loaded)
        assertEquals(listOf("OK", "On my way", "Call you later"), foreign)

        val localized = QuickReplies.defaultsForPackage("io.github.leekin2.xhyperisland") { id ->
            loaded = true
            "  Yanıt $id\n"
        }
        assertTrue(loaded)
        assertEquals(3, localized.size)
        assertTrue(localized.all { it.startsWith("Yanıt ") && '\n' !in it })
    }
}
