package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

class PersistentIslandManagerTest {

    private class FakeScheduler : PersistentIslandManager.Scheduler {
        data class ScheduledTask(
            val id: Int,
            val delayMs: Long,
            val task: Runnable,
            var cancelled: Boolean = false,
        )

        private var nextId = 1
        val immediate = ArrayDeque<Runnable>()
        val scheduled = mutableListOf<ScheduledTask>()
        var executedCount = 0

        override fun enqueue(task: Runnable) {
            immediate.addLast(task)
        }

        override fun schedule(
            delay: Long,
            unit: TimeUnit,
            task: Runnable,
        ): PersistentIslandManager.Cancellable {
            val item = ScheduledTask(nextId++, unit.toMillis(delay), task)
            scheduled += item
            return object : PersistentIslandManager.Cancellable {
                override fun cancel() {
                    item.cancelled = true
                }
            }
        }

        fun drainImmediate() {
            while (immediate.isNotEmpty()) {
                executedCount++
                immediate.removeFirst().run()
            }
        }

        fun activeScheduled(): List<ScheduledTask> = scheduled.filter { !it.cancelled }

        fun fireNextScheduled(): Boolean {
            val next = scheduled.firstOrNull { !it.cancelled } ?: return false
            next.cancelled = true
            executedCount++
            next.task.run()
            drainImmediate()
            return true
        }
    }

    private class FakeCallbacks : PersistentIslandManager.Callbacks<String> {
        var callEnabled = true
        var keepEnabled = true
        var interactive = true
        var locked = false
        var registerCount = 0
        var unregisterCount = 0
        var receiverActive = false

        val dropped = mutableListOf<Triple<String, PersistentIslandManager.Kind, String>>()
        val cancelledVisible = mutableListOf<Pair<String, PersistentIslandManager.Kind>>()
        val reevaluated = mutableListOf<PersistentIslandManager.PendingEntry<String>>()
        val renewedCalls = mutableListOf<PersistentIslandManager.ActiveEntry<String>>()
        var nextRenewalOutcome: (PersistentIslandManager.ActiveEntry<String>) -> PersistentIslandManager.RenewalOutcome<String> =
            { e -> PersistentIslandManager.RenewalOutcome.Renewed(e.payload, e.postTime, e.signature, e.callAnchor) }

        override fun isKindEnabled(kind: PersistentIslandManager.Kind): Boolean = when (kind) {
            PersistentIslandManager.Kind.CALL -> callEnabled
            PersistentIslandManager.Kind.KEEP_UNTIL_READ -> keepEnabled
        }

        override fun isScreenInteractive(): Boolean = interactive
        override fun isKeyguardLocked(): Boolean = locked

        override fun registerUnlockReceiver(): Boolean {
            registerCount++
            receiverActive = true
            return true
        }

        override fun unregisterUnlockReceiver() {
            unregisterCount++
            receiverActive = false
        }

        override fun onRenew(
            entry: PersistentIslandManager.ActiveEntry<String>,
        ): PersistentIslandManager.RenewalOutcome<String> {
            renewedCalls += entry
            return nextRenewalOutcome(entry)
        }

        override fun onReevaluateBlocked(entry: PersistentIslandManager.PendingEntry<String>) {
            reevaluated += entry
        }

        override fun onDropIsland(key: String, kind: PersistentIslandManager.Kind, reason: String) {
            dropped += Triple(key, kind, reason)
        }

        override fun onCancelVisibleOnly(key: String, kind: PersistentIslandManager.Kind) {
            cancelledVisible += key to kind
        }
    }

    private fun create(): Triple<PersistentIslandManager<String>, FakeScheduler, FakeCallbacks> {
        val sched = FakeScheduler()
        val cb = FakeCallbacks()
        val mgr = PersistentIslandManager(scheduler = sched, callbacks = cb)
        return Triple(mgr, sched, cb)
    }

