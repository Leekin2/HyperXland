package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.xposed.message.IslandTime.Job
import org.junit.Assert.assertEquals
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
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null), nonOverride)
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

        // Manual channel timeout and fixed non-override modes remain unchanged even for long text.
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
        val fixedOne = IslandTime.stay(
            channel = "default",
            normal = 5,
            job = Job.NONE,
            marqueeEnabled = true,
            marqueeAutoHide = "1",
            hasText = true,
            marqueeHookReady = true,
            marqueeText = "a".repeat(900),
        )
        assertEquals(IslandTime.Stay(timeoutSecs = 8, textStaySecs = null), manual)
        assertEquals(IslandTime.Stay(timeoutSecs = 5, textStaySecs = null), fixedOne)
    }
}
