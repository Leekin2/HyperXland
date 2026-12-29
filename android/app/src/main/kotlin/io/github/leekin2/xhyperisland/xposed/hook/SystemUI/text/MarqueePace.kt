package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.message.IslandTime

/** Maximum active time a single marquee pass may hold an island that waits for text to finish. */
internal const val MAX_WAITING_LOOP_SECONDS = IslandTime.MARQUEE_MAX_LOOP_BUDGET_SECS

internal const val MAX_WAITING_LOOP_MS = MAX_WAITING_LOOP_SECONDS * 1_000L

/** A text hidden for longer than this is looked at only once a second. */
internal const val MARQUEE_HIDDEN_LONG_MS = 10_000L

/** Gentle polling interval while the view is hidden or the text stands still. */
internal const val MARQUEE_PAUSE_POLL_MS = 200L

/** A waiting island speeds long text up so that a pass takes about this long, where that stays readable. */
internal const val COMFORTABLE_SCROLL_SECONDS = IslandTime.MARQUEE_COMFORTABLE_SCROLL_SECS.toFloat()

/** Never faster than this many times the chosen speed. */
internal const val MAX_SPEED_UP = IslandTime.MARQUEE_MAX_SPEED_UP

/**
 * Pixels a second. While an island stays open until its text has passed, a long message moves up to twice as
 * fast as the chosen speed; one that still needs more than [MAX_WAITING_LOOP_SECONDS] is cut off cleanly.
 */
internal fun scrollPace(chosenSpeed: Int, distance: Float, islandWaits: Boolean): Float =
    IslandTime.effectiveScrollSpeed(chosenSpeed.coerceAtLeast(1).toFloat(), distance, islandWaits)

/** Whether a single pass of a waiting island has reached its 60-second safety cap. */
internal fun hasExceededWaitingPassCap(activePassMs: Long, islandWaits: Boolean): Boolean =
    islandWaits && activePassMs >= MAX_WAITING_LOOP_MS

/** How soon to look again whether a hidden text is back on screen. */
internal fun hiddenMarqueePollMs(hiddenMs: Long): Long =
    if (hiddenMs < MARQUEE_HIDDEN_LONG_MS) MARQUEE_PAUSE_POLL_MS else 1_000L

/**
 * Returns 0 during active scrolling (every display frame) and a bounded delay during start/end
 * pauses so Choreographer does not wake up at 60–120 Hz while the text is stationary.
 */
internal fun marqueeNextFrameDelayMs(
    state: Int,
    elapsedMs: Long,
    startDelayMs: Long,
    endPauseMs: Long,
): Long = when (state) {
    0 -> (startDelayMs - elapsedMs).coerceIn(16L, MARQUEE_PAUSE_POLL_MS)
    2 -> (endPauseMs - elapsedMs + 1L).coerceIn(16L, MARQUEE_PAUSE_POLL_MS)
    else -> 0L
}