    @Test
    fun unlockReceiverOrderNeverLeaksOrDropsAcrossInterleavedDeferAndRemove() {
        val (mgr, sched, cb) = create()
        val key = "0|com.whatsapp|23|null|100"

        // Case 1: defer -> remove before drain -> receiver registered then cleanly unregistered, no leak.
        mgr.deferUntilUnlock(key, PersistentIslandManager.Kind.CALL, 1000L, "sig1", "sbn1")
        mgr.onSourceRemoved(key, postTime = 1000L)
        sched.drainImmediate()
        assertFalse(cb.receiverActive)
        assertEquals(cb.registerCount, cb.unregisterCount)
        assertFalse(mgr.hasCallState)

        // Case 2: remove old -> defer new (higher postTime) -> receiver stays registered and unlocks once.
        mgr.deferUntilUnlock(key, PersistentIslandManager.Kind.CALL, 2000L, "sig2", "sbn2")
        sched.drainImmediate()
        assertTrue(cb.receiverActive)
        assertTrue(mgr.hasCallState)

        // Case 3: unlock fires while keyguard still briefly locked -> schedules 300ms retry, then succeeds.
        cb.locked = true
        mgr.onUnlockBroadcast(fromUserPresent = true)
        sched.drainImmediate()
        assertEquals(0, cb.reevaluated.size)
        assertEquals(1, sched.activeScheduled().size)
        assertEquals(300L, sched.activeScheduled()[0].delayMs)

        // Disabling setting before retry cancels retry and unregisters receiver cleanly.
        cb.callEnabled = false
        mgr.onSettingDisabled(PersistentIslandManager.Kind.CALL)
        sched.drainImmediate()
        assertFalse(cb.receiverActive)
        assertTrue(sched.activeScheduled().isEmpty())
        assertEquals(cb.registerCount, cb.unregisterCount)
    }

    @Test
    fun renewalChainNeverBreaksOnTemporaryGateFailureOrDeferredLockFlicker() {
        val (mgr, sched, cb) = create()
        val key = "0|com.whatsapp|23|null|100"

        mgr.recordShown(key, PersistentIslandManager.Kind.CALL, 1000L, "sig", "sbn")
        sched.drainImmediate()
        assertEquals(1, sched.activeScheduled().size)
        assertEquals(3_000_000L, sched.activeScheduled()[0].delayMs)

        // Transient failure (e.g. !islandAvailable or posted==false) -> schedules 60s retry instead of dropping.
        cb.nextRenewalOutcome = { PersistentIslandManager.RenewalOutcome.RetryTemporary }
        assertTrue(sched.fireNextScheduled())
        assertEquals(1, cb.renewedCalls.size)
        assertEquals(1, sched.activeScheduled().size)
        assertEquals(60_000L, sched.activeScheduled()[0].delayMs)

        // Next attempt sees keyguard locked -> defers until unlock and registers receiver.
        cb.nextRenewalOutcome = { PersistentIslandManager.RenewalOutcome.DeferUntilUnlock(dropVisibleIsland = true) }
        assertTrue(sched.fireNextScheduled())
        assertTrue(cb.receiverActive)
        assertEquals(1, cb.cancelledVisible.size)

        // Unlock triggers renewal, but lock flickers transiently inside onRenew -> re-defers, receiver stays active!
        cb.locked = false
        cb.nextRenewalOutcome = { PersistentIslandManager.RenewalOutcome.DeferUntilUnlock(dropVisibleIsland = false) }
        mgr.onUnlockBroadcast(fromUserPresent = true)
        sched.drainImmediate()
        assertTrue("Receiver must remain registered when renewal re-defers", cb.receiverActive)

        // Second unlock succeeds -> schedules next 50-minute renewal and unregisters receiver.
        cb.nextRenewalOutcome = { e -> PersistentIslandManager.RenewalOutcome.Renewed("sbn2", 2000L, "sig2") }
        mgr.onUnlockBroadcast(fromUserPresent = true)
        sched.drainImmediate()
        assertFalse(cb.receiverActive)
        assertEquals(1, sched.activeScheduled().size)
        assertEquals(3_000_000L, sched.activeScheduled()[0].delayMs)
    }

