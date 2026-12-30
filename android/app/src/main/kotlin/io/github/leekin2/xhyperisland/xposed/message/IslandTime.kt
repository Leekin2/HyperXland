package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.data.FeatureDefaults
import kotlin.math.ceil

/** Decides how many seconds an island may stay on screen when nothing removes it earlier. */
object IslandTime {

    enum class Job {
        /** A message, or a job that has ended. */
        NONE,

        /** A job with a progress bar, such as a download. */
        PROGRESS,

        /** Navigation, a stopwatch or a workout: it may go on for long without a word. */
        ACTIVITY,
    }

    /**
     * Every update starts the time again, and the island leaves together with the notification of the job.
     * A bar that has not moved for this long usually belongs to an app the phone has closed.
     */
    const val PROGRESS_SECS = 300

    /** The time HyperOS gives its own islands. */
    const val ACTIVITY_SECS = 3600

    /** Long enough to press "Resume" on the island; the notification in the panel keeps that button. */
    const val PAUSED_SECS = 30

    /** Normal duration passed via notification extras so MarqueeHook waits for one scroll pass. */
    const val EXTRA_TEXT_STAY_SECS = "hyperisland_text_stay_secs"

    /** Marks a message island kept until read so MarqueeHook does not auto-dismiss it after a loop. */
    const val EXTRA_KEEP_UNTIL_READ = "hyperisland_keep_until_read"

    /** Marks an auto-expanded message card so MarqueeHook does not override or restart its timer. */
    const val EXTRA_AUTO_EXPAND = "hyperisland_auto_expand"

    /**
     * Marks an auto-expanded plain message whose text overflows the single-line card and should
     * finish one marquee pass on the big island after the card closes (without extending card time).
     */
    const val EXTRA_AUTO_EXPAND_MARQUEE = "hyperisland_auto_expand_marquee"

    /** Explicit auto-expanded card duration (seconds) so MarqueeHook deducts it only from minStay. */
    const val EXTRA_AUTO_EXPAND_CARD_SECS = "hyperisland_auto_expand_card_secs"

    /** Estimated single-line text width (dp) above which an auto-expanded card allows one marquee pass. */
    const val AUTO_EXPAND_OVERFLOW_DP = 1500f

    /** The same limit for a card that closes quickly: about one line, as nobody has time to open the message. */
    private const val SHORT_CARD_OVERFLOW_DP = 400f
    private const val SHORT_CARD_SECS = 10

    /** Target scroll duration (seconds) before a waiting marquee begins speeding up long text. */
    const val MARQUEE_COMFORTABLE_SCROLL_SECS = 25

    /** Start + end pause overhead per marquee pass (1.5 s start + 1.0 s end, rounded up). */
    const val MARQUEE_PASS_PAUSE_SECS = 3

    /** Maximum speed multiplier applied by waiting marquee passes for long text. */
    const val MARQUEE_MAX_SPEED_UP = 2f

    /** Minimum per-pass safety budget (fits the full 25 s comfortable scroll plus pass pauses). */
    const val MARQUEE_LOOP_BUDGET_SECS = MARQUEE_COMFORTABLE_SCROLL_SECS + MARQUEE_PASS_PAUSE_SECS

    /** Maximum per-pass safety budget so even very long messages never hold the island indefinitely. */
    const val MARQUEE_MAX_LOOP_BUDGET_SECS = 60

    const val MARQUEE_CAP_MARGIN_SECS = 5

    /** Default marquee scroll speed in dp/s when no device density/preference override is given. */
    const val DEFAULT_MARQUEE_SPEED_DP_PER_SEC = FeatureDefaults.MARQUEE_SPEED_DP_PER_SEC

    private const val MARQUEE_NARROW_CHAR_DP = 8.5f
    private const val MARQUEE_WIDE_CHAR_DP = 15.5f
    private const val MIN_MARQUEE_SPEED_DP_PER_SEC = 5f
    private const val MAX_MARQUEE_SPEED_DP_PER_SEC = 500f
    private const val MIN_FONT_SCALE = 0.5f
    private const val MAX_FONT_SCALE = 3.0f

    private const val UNREADABLE_SETTING_SECS = 5

    data class StayPreference(
        /** Effective explicit timeout string ("default" or positive seconds). */
        val effectiveTimeout: String,
        /** True when keep-until-read won at channel, app, or global level. */
        val keepUntilRead: Boolean,
    )

