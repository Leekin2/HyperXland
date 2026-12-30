package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarqueeDismissPolicyTest {

    @Test
    fun islandBoundWhileCardIsOpenGrantsGraceAndNeverLocksWaitsForCardBeforeLoop() {
        // Y-1 scenario 1: 5s auto-expand + overflowing text (e.g. 100 chars).
        val plan = MarqueeDismissPolicy.planSession(
            keepUntilRead = false,
            autoExpand = true,
            autoExpandMarquee = true,
            autoExpandCardSecs = 5,
            textStaySecs = 0,
            configuredAutoHideLoops = 0,
            originalTimeoutSecs = 5,
        )
        assertEquals(1, plan.autoHideLoops)
        assertTrue(plan.overrideTimeout)
        // Fallback timeout = cardSecs (5s) + layout grace (5s) = 10s, minStay = 0.
        assertEquals(10_000L, plan.fallbackTimeoutMs)
        assertEquals(0L, plan.minStayMs)
        assertTrue(plan.allowPostCardScrollGrace)

        // If fallback fires while card is STILL open and no loop has run -> defer WITHOUT waitsForCard lock!
        val whileOpen = MarqueeDismissPolicy.onFallbackTriggered(
            cardOpen = true,
            hasActiveScrollingViews = false,
            loopsCompleted = false,
            allowPostCardScrollGrace = plan.allowPostCardScrollGrace,
            sawCardOpenBeforeFallback = false,
            postCardGraceGranted = false,
            recheckMs = 2_000L,
        )
        assertEquals(MarqueeDismissPolicy.FallbackAction.DeferWhileCardOpenUnlocked(2_000L), whileOpen)

        // Card closes -> grant at least 3s post-card grace so marquee can measure and register.
        val afterClose = MarqueeDismissPolicy.onFallbackTriggered(
            cardOpen = false,
            hasActiveScrollingViews = false,
            loopsCompleted = false,
            allowPostCardScrollGrace = plan.allowPostCardScrollGrace,
            sawCardOpenBeforeFallback = true,
            postCardGraceGranted = false,
            recheckMs = 2_000L,
        )
        assertEquals(
            MarqueeDismissPolicy.FallbackAction.GrantPostCardGrace(MarqueeDismissPolicy.POST_CARD_SCROLL_GRACE_MS),
            afterClose,
        )

        // Marquee starts scrolling within the 3s grace -> keep scrolling until 1 loop finishes.
        val whileScrolling = MarqueeDismissPolicy.onFallbackTriggered(
            cardOpen = false,
            hasActiveScrollingViews = true,
            loopsCompleted = false,
            allowPostCardScrollGrace = plan.allowPostCardScrollGrace,
            sawCardOpenBeforeFallback = true,
            postCardGraceGranted = true,
            recheckMs = 2_000L,
        )
        assertEquals(MarqueeDismissPolicy.FallbackAction.KeepScrolling, whileScrolling)
    }

    @Test
    fun fittingTextDismissesAfterPostCardGraceWithoutHanging() {
        // Y-1 scenario 2: card closed, 3s grace elapsed, text actually fit without scrolling -> dismiss!
        val afterGrace = MarqueeDismissPolicy.onFallbackTriggered(
            cardOpen = false,
            hasActiveScrollingViews = false,
            loopsCompleted = false,
            allowPostCardScrollGrace = true,
            sawCardOpenBeforeFallback = true,
            postCardGraceGranted = true,
            recheckMs = 2_000L,
        )
        assertEquals(MarqueeDismissPolicy.FallbackAction.DismissNow, afterGrace)

        // Once a loop has completed, an open card locks waitsForCard normally.
        val afterLoopWithOpenCard = MarqueeDismissPolicy.onFallbackTriggered(
            cardOpen = true,
            hasActiveScrollingViews = false,
            loopsCompleted = true,
            allowPostCardScrollGrace = true,
            sawCardOpenBeforeFallback = false,
            postCardGraceGranted = false,
            recheckMs = 2_000L,
        )
        assertEquals(MarqueeDismissPolicy.FallbackAction.WaitForCardLocked(2_000L), afterLoopWithOpenCard)
    }

    @Test
    fun islandBoundAfterCardClosesGetsFullFallbackWindowNeverZeroMs() {
        val plan = MarqueeDismissPolicy.planSession(
            keepUntilRead = false,
            autoExpand = true,
            autoExpandMarquee = true,
            autoExpandCardSecs = 5,
            textStaySecs = 0,
            configuredAutoHideLoops = 0,
            originalTimeoutSecs = 5,
        )
        // Session always starts at "now" (never backdated by postTime), so even when bound
        // after card collapse, fallback is full 10s (not 0ms) giving marquee room to start and finish.
        assertEquals(10_000L, plan.fallbackTimeoutMs)
        assertEquals(0L, plan.minStayMs)
    }

    @Test
    fun delayedOrQueuedStock10IslandKeepsFullStayAndFallbackDuration() {
        // Y-1 scenario 3: stock 1.0 island (no autoExpand, no updateExpand -> autoExpandCardSecs = 0)
        // keeps full 5s minStay AND full 5s fallback, regardless of how long it waited in queue.
        val plan = MarqueeDismissPolicy.planSession(
            keepUntilRead = false,
            autoExpand = false,
            autoExpandMarquee = false,
            autoExpandCardSecs = 0,
            textStaySecs = 5,
            configuredAutoHideLoops = 0,
            originalTimeoutSecs = 5,
        )
        assertEquals(1, plan.autoHideLoops)
        assertTrue(plan.overrideTimeout)
        assertEquals(5_000L, plan.fallbackTimeoutMs)
        assertEquals(5_000L, plan.minStayMs)
        assertFalse(plan.allowPostCardScrollGrace)
    }

    @Test
    fun updateExpandNeverShortensTheChosenStayNorTheFallback() {
        // O-3 + Y-1: firstFloat=off, enableFloat=on, normal=15s: the first message opens no card, so
        // both the stay and the fallback keep the full 15s.
        val plan = MarqueeDismissPolicy.planSession(
            keepUntilRead = false,
            autoExpand = false,
            autoExpandMarquee = false,
            autoExpandCardSecs = 15,
            textStaySecs = 15,
            configuredAutoHideLoops = 0,
            originalTimeoutSecs = 15,
        )
        assertEquals(1, plan.autoHideLoops)
        assertTrue(plan.overrideTimeout)
        assertEquals(15_000L, plan.fallbackTimeoutMs)
        assertEquals(15_000L, plan.minStayMs)
        assertTrue(plan.allowPostCardScrollGrace)
    }

    @Test
    fun hyperOsTimeoutCapCoversCardPlusLayoutGracePlusLoopBudgetPlusMargin() {
        val stay5 = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = IslandTime.Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(100),
            autoExpand = true,
        )
        val expectedMin = 5 +
            MarqueeDismissPolicy.AUTO_EXPAND_LAYOUT_GRACE_SECS +
            IslandTime.marqueeLoopBudgetSecs("a".repeat(100)) +
            IslandTime.MARQUEE_CAP_MARGIN_SECS
        assertTrue(stay5.autoExpandMarqueePass)
        assertEquals(5, stay5.expandedTimeSecs)
        assertEquals(expectedMin, stay5.timeoutSecs)
        // Must strictly exceed fallback (card + 5s) + 3s post-card grace + loop budget.
        assertTrue(stay5.timeoutSecs >= 5 + 5 + 28)
    }
}