    @Test
    fun userDismissedCallClearsOnNonCallUpdateSoNextCallOnSameKeyOpens() {
        val (mgr, sched, _) = create()
        val key = "0|org.telegram.messenger|201|null|100"

        mgr.recordShown(key, PersistentIslandManager.Kind.CALL, 1000L, "call1", "sbn1")
        sched.drainImmediate()
        mgr.markUserDismissed(key, PersistentIslandManager.Kind.CALL, "call1", monoMs = 5000L)
        sched.drainImmediate()
        assertTrue(mgr.isCallDismissed(key))

        // Same call reposted -> still blocked.
        mgr.recordShown(key, PersistentIslandManager.Kind.CALL, 1500L, "call1", "sbn1b")
        sched.drainImmediate()
        assertTrue(mgr.isCallDismissed(key))
        assertTrue(sched.activeScheduled().isEmpty())

        // Key returns to Telegram placeholder (non-ongoing) without notification removal -> clears dismissal!
        mgr.onNonCallNotification(key, dropIsland = false)
        sched.drainImmediate()
        assertFalse(mgr.isCallDismissed(key))

        // Next real call on the same key opens and schedules renewal normally.
        mgr.recordShown(key, PersistentIslandManager.Kind.CALL, 2000L, "call2", "sbn2")
        sched.drainImmediate()
        assertFalse(mgr.isCallDismissed(key))
        assertEquals(1, sched.activeScheduled().size)
    }

    @Test
    fun keepUntilReadDismissalBlocksSameMessageOnlyAndAllowsNewMessage() {
        val (mgr, sched, _) = create()
        val key = "0|com.whatsapp|1|null|100"

        mgr.recordShown(key, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 1000L, "msgA", "sbnA")
        sched.drainImmediate()
        mgr.markUserDismissed(key, PersistentIslandManager.Kind.KEEP_UNTIL_READ, "msgA", monoMs = 2000L)
        sched.drainImmediate()

        assertTrue(mgr.isKeepDismissed(key, "msgA"))
        assertFalse(mgr.isKeepDismissed(key, "msgB"))

        // Same message repost does not reopen.
        mgr.recordShown(key, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 1500L, "msgA", "sbnA")
        sched.drainImmediate()
        assertTrue(sched.activeScheduled().isEmpty())

        // New message clears dismissal and schedules renewal.
        mgr.onNewMessageSignature(key, "msgB")
        mgr.recordShown(key, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 2000L, "msgB", "sbnB")
        sched.drainImmediate()
        assertFalse(mgr.isKeepDismissed(key, "msgB"))
        assertEquals(1, sched.activeScheduled().size)
    }

    @Test
    fun callChronometerAnchorSurvivesBackwardAndForwardClockJumps() {
        val t0Wall = 1_700_000_100_000L
        val rawStart = t0Wall - 30_000L // started 30s ago
        val t0Mono = 500_000L

        val (firstWhen, anchor1) = CallChronometerAnchor.resolve(
            previousAnchor = null,
            showChronometer = true,
            rawWhen = rawStart,
            plausibleWhen = rawStart,
            nowWallClock = t0Wall,
            monoMs = t0Mono,
        )
        assertEquals(rawStart, firstWhen)
        assertNotNull(anchor1)

        // Wall clock jumps BACKWARD by 10 minutes (plausibleWhen is now null because rawStart > now + 60s),
        // while 45 monotonic seconds have passed -> elapsed must be 30s + 45s = 75s!
        val t1Wall = t0Wall - 600_000L
        val t1Mono = t0Mono + 45_000L
        val (whenAfterBackJump, anchor2) = CallChronometerAnchor.resolve(
            previousAnchor = anchor1,
            showChronometer = true,
            rawWhen = rawStart,
            plausibleWhen = null,
            nowWallClock = t1Wall,
            monoMs = t1Mono,
        )
        assertEquals(t1Wall - 75_000L, whenAfterBackJump)
        assertEquals(anchor1, anchor2)

        // Wall clock jumps FORWARD by 5 hours while 15 more monotonic seconds pass -> elapsed = 90s!
        val t2Wall = t0Wall + 18_000_000L
        val t2Mono = t1Mono + 15_000L
        val (whenAfterFwdJump, _) = CallChronometerAnchor.resolve(
            previousAnchor = anchor2,
            showChronometer = true,
            rawWhen = rawStart,
            plausibleWhen = null,
            nowWallClock = t2Wall,
            monoMs = t2Mono,
        )
        assertEquals(t2Wall - 90_000L, whenAfterFwdJump)

        // If chronometer flag turns off, returns null.
        val (clearedWhen, clearedAnchor) = CallChronometerAnchor.resolve(
            previousAnchor = anchor2,
            showChronometer = false,
            rawWhen = rawStart,
            plausibleWhen = null,
            nowWallClock = t2Wall,
            monoMs = t2Mono,
        )
        assertNull(clearedWhen)
        assertNull(clearedAnchor)
    }

