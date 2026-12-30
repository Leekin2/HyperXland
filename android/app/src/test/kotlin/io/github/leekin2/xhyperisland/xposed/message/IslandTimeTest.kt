package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.xposed.message.IslandTime.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandTimeTest {

    private fun download(vararg states: ProgressState, channel: String = "default", normal: Int = 5) =
        IslandTime.seconds(channel, normal, Job.PROGRESS, states.toList())

    @Test
    fun aMessageGetsTheNormalTime() {
        assertEquals(5, IslandTime.seconds("default", 5, Job.NONE))
        assertEquals(12, IslandTime.seconds("default", 12, Job.NONE, listOf(ProgressState.DOWNLOADING)))
    }

    @Test
    fun aRunningJobStaysWhileItMoves() {
        assertEquals(IslandTime.PROGRESS_SECS, download())
        assertEquals(IslandTime.PROGRESS_SECS, download(ProgressState.DOWNLOADING))
        assertEquals(IslandTime.PROGRESS_SECS, download(ProgressState.UPLOADING))
        assertEquals(IslandTime.ACTIVITY_SECS, IslandTime.seconds("default", 5, Job.ACTIVITY))
    }

    @Test
    fun aPausedJobLeavesTimeToResumeIt() {
        assertEquals(IslandTime.PAUSED_SECS, download(ProgressState.PAUSED))
        assertEquals(IslandTime.PAUSED_SECS, download(ProgressState.WAITING))
        assertEquals(IslandTime.PAUSED_SECS, IslandTime.seconds("default", 5, Job.ACTIVITY, listOf(ProgressState.PAUSED)))
        // The same order as in the download island: paused counts before complete.
        assertEquals(IslandTime.PAUSED_SECS, download(ProgressState.COMPLETE, ProgressState.PAUSED))
    }

    @Test
    fun aFinishedOrFailedJobGetsTheNormalTime() {
        assertEquals(5, download(ProgressState.COMPLETE))
        assertEquals(5, download(ProgressState.FAILED))
        assertEquals(5, download(ProgressState.PAUSED, ProgressState.FAILED))
    }

    @Test
    fun aJobNeverGetsLessThanAMessage() {
        assertEquals(60, download(ProgressState.PAUSED, normal = 60))
        assertEquals(900, download(normal = 900))
        assertEquals(7200, IslandTime.seconds("default", 7200, Job.ACTIVITY))
    }

    @Test
    fun theTimeChosenForTheChannelAlwaysCounts() {
        assertEquals(3, download(ProgressState.DOWNLOADING, channel = "3"))
        assertEquals(3, download(ProgressState.PAUSED, channel = "3"))
        assertEquals(90, IslandTime.seconds("90", 5, Job.NONE))
        assertEquals(1, download(channel = "0"))
        assertEquals(5, download(channel = "abc", normal = 20))
    }

    @Test
    fun stayWaitsForOnePassOnDefaultMessageWhenMarqueeHookIsReady() {
        val stay = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 33, textStaySecs = 5), stay)
    }

    @Test
    fun stayRespectsHigherNormalTimeoutInCapAndMinStay() {
        val stay = IslandTime.stay(
            channel = "default",
            normal = 30,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 35, textStaySecs = 30), stay)
    }

    @Test
    fun stayDoesNotWaitWhenChannelHasManualTimeout() {
        val stay = IslandTime.stay(
            channel = "8",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 8, textStaySecs = null), stay)
    }

    @Test
    fun stayUsesBoundedCapForExplicitOverridesAndNeverMaxValue() {
        val one = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = true,
        )
        val two = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "2_override",
            hasText = true,
            marqueeHookReady = true,
        )
        val nonOverride = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1",
            hasText = true,
            marqueeHookReady = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 33, textStaySecs = null), one)
        assertEquals(IslandTime.Stay(timeoutSecs = 61, textStaySecs = null), two)
        assertEquals(one, nonOverride)
    }

    @Test
    fun stayLeavesRunningJobsCountersOngoingAndUnhookedMessagesUntouched() {
        val progress = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.PROGRESS,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            isOngoing = false,
            hasText = true,
            marqueeHookReady = true,
        )
        val activity = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.ACTIVITY,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            isOngoing = false,
            hasText = true,
            marqueeHookReady = true,
        )
        val counter = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            isCounter = true,
            hasText = true,
            marqueeHookReady = true,
        )
        val hookMissing = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = false,
        )
        val hookMissingOverride = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = false,
        )
        val emptyText = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = false,
            marqueeHookReady = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = IslandTime.PROGRESS_SECS, textStaySecs = null), progress)
        assertEquals(IslandTime.Stay(timeoutSecs = IslandTime.ACTIVITY_SECS, textStaySecs = null), activity)
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null), counter)
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null), hookMissing)
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null), hookMissingOverride)
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null), emptyText)
    }

    @Test
    fun marqueeCapScalesWithTextLengthAndCapsAt60Plus5() {
        val len20 = "a".repeat(20)
        val len400 = "a".repeat(400)
        val len550 = "a".repeat(550)
        val len900 = "a".repeat(900)
        val len2000 = "a".repeat(2000)

        // Short text keeps the 28 s base budget (25 s comfortable scroll + 3 s pauses; +5 margin = 33 s).
        assertEquals(28, IslandTime.marqueeLoopBudgetSecs(len20))
        assertEquals(33, IslandTime.marqueeCapSecs(normal = 5, loops = 1, text = len20))

        // Longer text scales with the shared effectiveScrollSpeed curve up to 60 s.
        val budget400 = IslandTime.marqueeLoopBudgetSecs(len400)
        val budget550 = IslandTime.marqueeLoopBudgetSecs(len550)
        val budget900 = IslandTime.marqueeLoopBudgetSecs(len900)
        val budget2000 = IslandTime.marqueeLoopBudgetSecs(len2000)
        assertEquals(true, budget400 in 29..59)
        assertEquals(true, budget550 > budget400)
        assertEquals(true, budget550 <= IslandTime.MARQUEE_MAX_LOOP_BUDGET_SECS)
        assertEquals(IslandTime.MARQUEE_MAX_LOOP_BUDGET_SECS, budget900)
        assertEquals(IslandTime.MARQUEE_MAX_LOOP_BUDGET_SECS, budget2000)

        assertEquals(budget550 + IslandTime.MARQUEE_CAP_MARGIN_SECS, IslandTime.marqueeCapSecs(5, 1, len550))
        assertEquals(65, IslandTime.marqueeCapSecs(5, 1, len900))
        assertEquals(65, IslandTime.marqueeCapSecs(5, 1, len2000))
    }

    @Test
    fun cjkCharactersAndFontScaleGrowBudgetConsistentlyWithMarqueePace() {
        val latin220 = "a".repeat(220)
        val cjk220 = "中".repeat(220)
        val cjk500 = "中".repeat(500)

        assertEquals(28, IslandTime.marqueeLoopBudgetSecs(latin220))
        assertEquals(true, IslandTime.marqueeLoopBudgetSecs(cjk220) > 28)
        assertEquals(IslandTime.MARQUEE_MAX_LOOP_BUDGET_SECS, IslandTime.marqueeLoopBudgetSecs(cjk500))
        assertEquals(cjk220, IslandTime.widerText(latin220, cjk220))

        // Review scenario: fontScale=1.35, density=3.5, speed=200 px/s, 105-char message.
        val speedDp = IslandTime.speedDpPerSec(200, 3.5f)
        val msg105 = "W".repeat(105)
        val onePass = IslandTime.marqueeCapSecs(normal = 5, loops = 1, text = msg105, speedDpPerSec = speedDp, fontScale = 1.35f)
        val twoPass = IslandTime.marqueeCapSecs(normal = 5, loops = 2, text = msg105, speedDpPerSec = speedDp, fontScale = 1.35f)
        assertEquals(true, onePass >= 33)
        assertEquals(true, twoPass >= 61)

        // Larger fontScale increases budget for long text.
        val text350 = "a".repeat(350)
        val normalScale = IslandTime.marqueeLoopBudgetSecs(text350, speedDpPerSec = speedDp, fontScale = 1.0f)
        val largeScale = IslandTime.marqueeLoopBudgetSecs(text350, speedDpPerSec = speedDp, fontScale = 1.5f)
        assertEquals(true, largeScale > normalScale)
    }

    @Test
    fun marqueeBudgetRespectsConfiguredScrollSpeedAndTwoLoopMode() {
        val text450 = "a".repeat(450)
        val slow = IslandTime.marqueeLoopBudgetSecs(text450, speedDpPerSec = 28.5f)
        val normal = IslandTime.marqueeLoopBudgetSecs(text450, speedDpPerSec = 57f)
        val fast = IslandTime.marqueeLoopBudgetSecs(text450, speedDpPerSec = 114f)

        assertEquals(true, slow > normal)
        assertEquals(true, normal > fast)
        assertEquals(57.14f, IslandTime.speedDpPerSec(200, 3.5f), 0.1f)
        assertEquals(IslandTime.DEFAULT_MARQUEE_SPEED_DP_PER_SEC, IslandTime.speedDpPerSec(0, 3.5f), 0f)

        // Two-pass override scales the cap to two passes (+5 margin).
        val stayTwoShort = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "2_override",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "short",
        )
        val stayTwoLong = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "2_override",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(900),
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 61, textStaySecs = null), stayTwoShort)
        assertEquals(IslandTime.Stay(timeoutSecs = 125, textStaySecs = null), stayTwoLong)

        // Manual channel timeout with marquee auto-hide off stays fixed even for long text;
        // "1" and legacy "1_override" behave identically and never shorten below configured duration.
        val manual = IslandTime.stay(
            channel = "8",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(900),
        )
        val mergedOne = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(900),
        )
        val legacyOneOverride = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(900),
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 8, textStaySecs = null), manual)
        assertEquals(legacyOneOverride, mergedOne)
        assertEquals(65, mergedOne.timeoutSecs)
    }

    @Test
    fun keepUntilReadGives3600sForPlainMessagesAndRespectsManualTimeoutAndExclusions() {
        val kept = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = true,
            keepUntilRead = true,
        )
        assertEquals(
            IslandTime.Stay(
                timeoutSecs = IslandTime.ACTIVITY_SECS,
                textStaySecs = null,
                keepUntilRead = true,
                expandedTimeSecs = 5,
            ),
            kept,
        )

        // Manual per-channel timeout always takes precedence over keep-until-read.
        val manual = IslandTime.stay(
            channel = "12",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            keepUntilRead = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 12, textStaySecs = null, keepUntilRead = false), manual)

        // Counters and running jobs are unaffected by keep-until-read.
        val counter = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            isCounter = true,
            keepUntilRead = true,
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null, keepUntilRead = false), counter)

        val progress = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.PROGRESS,
            keepUntilRead = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = IslandTime.PROGRESS_SECS, textStaySecs = null, keepUntilRead = false),
            progress,
        )
    }

    @Test
    fun autoExpandAlignsExpandedTimeAndIslandTimeoutForShortAndLongDurations() {
        val longAuto = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 15, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = 15),
            longAuto,
        )

        val shortAuto = IslandTime.stay(
            channel = "default",
            normal = 3,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = true,
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 3, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = 3),
            shortAuto,
        )

        val channelWins = IslandTime.stay(
            channel = "12",
            appTimeout = "10",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeHookReady = true,
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 12, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = 12),
            channelWins,
        )

        val appWins = IslandTime.stay(
            channel = "default",
            appTimeout = "10",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeHookReady = true,
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 10, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = 10),
            appWins,
        )
    }

    @Test
    fun appTimeoutAppliesToNewChannelsWhileChannelOverrideAndJobsStayIntact() {
        assertEquals(10, IslandTime.seconds(channel = "default", appTimeout = "10", normal = 15, job = Job.NONE))
        assertEquals(8, IslandTime.seconds(channel = "8", appTimeout = "10", normal = 15, job = Job.NONE))

        // App-level explicit seconds also take precedence over keep-until-read.
        val appBeatsKeep = IslandTime.stay(
            channel = "default",
            appTimeout = "10",
            normal = 15,
            job = Job.NONE,
            keepUntilRead = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 10, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = null),
            appBeatsKeep,
        )

        // Update-only float sets expandedTime without dropping first-post marquee reading.
        val updateFloatOnly = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            autoExpand = false,
            updateExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 33, textStaySecs = 15, keepUntilRead = false, expandedTimeSecs = 15),
            updateFloatOnly,
        )

        // Running jobs never get long expandedTime values.
        val runningAuto = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.PROGRESS,
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = IslandTime.PROGRESS_SECS, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = null),
            runningAuto,
        )
    }

    @Test
    fun fifteenSecondsWithOneOverrideAndShortTextStaysAtLeastFifteenSecondsBothPaths() {
        // Path 1: auto-expanded card (firstFloat=on) -> card & island both finish at 15s.
        val expanded = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "Merhaba",
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 15, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = 15),
            expanded,
        )

        // Path 2: non-expanded island (firstFloat=off) -> cap >= 15s (MarqueeHook enforces minStaySecs=15s).
        val compact = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1_override",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "Merhaba",
            autoExpand = false,
        )
        assertEquals(true, compact.timeoutSecs >= 15)
        assertEquals(null, compact.expandedTimeSecs)
        assertEquals(
            compact,
            IslandTime.stay(
                channel = "default",
                normal = 15,
                job = Job.NONE,
                marqueeEnabled = true,
                marqueeAutoHide = "1",
                hasText = true,
                marqueeHookReady = true,
                marqueeText = "Merhaba",
                autoExpand = false,
            ),
        )
    }

    @Test
    fun stayPreferencePrecedenceTableChannelThenAppThenGlobal() {
        data class Row(
            val chTimeout: String,
            val chKeep: String,
            val appTimeout: String,
            val appKeep: String,
            val globalKeep: Boolean,
            val expectedTimeout: String,
            val expectedKeep: Boolean,
        )

        val rows = listOf(
            // Channel explicit timeout always wins over channel/app/global keep-until-read.
            Row("8", "on", "5", "on", true, "8", false),
            Row("8", "default", "15", "off", true, "8", false),
            // Y-2 core case: channel keep=on MUST beat app explicit timeout.
            Row("default", "on", "5", "off", false, "default", true),
            Row("default", "on", "15", "default", false, "default", true),
            // Channel keep=off suppresses app/global keep and falls back to app timeout (or global default).
            Row("default", "off", "10", "on", true, "10", false),
            Row("default", "off", "default", "on", true, "default", false),
            // Channel both default -> app explicit timeout beats app/global keep.
            Row("default", "default", "12", "on", true, "12", false),
            Row("default", "default", "12", "default", true, "12", false),
            // Channel both default, app timeout default -> app keep wins over global.
            Row("default", "default", "default", "on", false, "default", true),
            Row("default", "default", "default", "off", true, "default", false),
            // All default -> global keep decides.
            Row("default", "default", "default", "default", true, "default", true),
            Row("default", "default", "default", "default", false, "default", false),
        )

        for (r in rows) {
            val resolved = IslandTime.resolveStayPreference(
                channelTimeout = r.chTimeout,
                channelKeepUntilRead = r.chKeep,
                appTimeout = r.appTimeout,
                appKeepUntilRead = r.appKeep,
                defaultKeepUntilRead = r.globalKeep,
            )
            assertEquals("Row failed: $r", IslandTime.StayPreference(r.expectedTimeout, r.expectedKeep), resolved)
        }

        // End-to-end with stay(): channel keep=on + app timeout=5s yields 3600s keep-until-read.
        val pref = IslandTime.resolveStayPreference("default", "on", "5", "off", false)
        val stay = IslandTime.stay(
            channel = pref.effectiveTimeout,
            appTimeout = "default",
            normal = 5,
            job = Job.NONE,
            keepUntilRead = pref.keepUntilRead,
        )
        assertTrue(stay.keepUntilRead)
        assertEquals(IslandTime.ACTIVITY_SECS, stay.timeoutSecs)
    }

    @Test
    fun quickCardLetsAMessageLongerThanOneLineScrollOnce() {
        fun pass(chars: Int, secs: Int) = IslandTime.stay(
            channel = "default",
            normal = secs,
            job = Job.NONE,
            marqueeEnabled = true,
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(chars),
            autoExpand = true,
        ).autoExpandMarqueePass
        assertFalse(pass(chars = 20, secs = 5))
        assertTrue(pass(chars = 100, secs = 5))
        assertFalse(pass(chars = 100, secs = 15))
    }

    @Test
    fun autoExpandLongOverflowTextFinishesOneMarqueePassWithoutExtendingCard() {
        val d2Msg = "Bu cok uzun bir WhatsApp mesajidir ve kart kendiliginden acildiginda tam 15 saniye acik kalip sure dolunca ada ile birlikte kapanmalidir ekstra sayac acmamalidir."
        val d2Stay = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = d2Msg,
            autoExpand = true,
        )
        assertEquals(
            IslandTime.Stay(timeoutSecs = 15, textStaySecs = null, keepUntilRead = false, expandedTimeSecs = 15, autoExpandMarqueePass = false),
            d2Stay,
        )

        // Y-3: 300-char text overflows card -> card stays at baseSecs (5s), island allows 1 marquee pass.
        val msg300 = "a".repeat(300)
        val overflowStay = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = msg300,
            autoExpand = true,
        )
        assertEquals(5, overflowStay.expandedTimeSecs)
        assertTrue(overflowStay.autoExpandMarqueePass)
        assertEquals(null, overflowStay.textStaySecs)
        assertTrue(overflowStay.timeoutSecs >= 5 + IslandTime.MARQUEE_LOOP_BUDGET_SECS + IslandTime.MARQUEE_CAP_MARGIN_SECS)

        // If marquee is off or hook not ready, even 300-char text closes together at baseSecs.
        val marqueeOff = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = false,
            marqueeHookReady = true,
            marqueeText = msg300,
            autoExpand = true,
        )
        assertFalse(marqueeOff.autoExpandMarqueePass)
        assertEquals(5, marqueeOff.timeoutSecs)
        assertEquals(5, marqueeOff.expandedTimeSecs)

        val hookNotReady = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeHookReady = false,
            marqueeText = msg300,
            autoExpand = true,
        )
        assertFalse(hookNotReady.autoExpandMarqueePass)
        assertEquals(5, hookNotReady.timeoutSecs)
    }

    @Test
    fun updateExpandLongTextCapCoversCardPlusGraceAndPass() {
        // Long text with updateExpand=true gets enough cap for card + layout grace + 1 marquee pass + margin.
        val updateLong = IslandTime.stay(
            channel = "default",
            normal = 15,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "off",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(300),
            autoExpand = false,
            updateExpand = true,
        )
        assertEquals(15, updateLong.expandedTimeSecs)
        assertEquals(15, updateLong.textStaySecs)
        assertTrue(
            updateLong.timeoutSecs >= 15 +
                MarqueeDismissPolicy.AUTO_EXPAND_LAYOUT_GRACE_SECS +
                IslandTime.MARQUEE_LOOP_BUDGET_SECS +
                IslandTime.MARQUEE_CAP_MARGIN_SECS,
        )
    }
}