    /**
     * Resolves message stay precedence strictly as:
     * channel (explicit timeout or keep-until-read) -> app (explicit timeout or keep-until-read) -> global.
     */
    fun resolveStayPreference(
        channelTimeout: String,
        channelKeepUntilRead: String,
        appTimeout: String,
        appKeepUntilRead: String,
        defaultKeepUntilRead: Boolean,
    ): StayPreference {
        val chTimeout = channelTimeout.trim().ifEmpty { "default" }
        val chKeep = channelKeepUntilRead.trim().lowercase().ifEmpty { "default" }
        val aTimeout = appTimeout.trim().ifEmpty { "default" }
        val aKeep = appKeepUntilRead.trim().lowercase().ifEmpty { "default" }

        if (chTimeout != "default") {
            return StayPreference(effectiveTimeout = chTimeout, keepUntilRead = false)
        }
        if (chKeep == "on") {
            return StayPreference(effectiveTimeout = "default", keepUntilRead = true)
        }
        if (chKeep == "off") {
            return StayPreference(effectiveTimeout = aTimeout, keepUntilRead = false)
        }
        if (aTimeout != "default") {
            return StayPreference(effectiveTimeout = aTimeout, keepUntilRead = false)
        }
        if (aKeep == "on") {
            return StayPreference(effectiveTimeout = "default", keepUntilRead = true)
        }
        if (aKeep == "off") {
            return StayPreference(effectiveTimeout = "default", keepUntilRead = false)
        }
        return StayPreference(effectiveTimeout = "default", keepUntilRead = defaultKeepUntilRead)
    }

    data class Stay(
        /** Timeout sent to HyperOS (`islandTimeout`); never [Int.MAX_VALUE] for message islands. */
        val timeoutSecs: Int,
        /** Non-null when MarqueeHook should own dismissal for one pass without closing early. */
        val textStaySecs: Int? = null,
        /** True when this plain message island should stay until read/cleared/dismissed (3600 s + renewal). */
        val keepUntilRead: Boolean = false,
        /** Optional `param_island.expandedTime` seconds for auto-expanded cards; null leaves HyperOS default. */
        val expandedTimeSecs: Int? = null,
        /** True when an auto-expanded overflowing message should finish one marquee pass after card collapse. */
        val autoExpandMarqueePass: Boolean = false,
    )

    /**
     * [channel] is the setting of the channel, "default" or a number of seconds; a number always counts.
     * [normal] is the time a message gets. [states] is what the title and the text of a job say about it.
     */
    fun seconds(
        channel: String,
        normal: Int,
        job: Job,
        states: Collection<ProgressState> = emptyList(),
    ): Int = seconds(
        channel = channel,
        appTimeout = "default",
        normal = normal,
        job = job,
        states = states,
    )

    /**
     * Resolves stay duration in strict precedence: per-channel [channel] -> per-app [appTimeout] -> global [normal].
     */
    fun seconds(
        channel: String,
        appTimeout: String,
        normal: Int,
        job: Job,
        states: Collection<ProgressState> = emptyList(),
    ): Int = when {
        channel != "default" -> channel.toIntOrNull()?.coerceAtLeast(1) ?: UNREADABLE_SETTING_SECS
        appTimeout != "default" -> appTimeout.toIntOrNull()?.coerceAtLeast(1) ?: UNREADABLE_SETTING_SECS
        job == Job.NONE || ProgressState.FAILED in states -> normal
        ProgressState.PAUSED in states || ProgressState.WAITING in states -> maxOf(normal, PAUSED_SECS)
        ProgressState.COMPLETE in states -> normal
        job == Job.ACTIVITY -> maxOf(normal, ACTIVITY_SECS)
        else -> maxOf(normal, PROGRESS_SECS)
    }

    /** Converts a configured pixel speed (`pref_marquee_speed`) and display density to dp/s. */
    fun speedDpPerSec(speedPxPerSec: Int, density: Float): Float {
        if (!density.isFinite() || density <= 0f || speedPxPerSec <= 0) {
            return DEFAULT_MARQUEE_SPEED_DP_PER_SEC
        }
        return (speedPxPerSec / density).coerceIn(
            MIN_MARQUEE_SPEED_DP_PER_SEC,
            MAX_MARQUEE_SPEED_DP_PER_SEC,
        )
    }

    /**
     * Effective scroll speed shared by both [marqueeLoopBudgetSecs] and `MarqueePace.scrollPace`.
     * Works identically in px/s (with pixel [distance]) and dp/s (with dp [distance]).
     */
    fun effectiveScrollSpeed(chosenSpeed: Float, distance: Float, islandWaits: Boolean): Float {
        val base = chosenSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
        if (!islandWaits || !distance.isFinite() || distance <= 0f) return base
        return (distance / MARQUEE_COMFORTABLE_SCROLL_SECS.toFloat())
            .coerceIn(base, base * MARQUEE_MAX_SPEED_UP)
    }