    @Test
    fun disabledSettingDoesZeroWorkWhenNoCallStateExists() {
        val (mgr, sched, cb) = create()
        assertFalse(mgr.hasCallState)
        mgr.onSettingDisabled(PersistentIslandManager.Kind.CALL)
        mgr.onNonCallNotification("0|com.whatsapp|1|null|100", dropIsland = false)
        mgr.onSourceRemoved("0|com.whatsapp|1|null|100")
        assertTrue(sched.immediate.isEmpty())
        assertEquals(0, cb.registerCount)
        assertEquals(0, cb.unregisterCount)
    }

    @Test
    fun dismissingWithoutSignatureHidesTheSameMessageAtOnce() {
        val (mgr, sched, _) = create()
        val keep = PersistentIslandManager.Kind.KEEP_UNTIL_READ
        mgr.recordShown("chat", keep, 1000L, "hello", "p")
        sched.drainImmediate()

        mgr.markUserDismissed("chat", keep, "", monoMs = 5L)
        // The queued task has not run yet.
        assertTrue(mgr.isKeepDismissed("chat", "hello"))
        assertFalse(mgr.isKeepDismissed("chat", "a new message"))
        sched.drainImmediate()
        assertTrue(mgr.isKeepDismissed("chat", "hello"))
        assertNull(mgr.activeKind("chat"))
    }

    @Test
    fun olderQueuedTaskDoesNotUndoNewerCallerChanges() {
        val (mgr, sched, _) = create()
        val call = PersistentIslandManager.Kind.CALL
        val anchor = CallChronometerAnchor(1L, 2L, 3L)
        mgr.recordShown("a", call, 1000L, "s", "p")
        sched.drainImmediate()

        mgr.recordShown("other", call, 1000L, "s", "p")
        mgr.markUserDismissed("a", call, "", monoMs = 5L)
        mgr.recordShown("b", call, 1000L, "s", "p", anchor)
        sched.immediate.removeFirst().run()
        assertTrue(mgr.isCallDismissed("a"))
        assertEquals(anchor, mgr.callChronometerAnchor("b"))

        sched.drainImmediate()
        assertTrue(mgr.isCallDismissed("a"))
        assertEquals(anchor, mgr.callChronometerAnchor("b"))

        // A removal seen by the caller is not brought back by an older task either.
        mgr.recordShown("other", call, 1001L, "s", "p")
        mgr.onSourceRemoved("a")
        sched.immediate.removeFirst().run()
        assertFalse(mgr.isCallDismissed("a"))
        sched.drainImmediate()
        assertFalse(mgr.isCallDismissed("a"))

        mgr.onSourceRemoved("b")
        mgr.onSourceRemoved("other")
        sched.drainImmediate()
        assertFalse(mgr.hasCallState)
        assertNull(mgr.callChronometerAnchor("b"))
    }

    @Test
    fun y1NonCallNotificationWhileCallIsActiveDoesNotClearKeepUntilReadDismissal() {
        val (mgr, sched, _) = create()
        val callKey = "0|com.whatsapp|500|null|100"
        val chatKey = "0|com.whatsapp|10|null|100"

        mgr.recordShown(callKey, PersistentIslandManager.Kind.CALL, 1000L, "call1", "call")
        mgr.recordShown(chatKey, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 1100L, "msg1", "chat")
        sched.drainImmediate()

        mgr.markUserDismissed(chatKey, PersistentIslandManager.Kind.KEEP_UNTIL_READ, "msg1", monoMs = 50L)
        sched.drainImmediate()
        assertTrue(mgr.isKeepDismissed(chatKey, "msg1"))

        // Even if onNonCallNotification is invoked for chatKey while a call is active,
        // KEEP_UNTIL_READ dismissal must remain intact.
        mgr.onNonCallNotification(chatKey, dropIsland = false)
        assertTrue(mgr.isKeepDismissed(chatKey, "msg1"))
        sched.drainImmediate()
        assertTrue(mgr.isKeepDismissed(chatKey, "msg1"))
        assertEquals(PersistentIslandManager.Kind.CALL, mgr.activeKind(callKey))
    }

