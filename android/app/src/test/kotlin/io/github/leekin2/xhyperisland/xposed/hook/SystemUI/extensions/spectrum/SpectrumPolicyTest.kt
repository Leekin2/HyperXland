// Partly based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumPolicyTest {

    private class FakeHandle(val sessionId: Int) {
        var closed = false
    }

    private class LeakTracker(private val rejectSessions: Set<Int> = emptySet()) {
        var openCount = 0
        var peakOpenCount = 0
        var totalOpens = 0
        var totalCloses = 0
        val openedSessions = mutableListOf<Int>()

        fun open(sessionId: Int): Any? {
            if (sessionId in rejectSessions) return null
            val handle = FakeHandle(sessionId)
            openCount++
            totalOpens++
            if (openCount > peakOpenCount) peakOpenCount = openCount
            openedSessions += sessionId
            return handle
        }

        fun close(handle: Any) {
            val fake = handle as FakeHandle
            assertFalse("Double-close detected on session ${fake.sessionId}", fake.closed)
            fake.closed = true
            openCount--
            totalCloses++
        }
    }

    // --- Issue 1 & 11: 50 ms silent frames must still advance session -> mix -> none:silent ---

    @Test
    fun silentFramesEvery50msStillTransitionSessionToMixToNone() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)

        machine.evaluate(nowMs = 1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        assertEquals(SpectrumPolicy.AudioPath.SESSION, machine.audioPath)
        assertEquals("session", machine.statusText)

        var t = 1_050L
        while (t <= 2_550L) {
            machine.onFrame(nowMs = t, hasSignal = false)
            t += 50L
        }
        assertEquals(SpectrumPolicy.AudioPath.MIX, machine.audioPath)
        assertEquals("mix", machine.statusText)
        assertEquals(0, machine.boundSessionId)
        assertEquals(1, tracker.openCount)

        while (t <= 4_100L) {
            machine.onFrame(nowMs = t, hasSignal = false)
            t += 50L
        }
        assertEquals(SpectrumPolicy.AudioPath.NONE, machine.audioPath)
        assertEquals("none:silent", machine.statusText)
        assertEquals(SpectrumPolicy.CaptureState.FALLBACK_NATIVE, machine.state)
        assertTrue(machine.showNativeFallback)
        assertEquals(0, tracker.openCount)
        assertEquals(1, tracker.peakOpenCount)
        assertEquals(listOf(42, 0), tracker.openedSessions)
    }

    // --- Issue 2: ScreenGate stays registered across screen-off/on and leaks 0 across 20 cycles ---

    @Test
    fun screenGateSurvivesScreenOffOnAndHandles20AttachDetachCycles() {
        var registerCalls = 0
        var unregisterCalls = 0
        var activeRegistrations = 0
        var peakRegistrations = 0
        var demandActive = false
        val gate = ScreenGate(
            registerReceiver = {
                registerCalls++
                activeRegistrations++
                if (activeRegistrations > peakRegistrations) peakRegistrations = activeRegistrations
            },
            unregisterReceiver = {
                unregisterCalls++
                activeRegistrations--
            },
            onInteractiveChanged = { interactive -> demandActive = interactive },
        )

        // Attach while screen on -> registered once, demand active.
        gate.onAttach { true }
        demandActive = gate.isInteractive
        assertTrue(gate.isRegistered)
        assertTrue(demandActive)
        assertEquals(1, activeRegistrations)

        // Screen off -> demand stops, receiver STAYS registered so ACTION_SCREEN_ON arrives.
        gate.onScreenChanged(false)
        assertFalse(gate.isInteractive)
        assertFalse(demandActive)
        assertTrue(gate.isRegistered)
        assertEquals(1, activeRegistrations)

        // Screen on -> demand returns immediately.
        gate.onScreenChanged(true)
        assertTrue(gate.isInteractive)
        assertTrue(demandActive)
        assertTrue(gate.isRegistered)

        // Detach -> receiver unregistered.
        gate.onDetach()
        assertFalse(gate.isRegistered)
        assertEquals(0, activeRegistrations)

        // 20 attach/detach cycles (including overlapping views): peak 1 registration, 0 at end.
        for (i in 1..20) {
            gate.onAttach { true }
            gate.onAttach { true }
            assertEquals(1, activeRegistrations)
            gate.onDetach()
            assertEquals(1, activeRegistrations)
            gate.onDetach()
            assertEquals(0, activeRegistrations)
        }
        assertEquals(1, peakRegistrations)
        assertEquals(registerCalls, unregisterCalls)

        // onDisable clears everything even while attached.
        gate.onAttach { true }
        assertEquals(1, activeRegistrations)
        gate.onDisable()
        assertEquals(0, activeRegistrations)
        assertFalse(gate.isRegistered)
    }

    // --- Issue 3: Volume steps keep open Visualizer alive; mute cleanly stops & resumes ---

    @Test
    fun volumeStepDoesNotReopenActiveVisualizerAndMuteTransitionsCleanly() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)

        machine.evaluate(nowMs = 1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 7)
        machine.onFrame(nowMs = 1_100L, hasSignal = true)
        assertEquals(1, tracker.totalOpens)

        // 10 rapid volume steps (not muted, not strong event) -> zero reopens.
        for (i in 1..10) {
            machine.evaluate(nowMs = 1_100L + i * 30L, demanded = true, playing = true, muted = false, preferredSessionId = 7)
        }
        assertEquals(1, tracker.totalOpens)
        assertEquals(1, tracker.openCount)

        // Mute -> releases handle, status = none:muted.
        machine.evaluate(nowMs = 2_000L, demanded = true, playing = true, muted = true, preferredSessionId = 7)
        assertEquals(SpectrumPolicy.CaptureState.MUTED_IDLE, machine.state)
        assertEquals("none:muted", machine.statusText)
        assertEquals(0, tracker.openCount)

        // Unmute -> opens cleanly once.
        machine.evaluate(nowMs = 2_200L, demanded = true, playing = true, muted = false, preferredSessionId = 7, strongEvent = true)
        assertEquals(SpectrumPolicy.CaptureState.PROBING, machine.state)
        assertEquals(1, tracker.openCount)
        assertEquals(2, tracker.totalOpens)
    }

    // --- Issue 4: Fallback reprobe keeps native animation visible, caps auto-retries at 3, 1s strong retry ---

    @Test
    fun fallbackReprobeKeepsNativeVisibleCapsAutoRetriesAt3AndAllowsStrongEventAfter1s() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)

        // Initial DRM-silent failure: session (42) -> mix (0) -> FALLBACK_NATIVE.
        machine.evaluate(nowMs = 1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        var t = 1_050L
        while (t <= 4_100L) {
            machine.onFrame(nowMs = t, hasSignal = false)
            t += 50L
        }
        assertEquals(SpectrumPolicy.CaptureState.FALLBACK_NATIVE, machine.state)
        assertTrue(machine.showNativeFallback)

        // 3 automatic retries (10 s apart): during PROBING showNativeFallback stays TRUE (no 3s flat bar flash).
        for (attempt in 1..3) {
            assertTrue("Expected auto-retry #$attempt to be allowed", machine.canScheduleAutoRetry)
            t = machine.nextRetryAtMs
            machine.evaluate(nowMs = t, demanded = true, playing = true, muted = false, preferredSessionId = 42, autoRetry = true)
            assertEquals(SpectrumPolicy.CaptureState.PROBING, machine.state)
            assertTrue("Native fallback must remain visible while reprobing #$attempt", machine.showNativeFallback)
            val end = t + 3_100L
            while (t <= end) {
                t += 50L
                machine.onFrame(nowMs = t, hasSignal = false)
            }
            assertEquals(SpectrumPolicy.CaptureState.FALLBACK_NATIVE, machine.state)
        }

        // After 3 automatic retries, auto-retrying stops completely.
        assertFalse(machine.canScheduleAutoRetry)
        val opensBeforeBlockedAuto = tracker.totalOpens
        machine.evaluate(nowMs = t + 60_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42, autoRetry = true)
        assertEquals(opensBeforeBlockedAuto, tracker.totalOpens)

        // Target session change (strong event) retries after 1 s (does NOT wait 10 s), still keeps native visible until signal.
        val afterFallback = t
        machine.evaluate(nowMs = afterFallback + 500L, demanded = true, playing = true, muted = false, preferredSessionId = 77)
        assertEquals(opensBeforeBlockedAuto, tracker.totalOpens) // < 1 s cooldown

        machine.evaluate(nowMs = afterFallback + 1_100L, demanded = true, playing = true, muted = false, preferredSessionId = 77)
        assertEquals(SpectrumPolicy.CaptureState.PROBING, machine.state)
        assertEquals(77, machine.boundSessionId)
        assertTrue(machine.showNativeFallback)

        // Real signal arrives -> switches seamlessly to live bars.
        machine.onFrame(nowMs = afterFallback + 1_150L, hasSignal = true)
        assertEquals(SpectrumPolicy.CaptureState.LIVE_ACTIVE, machine.state)
        assertFalse(machine.showNativeFallback)
        assertEquals(1, tracker.peakOpenCount)
        machine.stopAll()
        assertEquals(0, tracker.openCount)
    }

    // --- Issue 5: Verified song long silence never drops to fake native animation ---

    @Test
    fun verifiedSongLongSilenceStaysInSilentHoldInsteadOfFallback() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)

        machine.evaluate(nowMs = 1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        machine.onFrame(nowMs = 1_050L, hasSignal = true)
        assertEquals(SpectrumPolicy.CaptureState.LIVE_ACTIVE, machine.state)
        assertFalse(machine.showNativeFallback)

        // 50 ms silent frames for 12 s:
        // 450 ms -> LIVE_SILENT_HOLD -> +3.5 s reopen 42 -> +1.5 s try mix (0) -> +1.5 s return to 42 in LIVE_SILENT_HOLD.
        var t = 1_100L
        while (t <= 13_000L) {
            machine.onFrame(nowMs = t, hasSignal = false)
            assertFalse("Verified song must never flash fake native Lottie at t=$t", machine.showNativeFallback)
            t += 50L
        }
        assertEquals(SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD, machine.state)
        assertEquals(SpectrumPolicy.AudioPath.SESSION, machine.audioPath)
        assertEquals(42, machine.boundSessionId)
        assertEquals(1, tracker.openCount)
        assertEquals(listOf(42, 42, 0, 42), tracker.openedSessions)

        // Real audio returns -> immediately LIVE_ACTIVE without reopening.
        machine.onFrame(nowMs = 13_050L, hasSignal = true)
        assertEquals(SpectrumPolicy.CaptureState.LIVE_ACTIVE, machine.state)
        assertEquals(listOf(42, 42, 0, 42), tracker.openedSessions)
        assertEquals(1, tracker.peakOpenCount)
        machine.stopAll()
        assertEquals(0, tracker.openCount)
    }

    /** Feeds one frame every 50 ms and the ordinary 3 s check, the way the running capture does. */
    private fun SpectrumSessionMachine.play(
        from: Long,
        until: Long,
        preferred: Int = 42,
        checkEveryMs: Long = 3_000L,
        onStep: (Long) -> Unit = {},
        hears: (Int) -> Boolean,
    ): Long {
        var t = from
        while (t <= until) {
            if (t % checkEveryMs == 0L) {
                evaluate(t, demanded = true, playing = true, muted = false, preferredSessionId = preferred)
            }
            onFrame(t, hears(boundSessionId))
            onStep(t)
            t += 50L
        }
        return t
    }

    @Test
    fun ordinaryChecksDoNotCutTheQuietRecoveryShort() {
        // Whatever the moment of the 3 s check, a long silence in a heard song never ends in the native animation.
        for (offset in 0L until 3_000L step 250L) {
            val tracker = LeakTracker()
            val machine = SpectrumSessionMachine(tracker::open, tracker::close)
            val start = 3_000L + offset
            machine.evaluate(start, demanded = true, playing = true, muted = false, preferredSessionId = 42)
            machine.onFrame(start + 50L, hasSignal = true)
            machine.play(start + 100L, start + 40_000L, onStep = {
                assertFalse("offset=$offset t=$it", machine.showNativeFallback)
            }) { false }
            assertEquals(SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD, machine.state)
            assertEquals(42, machine.boundSessionId)
            assertEquals("offset=$offset", listOf(42, 42, 0, 42), tracker.openedSessions)
            assertEquals(1, tracker.peakOpenCount)
        }
    }

    @Test
    fun deafSessionStaysOnTheMixUntilSomethingChanges() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        machine.evaluate(3_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        machine.onFrame(3_050L, hasSignal = true)
        // From now on only the mix hears the song.
        var t = machine.play(3_100L, 60_000L) { it == 0 }
        assertEquals(SpectrumPolicy.CaptureState.LIVE_ACTIVE, machine.state)
        assertEquals(SpectrumPolicy.AudioPath.MIX, machine.audioPath)
        assertEquals(listOf(42, 42, 0), tracker.openedSessions)

        // A new track in a new session is tried on its own again.
        t = machine.play(t, t + 6_000L, preferred = 43) { it == 43 }
        assertEquals(43, machine.boundSessionId)
        assertEquals(SpectrumPolicy.CaptureState.LIVE_ACTIVE, machine.state)
        assertEquals(1, tracker.peakOpenCount)
    }

    @Test
    fun gapBetweenTwoTracksKeepsTheSession() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        machine.evaluate(1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        machine.onFrame(1_050L, hasSignal = true)
        // The player reports no active session while it loads the next track.
        machine.evaluate(1_100L, demanded = true, playing = true, muted = false, preferredSessionId = 0)
        assertEquals(42, machine.boundSessionId)
        machine.evaluate(1_300L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        assertEquals(listOf(42), tracker.openedSessions)
        // Another player took over and its session is not known yet: only then the mix is used.
        machine.evaluate(1_400L, demanded = true, playing = true, muted = false, preferredSessionId = 0, strongEvent = true)
        assertEquals(0, machine.boundSessionId)
        assertEquals(1, tracker.openCount)
    }

    @Test
    fun newOutputReopensOnlyTheMixAndNeverShowsTheNativeAnimation() {
        fun switchOutput(preferred: Int): List<Int> {
            val tracker = LeakTracker()
            val machine = SpectrumSessionMachine(tracker::open, tracker::close)
            machine.evaluate(1_000L, demanded = true, playing = true, muted = false, preferredSessionId = preferred)
            machine.onFrame(1_050L, hasSignal = true)
            machine.evaluate(
                1_100L, demanded = true, playing = true, muted = false, preferredSessionId = preferred,
                strongEvent = true, routeChanged = true,
            )
            // The headset needs two seconds to start; the bars rest meanwhile.
            val end = machine.play(1_150L, 3_100L, preferred, onStep = { assertFalse(machine.showNativeFallback) }) { false }
            machine.onFrame(end, hasSignal = true)
            assertEquals(SpectrumPolicy.CaptureState.LIVE_ACTIVE, machine.state)
            assertEquals(1, tracker.peakOpenCount)
            return tracker.openedSessions
        }
        assertEquals(listOf(42), switchOutput(42))
        assertEquals(listOf(0, 0, 0), switchOutput(0))
    }

    @Test
    fun hopelessRouteKeepsTheNativeAnimationAfterScreenOff() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        machine.evaluate(3_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        assertFalse(machine.showNativeFallback)
        machine.play(3_050L, 7_000L) { false }
        assertTrue(machine.showNativeFallback)

        machine.evaluate(8_000L, demanded = false, playing = true, muted = false, preferredSessionId = 42)
        assertFalse(machine.showNativeFallback)
        machine.evaluate(9_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42, strongEvent = true)
        assertEquals(SpectrumPolicy.CaptureState.PROBING, machine.state)
        assertTrue(machine.showNativeFallback)

        // Once something is heard, the next start shows the bars at once again.
        machine.onFrame(9_050L, hasSignal = true)
        assertFalse(machine.showNativeFallback)
        machine.stopAll()
        machine.evaluate(10_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42, strongEvent = true)
        assertFalse(machine.showNativeFallback)
    }

    @Test
    fun retriesAfterAServerRestartEndWhenTheSongStaysSilent() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        machine.evaluate(3_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        machine.onServerDied(3_100L)
        var t = 3_150L
        while (t < 200_000L) {
            if (machine.canScheduleAutoRetry && t >= machine.nextRetryAtMs) {
                machine.evaluate(t, demanded = true, playing = true, muted = false, preferredSessionId = 42, autoRetry = true)
            }
            machine.onFrame(t, hasSignal = false)
            t += 50L
        }
        assertFalse(machine.canScheduleAutoRetry)
        assertEquals(0, tracker.openCount)
        // First open, the one after the restart and three retries, each on the session and then on the mix.
        assertEquals(9, tracker.totalOpens)
    }

    @Test
    fun captureThatNeverAnswersIsNoticedEvenWhileResting() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        machine.evaluate(3_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        machine.onFrame(3_050L, hasSignal = true)
        val t = machine.play(3_100L, 12_000L) { false }
        assertEquals(SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD, machine.state)
        // No more frames at all: the session is given up for the mix, then for the native animation.
        machine.onWatchdog(t + 1_500L)
        assertEquals(0, machine.boundSessionId)
        machine.onWatchdog(t + 3_000L)
        assertEquals(SpectrumPolicy.CaptureState.FALLBACK_NATIVE, machine.state)
        assertEquals(0, tracker.openCount)
    }

    // --- Issue 6: Fast-then-sparse host visibility check schedule ---

    @Test
    fun hostCheckBackoffStartsFastThenSlowsTo3s() {
        assertEquals(100L, SpectrumPolicy.hostCheckDelayMs(-1))
        assertEquals(100L, SpectrumPolicy.hostCheckDelayMs(0))
        assertEquals(200L, SpectrumPolicy.hostCheckDelayMs(1))
        assertEquals(400L, SpectrumPolicy.hostCheckDelayMs(2))
        assertEquals(800L, SpectrumPolicy.hostCheckDelayMs(3))
        assertEquals(1_500L, SpectrumPolicy.hostCheckDelayMs(4))
        assertEquals(3_000L, SpectrumPolicy.hostCheckDelayMs(5))
        assertEquals(3_000L, SpectrumPolicy.hostCheckDelayMs(20))
    }

    // --- Issue 9: SpectrumMotion skips draw frames when bars are already at rest ---

    @Test
    fun motionSkipsDrawFramesWhenSilentAndAtRest() {
        val motion = SpectrumMotion()
        val silence = FloatArray(SpectrumDsp.BARS)
        val loud = FloatArray(SpectrumDsp.BARS) { 0.8f }

        motion.playing(true)
        // Already at rest (0) and receiving silent frames -> no draw needed.
        assertFalse(motion.frame(silence, 100L))
        assertFalse(motion.frame(silence, 150L))

        // Loud frame arrives -> draw needed.
        assertTrue(motion.frame(loud, 200L))
        assertTrue(motion.advance(32f))

        // Silent frame while bars are still elevated -> draw needed to decay smoothly.
        assertTrue(motion.frame(silence, 250L))
        // Advance until fully settled at rest.
        repeat(40) { motion.advance(32f) }
        assertTrue(motion.isAtRest())

        // Once back at rest, further 20 Hz silent frames request 0 draws.
        assertFalse(motion.frame(silence, 1_600L))
        assertFalse(motion.frame(silence, 1_650L))
    }

    // --- Issue 10: Real AudioSessionSelector.select tests (dead code removed) ---

    @Test
    fun audioSessionSelectorHandlesTwoSessionsMutedAppSoundPoolAndUnknownUsage() {
        // Two active sessions for same app: picks unmuted newer media session, ignores SoundPool and alarm.
        val sel = AudioSessionSelector.select(
            10123,
            listOf(
                AudioSessionSelector.Candidate(10123, 10, true, true, 1, 1, true, 0),   // muted
                AudioSessionSelector.Candidate(10123, 11, true, true, 3, 1, false, 0),  // SoundPool (ignored)
                AudioSessionSelector.Candidate(10123, 12, true, false, 1, 4, false, 0), // USAGE_ALARM (ignored)
                AudioSessionSelector.Candidate(10123, 13, true, true, 1, 1, false, 0),  // active unmuted #1
                AudioSessionSelector.Candidate(10123, 14, true, true, 1, 1, false, 0),  // active unmuted #2 (newer)
                AudioSessionSelector.Candidate(10999, 20, true, true, 1, 1, false, 0),  // other app
            ),
        )
        assertEquals(14, sel.sessionId())
        assertEquals(10123, sel.matchedUid())
        assertFalse(sel.perAppMuted())

        // Matching app muted -> perAppMuted = true.
        val mutedSameApp = AudioSessionSelector.select(
            10123,
            listOf(AudioSessionSelector.Candidate(10123, 30, true, true, 1, 1, true, 0)),
        )
        assertEquals(30, mutedSameApp.sessionId())
        assertTrue(mutedSameApp.perAppMuted())

        // Unknown / other app muted while preferredUid is 10123 -> must NOT mute 10123.
        val mutedOtherApp = AudioSessionSelector.select(
            10123,
            listOf(AudioSessionSelector.Candidate(10999, 40, true, true, 1, 1, true, 2)),
        )
        assertFalse(mutedOtherApp.perAppMuted())

        // Unrecognized non-media usage only -> falls back to mix (0).
        val unknownOnly = AudioSessionSelector.select(
            10123,
            listOf(AudioSessionSelector.Candidate(10123, 50, true, false, 1, 4, false, 0)),
        )
        assertEquals(0, unknownOnly.sessionId())

        // Paused update from another player does not clobber active player.
        assertTrue(SpectrumPolicy.shouldIgnorePausedMediaUpdate("spotify|1", true, "youtube|2", false))
        assertFalse(SpectrumPolicy.shouldIgnorePausedMediaUpdate("spotify|1", true, "spotify|1", false))
        assertFalse(SpectrumPolicy.shouldIgnorePausedMediaUpdate("spotify|1", true, "youtube|2", true))
    }

    // --- Issue 11 & Leak/ServerDied tests ---

    @Test
    fun statusReasonsServerDiedBackoffAnd20CycleLeakTest() {
        // Uninitialized engine reports "none:off".
        assertEquals("none:off", SpectrumPolicy.ROUTE_NONE_OFF)

        // Blocked open (both session and mix fail) -> "none:blocked".
        val blockedTracker = LeakTracker(rejectSessions = setOf(42, 0))
        val blocked = SpectrumSessionMachine(blockedTracker::open, blockedTracker::close)
        assertEquals("none:idle", blocked.statusText)
        blocked.evaluate(nowMs = 1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        assertEquals("none:blocked", blocked.statusText)
        assertEquals(0, blockedTracker.openCount)

        // Server died -> "none:server" + 1s, 3s, 10s, 10s backoff.
        val tracker = LeakTracker(rejectSessions = setOf(99))
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        machine.evaluate(nowMs = 1_000L, demanded = true, playing = true, muted = false, preferredSessionId = 7)
        assertEquals(1_000L, machine.onServerDied(1_100L))
        assertEquals("none:server", machine.statusText)
        machine.evaluate(nowMs = 2_200L, demanded = true, playing = true, muted = false, preferredSessionId = 7, autoRetry = true)
        assertEquals(3_000L, machine.onServerDied(2_300L))
        machine.evaluate(nowMs = 5_400L, demanded = true, playing = true, muted = false, preferredSessionId = 7, autoRetry = true)
        assertEquals(10_000L, machine.onServerDied(5_500L))
        machine.evaluate(nowMs = 15_600L, demanded = true, playing = true, muted = false, preferredSessionId = 7, autoRetry = true)
        machine.onFrame(nowMs = 15_700L, hasSignal = true)
        assertEquals(1_000L, machine.onServerDied(15_800L))
        machine.stopAll()
        assertEquals("none:idle", machine.statusText)

        // 20 open/switch/silent/watchdog/stop cycles: at most 1 open Visualizer at any moment, 0 at end.
        var t = 20_000L
        for (cycle in 1..20) {
            val session = if (cycle % 4 == 0) 99 else cycle
            machine.evaluate(t, demanded = true, playing = true, muted = false, preferredSessionId = session, strongEvent = true)
            assertTrue(tracker.openCount <= 1)
            t += 100L
            machine.onFrame(t, hasSignal = false)
            t += 1_550L
            machine.onFrame(t, hasSignal = false)
            assertTrue(tracker.openCount <= 1)
            t += 100L
            if (cycle % 3 == 0) machine.onServerDied(t) else machine.stopAll()
            assertEquals(0, tracker.openCount)
            t += 11_000L
        }
        assertEquals(1, tracker.peakOpenCount)
        assertEquals(tracker.totalOpens, tracker.totalCloses)
    }

    @Test
    fun colorSanitizationAndFrameRateCap() {
        assertEquals(0xFFFFFFFF.toInt(), SpectrumPolicy.sanitizeCoverColor(0))
        assertEquals(0xFFFFFFFF.toInt(), SpectrumPolicy.sanitizeCoverColor(0xFF000000.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), SpectrumPolicy.sanitizeCoverColor(0xFF121212.toInt()))
        assertEquals(0xFFFF8040.toInt(), SpectrumPolicy.sanitizeCoverColor(0x00FF8040))
        assertEquals(0xFF57F2FF.toInt(), SpectrumPolicy.sanitizeCoverColor(0xFF57F2FF.toInt()))

        assertEquals(0L, SpectrumPolicy.frameWaitMs(nowMs = 1_000L, lastDrawMs = 0L))
        assertEquals(22L, SpectrumPolicy.frameWaitMs(nowMs = 1_010L, lastDrawMs = 1_000L))
        assertEquals(0L, SpectrumPolicy.frameWaitMs(nowMs = 1_029L, lastDrawMs = 1_000L))
        assertEquals(0L, SpectrumPolicy.frameWaitMs(nowMs = 1_050L, lastDrawMs = 1_000L))
    }

    @Test
    fun consecutiveCaptureErrorsStopAfterThreeRetries() {
        val tracker = LeakTracker()
        val machine = SpectrumSessionMachine(tracker::open, tracker::close)
        var t = 1_000L
        machine.evaluate(t, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        assertEquals(1, tracker.openCount)
        machine.onCaptureError(t + 50L)
        assertEquals(SpectrumPolicy.CaptureState.FALLBACK_NATIVE, machine.state)
        assertEquals("none:${SpectrumPolicy.REASON_BLOCKED}", machine.statusText)
        assertTrue(machine.showNativeFallback)
        assertEquals(0, tracker.openCount)

        repeat(SpectrumPolicy.MAX_AUTO_RETRIES) { attempt ->
            assertTrue("retry $attempt should be scheduled", machine.canScheduleAutoRetry)
            t = machine.nextRetryAtMs
            machine.evaluate(t, demanded = true, playing = true, muted = false, preferredSessionId = 42, autoRetry = true)
            assertEquals(1, tracker.openCount)
            machine.onCaptureError(t + 50L)
            assertEquals(SpectrumPolicy.CaptureState.FALLBACK_NATIVE, machine.state)
            assertEquals(0, tracker.openCount)
        }

        assertFalse(machine.canScheduleAutoRetry)
        assertEquals(Long.MAX_VALUE, machine.nextRetryAtMs)
        // Further ordinary checks or auto-retries must not reopen the Visualizer.
        machine.evaluate(t + 20_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42)
        machine.evaluate(t + 30_000L, demanded = true, playing = true, muted = false, preferredSessionId = 42, autoRetry = true)
        assertEquals(0, tracker.openCount)
        assertEquals(1 + SpectrumPolicy.MAX_AUTO_RETRIES, tracker.totalOpens)
        assertEquals(tracker.totalOpens, tracker.totalCloses)
    }
}
