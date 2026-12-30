package io.github.leekin2.xhyperisland.xposed.message

/**
 * Pure, Android-free decision helper for MarqueeHook's auto-hide and auto-expand card handoff.
 *
 * Key invariants:
 * - Sessions always start at bind time ("now"), never backdated by `sbn.postTime` (preserves 1.0
 *   timing for delayed/queued islands).
 * - When a card auto-expands (`firstFloat = on` or `enableFloat = on`), the card duration is passed
 *   explicitly (`autoExpandCardSecs`) and only sizes the overflow fallback or enables the post-card
 *   grace. It never shortens `minStay`: with `enableFloat` alone the first message opens no card, so
 *   a shorter stay would close the island long before the chosen seconds.
 * - For overflowing auto-expanded messages (`autoExpandMarquee`), fallback timeout is
 *   `cardSecs + AUTO_EXPAND_LAYOUT_GRACE_SECS` (5 s), and if fallback fires while the card is still
 *   open before any marquee loop has finished, `waitsForCard` is NOT locked; once the card closes,
 *   marquee gets at least [POST_CARD_SCROLL_GRACE_MS] (3 s) to measure and start scrolling, or the
 *   island dismisses after those 3 s if the text actually fits without scrolling.
 */
object MarqueeDismissPolicy {

    /** Extra layout/handoff grace added to the card duration for auto-expand marquee fallback. */
    const val AUTO_EXPAND_LAYOUT_GRACE_SECS = 5

    /** Minimum time granted after an open card closes for marquee to start before dismissing. */
    const val POST_CARD_SCROLL_GRACE_MS = 3_000L

    data class SessionPlan(
        val autoHideLoops: Int,
        val overrideTimeout: Boolean,
        val fallbackTimeoutMs: Long,
        val minStayMs: Long,
        val allowPostCardScrollGrace: Boolean,
    )

    sealed class FallbackAction {
        /** Dismiss the island now. */
        data object DismissNow : FallbackAction()

        /** Marquee is actively scrolling; do not dismiss or reschedule fallback. */
        data object KeepScrolling : FallbackAction()

        /**
         * Card is open and marquee already completed (or post-card grace does not apply):
         * lock `waitsForCard = true` and recheck after [recheckMs].
         */
        data class WaitForCardLocked(val recheckMs: Long) : FallbackAction()

        /**
         * Card is open and marquee has NOT completed a loop yet: do NOT lock `waitsForCard`;
         * recheck after [recheckMs] so marquee can still register once the card collapses.
         */
        data class DeferWhileCardOpenUnlocked(val recheckMs: Long) : FallbackAction()

        /**
         * Card just closed after an unlocked deferral: give marquee [graceMs] to measure and start
         * scrolling; if nothing registers by then, dismiss.
         */
        data class GrantPostCardGrace(val graceMs: Long) : FallbackAction()
    }

    fun planSession(
        keepUntilRead: Boolean,
        autoExpand: Boolean,
        autoExpandMarquee: Boolean,
        autoExpandCardSecs: Int,
        textStaySecs: Int,
        configuredAutoHideLoops: Int,
        originalTimeoutSecs: Int,
    ): SessionPlan {
        val safeOriginal = originalTimeoutSecs.coerceAtLeast(1)
        val safeCardSecs = autoExpandCardSecs.coerceAtLeast(0)
        return when {
            keepUntilRead -> SessionPlan(
                autoHideLoops = 0,
                overrideTimeout = false,
                fallbackTimeoutMs = IslandTime.ACTIVITY_SECS * 1000L,
                minStayMs = 0L,
                allowPostCardScrollGrace = false,
            )
            autoExpandMarquee -> {
                val cardSecs = if (safeCardSecs > 0) safeCardSecs else safeOriginal
                SessionPlan(
                    autoHideLoops = 1,
                    overrideTimeout = true,
                    fallbackTimeoutMs = (cardSecs + AUTO_EXPAND_LAYOUT_GRACE_SECS) * 1000L,
                    minStayMs = 0L,
                    allowPostCardScrollGrace = true,
                )
            }
            autoExpand -> SessionPlan(
                autoHideLoops = 0,
                overrideTimeout = false,
                fallbackTimeoutMs = safeOriginal * 1000L,
                minStayMs = 0L,
                allowPostCardScrollGrace = false,
            )
            textStaySecs > 0 -> {
                val safeStay = textStaySecs.coerceAtLeast(1)
                SessionPlan(
                    autoHideLoops = 1,
                    overrideTimeout = true,
                    fallbackTimeoutMs = safeStay * 1000L,
                    minStayMs = safeStay * 1000L,
                    allowPostCardScrollGrace = safeCardSecs > 0,
                )
            }
            else -> {
                val loops = configuredAutoHideLoops.coerceIn(0, 2)
                SessionPlan(
                    autoHideLoops = loops,
                    overrideTimeout = loops > 0,
                    fallbackTimeoutMs = safeOriginal * 1000L,
                    minStayMs = if (loops > 0) safeOriginal * 1000L else 0L,
                    allowPostCardScrollGrace = loops > 0 && safeCardSecs > 0,
                )
            }
        }
    }

    fun onFallbackTriggered(
        cardOpen: Boolean,
        hasActiveScrollingViews: Boolean,
        loopsCompleted: Boolean,
        allowPostCardScrollGrace: Boolean,
        sawCardOpenBeforeFallback: Boolean,
        postCardGraceGranted: Boolean,
        recheckMs: Long,
    ): FallbackAction {
        if (hasActiveScrollingViews) return FallbackAction.KeepScrolling
        if (cardOpen) {
            return if (allowPostCardScrollGrace && !loopsCompleted) {
                FallbackAction.DeferWhileCardOpenUnlocked(recheckMs)
            } else {
                FallbackAction.WaitForCardLocked(recheckMs)
            }
        }
        if (allowPostCardScrollGrace && !loopsCompleted && sawCardOpenBeforeFallback && !postCardGraceGranted) {
            return FallbackAction.GrantPostCardGrace(POST_CARD_SCROLL_GRACE_MS)
        }
        return FallbackAction.DismissNow
    }
}