    @Test
    fun y3PruneDisabledClearsDismissedAndPendingSoHasKeepStateBecomesFalse() {
        val (mgr, sched, cb) = create()
        val dismissedKey = "0|com.whatsapp|11|null|100"
        val pendingKey = "0|com.whatsapp|12|null|100"

        mgr.recordShown(dismissedKey, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 1000L, "m1", "pkgA")
        sched.drainImmediate()
        mgr.markUserDismissed(dismissedKey, PersistentIslandManager.Kind.KEEP_UNTIL_READ, "m1", monoMs = 10L)
        mgr.deferUntilUnlock(pendingKey, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 1001L, "m2", "pkgA")
        sched.drainImmediate()
        assertTrue(mgr.hasKeepState)
        assertTrue(mgr.isKeepDismissed(dismissedKey, "m1"))
        assertTrue(cb.receiverActive)

        // Setting turned off for pkgA -> active, pending and dismissed are all cleared.
        mgr.pruneDisabled(PersistentIslandManager.Kind.KEEP_UNTIL_READ) { _, payload -> payload != "pkgA" }
        sched.drainImmediate()

        assertFalse(mgr.hasKeepState)
        assertFalse(mgr.isKeepDismissed(dismissedKey, "m1"))
        assertFalse(cb.receiverActive)
    }

    @Test
    fun y5ClearActiveDropsKeepEntryAndTimerWithoutTouchingDismissed() {
        val (mgr, sched, _) = create()
        val key = "0|com.whatsapp|20|null|100"
        mgr.recordShown(key, PersistentIslandManager.Kind.KEEP_UNTIL_READ, 1000L, "plain", "p")
        sched.drainImmediate()
        assertEquals(1, sched.activeScheduled().size)

        // Key transitions to an OTP code / normal message -> clearActive cancels 50-min timer.
        mgr.clearActive(key, PersistentIslandManager.Kind.KEEP_UNTIL_READ)
        assertNull(mgr.activeKind(key))
        sched.drainImmediate()
        assertTrue(sched.activeScheduled().isEmpty())
        assertFalse(mgr.hasKeepState)
    }

    @Test
    fun o1RecordShownUpdatesActiveSnapshotImmediatelyForImmediateDismiss() {
        val (mgr, sched, _) = create()
        val keep = PersistentIslandManager.Kind.KEEP_UNTIL_READ

        // Caller records shown, and user dismisses BEFORE queued task executes.
        mgr.recordShown("chat1", keep, 1000L, "hello", "p")
        assertEquals(keep, mgr.activeKind("chat1"))

        mgr.markUserDismissed("chat1", keep, "", monoMs = 20L)
        assertNull(mgr.activeKind("chat1"))
        assertTrue(mgr.isKeepDismissed("chat1", "hello"))

        sched.drainImmediate()
        assertNull(mgr.activeKind("chat1"))
        assertTrue(mgr.isKeepDismissed("chat1", "hello"))
    }

    @Test
    fun o5MaxFiveKeepIslandsEvictsOldestIslandAndTimerCleanly() {
        val (mgr, sched, cb) = create()
        val keep = PersistentIslandManager.Kind.KEEP_UNTIL_READ
        for (i in 1..5) {
            mgr.recordShown("chat$i", keep, 1000L + i, "sig$i", "p$i")
        }
        sched.drainImmediate()
        assertEquals(5, sched.activeScheduled().size)
        assertTrue(cb.dropped.isEmpty())

        // 6th keep island evicts oldest ("chat1") and cancels its renewal timer.
        mgr.recordShown("chat6", keep, 2000L, "sig6", "p6")
        sched.drainImmediate()
        assertEquals(5, sched.activeScheduled().size)
        assertNull(mgr.activeKind("chat1"))
        assertEquals(keep, mgr.activeKind("chat6"))
        assertEquals(listOf(Triple("chat1", keep, "max_active_keep")), cb.dropped)
    }
}