    /** Approximate single-line width of [text] in dp; CJK, Hangul, full-width and emoji are wider. */
    fun estimatedWidthDp(text: String, fontScale: Float = 1f): Float {
        if (text.isEmpty()) return 0f
        var widthDp = 0f
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            index += Character.charCount(cp)
            val type = Character.getType(cp).toByte()
            if (type == Character.NON_SPACING_MARK ||
                type == Character.ENCLOSING_MARK ||
                type == Character.FORMAT
            ) {
                continue
            }
            widthDp += if (isWideCodePoint(cp)) MARQUEE_WIDE_CHAR_DP else MARQUEE_NARROW_CHAR_DP
        }
        val safeFontScale = fontScale
            .takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
            ?: 1f
        return widthDp * safeFontScale
    }

    /** Returns whichever of [first] or [second] has the greater estimated marquee width. */
    fun widerText(first: String, second: String): String =
        if (estimatedWidthDp(first) >= estimatedWidthDp(second)) first else second

    /**
     * Per-pass safety budget in seconds: derived from the same [effectiveScrollSpeed] curve as
     * `MarqueePace`, staying at [MARQUEE_LOOP_BUDGET_SECS] (28 s = 25 s scroll + 3 s pauses) for
     * short/medium text and scaling with width, [fontScale] and speed up to
     * [MARQUEE_MAX_LOOP_BUDGET_SECS] (60 s).
     */
    fun marqueeLoopBudgetSecs(
        text: String = "",
        speedDpPerSec: Float = DEFAULT_MARQUEE_SPEED_DP_PER_SEC,
        fontScale: Float = 1f,
    ): Int {
        if (text.isBlank()) return MARQUEE_LOOP_BUDGET_SECS
        val widthDp = estimatedWidthDp(text, fontScale)
        if (widthDp <= 0f) return MARQUEE_LOOP_BUDGET_SECS
        val safeSpeed = speedDpPerSec
            .takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(MIN_MARQUEE_SPEED_DP_PER_SEC, MAX_MARQUEE_SPEED_DP_PER_SEC)
            ?: DEFAULT_MARQUEE_SPEED_DP_PER_SEC
        val effectiveSpeed = effectiveScrollSpeed(safeSpeed, widthDp, islandWaits = true)
        val neededSecs = ceil((widthDp / effectiveSpeed) + MARQUEE_PASS_PAUSE_SECS).toInt()
        return neededSecs.coerceIn(MARQUEE_LOOP_BUDGET_SECS, MARQUEE_MAX_LOOP_BUDGET_SECS)
    }

    /** Upper bound on HyperOS timeout while MarqueeHook owns dismissal so an island can never get stuck. */
    fun marqueeCapSecs(
        normal: Int,
        loops: Int,
        text: String = "",
        speedDpPerSec: Float = DEFAULT_MARQUEE_SPEED_DP_PER_SEC,
        fontScale: Float = 1f,
    ): Int {
        val clampedLoops = loops.coerceIn(1, 2)
        val loopBudget = marqueeLoopBudgetSecs(text, speedDpPerSec, fontScale)
        return maxOf(normal.coerceAtLeast(1), loopBudget * clampedLoops) + MARQUEE_CAP_MARGIN_SECS
    }

    /** True when [text] is too long to read within an auto-expanded single-line card. */
    fun overflowsAutoExpandCard(text: String, fontScale: Float = 1f, cardSecs: Int = SHORT_CARD_SECS): Boolean =
        estimatedWidthDp(text, fontScale) >
            if (cardSecs < SHORT_CARD_SECS) SHORT_CARD_OVERFLOW_DP else AUTO_EXPAND_OVERFLOW_DP

    /**
     * Resolves both the HyperOS island timeout and whether MarqueeHook should wait for one pass.
     * Only applies to plain messages (`job == Job.NONE`) when the marquee hook is active.
     */
    fun stay(
        channel: String,
        normal: Int,
        job: Job,
        states: Collection<ProgressState> = emptyList(),
        marqueeEnabled: Boolean = false,
        marqueeAutoHide: String = "off",
        isOngoing: Boolean = false,
        isCounter: Boolean = false,
        hasText: Boolean = true,
        marqueeHookReady: Boolean = false,
        marqueeText: String = "",
        marqueeSpeedDpPerSec: Float = DEFAULT_MARQUEE_SPEED_DP_PER_SEC,
        marqueeFontScale: Float = 1f,
        keepUntilRead: Boolean = false,
        appTimeout: String = "default",
        autoExpand: Boolean = false,
        updateExpand: Boolean = false,
    ): Stay {
        val baseSecs = seconds(channel, appTimeout, normal, job, states)
        val hasExplicitTimeout = channel != "default" || appTimeout != "default"
        val isPlainMessage = job == Job.NONE && !isOngoing && !isCounter
        // Explicit per-channel or per-app seconds always win; keep-until-read applies only to plain messages.
        if (keepUntilRead && !hasExplicitTimeout && isPlainMessage) {
            return Stay(
                timeoutSecs = maxOf(normal.coerceAtLeast(1), ACTIVITY_SECS),
                textStaySecs = null,
                keepUntilRead = true,
                expandedTimeSecs = normal.coerceAtLeast(1),
            )
        }
        val cardExpandedTime = if (isPlainMessage && (autoExpand || updateExpand)) baseSecs else null
        val overflowsCard = hasText && overflowsAutoExpandCard(marqueeText, marqueeFontScale, baseSecs)
        if (autoExpand && isPlainMessage) {
            if (marqueeHookReady && marqueeEnabled && overflowsCard) {
                val loopBudget = marqueeLoopBudgetSecs(
                    text = marqueeText,
                    speedDpPerSec = marqueeSpeedDpPerSec,
                    fontScale = marqueeFontScale,
                )
                return Stay(
                    timeoutSecs = baseSecs +
                        MarqueeDismissPolicy.AUTO_EXPAND_LAYOUT_GRACE_SECS +
                        loopBudget +
                        MARQUEE_CAP_MARGIN_SECS,
                    textStaySecs = null,
                    keepUntilRead = false,
                    expandedTimeSecs = cardExpandedTime,
                    autoExpandMarqueePass = true,
                )
            }
            // Short/fitting text: card and island finish together at baseSecs.
            return Stay(
                timeoutSecs = baseSecs,
                textStaySecs = null,
                keepUntilRead = false,
                expandedTimeSecs = cardExpandedTime,
            )
        }
        if (!marqueeHookReady || !marqueeEnabled || isOngoing || isCounter || !hasText || job != Job.NONE) {
            return Stay(timeoutSecs = baseSecs, expandedTimeSecs = cardExpandedTime)
        }
        val mode = marqueeAutoHide.trim().lowercase()
        if (mode == "1" || mode == "2" || mode == "1_override" || mode == "2_override") {
            val loops = if (mode == "2" || mode == "2_override") 2 else 1
            val baseCap = marqueeCapSecs(
                normal = baseSecs,
                loops = loops,
                text = marqueeText,
                speedDpPerSec = marqueeSpeedDpPerSec,
                fontScale = marqueeFontScale,
            )
            val effectiveCap = if (updateExpand && overflowsCard && cardExpandedTime != null) {
                val loopBudget = marqueeLoopBudgetSecs(marqueeText, marqueeSpeedDpPerSec, marqueeFontScale)
                maxOf(
                    baseCap,
                    cardExpandedTime +
                        MarqueeDismissPolicy.AUTO_EXPAND_LAYOUT_GRACE_SECS +
                        loopBudget * loops +
                        MARQUEE_CAP_MARGIN_SECS,
                )
            } else {
                baseCap
            }
            return Stay(
                timeoutSecs = effectiveCap,
                expandedTimeSecs = cardExpandedTime,
            )
        }
        if (mode == "off" && !hasExplicitTimeout) {
            val staySecs = normal.coerceAtLeast(1)
            val baseCap = marqueeCapSecs(
                normal = staySecs,
                loops = 1,
                text = marqueeText,
                speedDpPerSec = marqueeSpeedDpPerSec,
                fontScale = marqueeFontScale,
            )
            val effectiveCap = if (updateExpand && overflowsCard && cardExpandedTime != null) {
                val loopBudget = marqueeLoopBudgetSecs(marqueeText, marqueeSpeedDpPerSec, marqueeFontScale)
                maxOf(
                    baseCap,
                    cardExpandedTime +
                        MarqueeDismissPolicy.AUTO_EXPAND_LAYOUT_GRACE_SECS +
                        loopBudget +
                        MARQUEE_CAP_MARGIN_SECS,
                )
            } else {
                baseCap
            }
            return Stay(
                timeoutSecs = effectiveCap,
                textStaySecs = staySecs,
                expandedTimeSecs = cardExpandedTime,
            )
        }
        return Stay(timeoutSecs = baseSecs, expandedTimeSecs = cardExpandedTime)
    }

    private fun isWideCodePoint(codePoint: Int): Boolean =
        codePoint in 0x1100..0x115F ||
            codePoint in 0x2E80..0xA4CF ||
            codePoint in 0xAC00..0xD7A3 ||
            codePoint in 0xF900..0xFAFF ||
            codePoint in 0xFE30..0xFE6F ||
            codePoint in 0xFF00..0xFF60 ||
            codePoint in 0xFFE0..0xFFE6 ||
            codePoint in 0x1F000..0x1FAFF ||
            codePoint in 0x20000..0x3FFFD
}
