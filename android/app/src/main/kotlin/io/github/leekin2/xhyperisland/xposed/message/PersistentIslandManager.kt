package io.github.leekin2.xhyperisland.xposed.message

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Monotonic anchor for an ongoing call chronometer so wall-clock jumps (forward or backward)
 * never cause the timer to jump, freeze at 00:00, or disappear across updates and 50-minute renewals.
 */
data class CallChronometerAnchor(
    val rawWhen: Long,
    val observedMonoMs: Long,
    val observedElapsedMs: Long,
) {
    fun adjustedWhen(nowWallClock: Long, monoMs: Long): Long =
        nowWallClock - (observedElapsedMs + (monoMs - observedMonoMs).coerceAtLeast(0L))

    companion object {
        /**
         * Resolves the effective chronometer start time and updated anchor for a call notification.
         *
         * When [showChronometer] is true and [rawWhen] matches [previousAnchor].rawWhen, the elapsed
         * duration advances strictly by monotonic time regardless of wall-clock shifts.
         */
        fun resolve(
            previousAnchor: CallChronometerAnchor?,
            showChronometer: Boolean,
            rawWhen: Long,
            plausibleWhen: Long?,
            nowWallClock: Long,
            monoMs: Long,
        ): Pair<Long?, CallChronometerAnchor?> {
            if (showChronometer && rawWhen > 0L && previousAnchor != null && previousAnchor.rawWhen == rawWhen) {
                val adjusted = previousAnchor.adjustedWhen(nowWallClock, monoMs)
                return adjusted to previousAnchor
            }
            if (plausibleWhen != null) {
                val elapsed = (nowWallClock - plausibleWhen).coerceAtLeast(0L)
                val freshAnchor = CallChronometerAnchor(
                    rawWhen = if (rawWhen > 0L) rawWhen else plausibleWhen,
                    observedMonoMs = monoMs,
                    observedElapsedMs = elapsed,
                )
                return plausibleWhen to freshAnchor
            }
            return null to null
        }
    }
}

/**
 * Single-threaded lifecycle coordinator shared by persistent islands that outlive HyperOS's 3600 s
 * `delayDeleted` limit:
 * - [Kind.CALL]: verified ongoing VoIP call islands (`pref_call_island`)
 * - [Kind.KEEP_UNTIL_READ]: "keep until read" message islands (`pref_default_keep_until_read` /
 *   `pref_channel_keep_until_read_*`)
 *
 * All state mutations, renewal timers, and unlock receiver register/unregister transitions execute
 * strictly on [scheduler] (a single-threaded queue). Lock-free snapshots expose [hasCallState],
 * [hasKeepState], [isCallDismissed], [isCallPending], [isKeepDismissed], [activeKind], and
 * [callChronometerAnchor] to `handleSbn` so notification ordering is never blocked.
 */
class PersistentIslandManager<Payload : Any>(
    private val scheduler: Scheduler,
    private val callbacks: Callbacks<Payload>,
    private val renewalIntervalSecs: Long = DEFAULT_RENEWAL_INTERVAL_SECS,
    private val temporaryRetrySecs: Long = DEFAULT_TEMPORARY_RETRY_SECS,
    private val unlockRetryDelayMs: Long = DEFAULT_UNLOCK_RETRY_DELAY_MS,
    private val maxUnlockRetries: Int = DEFAULT_MAX_UNLOCK_RETRIES,
    private val maxEntries: Int = MAX_ENTRIES,
    private val maxActiveKeepIslands: Int = DEFAULT_MAX_ACTIVE_KEEP_ISLANDS,
) {
    enum class Kind {
        CALL,
        KEEP_UNTIL_READ,
    }

    enum class PendingReason {
        BLOCKED_BY_LOCK,
        RENEWAL_DEFERRED,
    }

    interface Cancellable {
        fun cancel()
    }

    interface Scheduler {
        fun enqueue(task: Runnable)
        fun schedule(delay: Long, unit: TimeUnit, task: Runnable): Cancellable
    }

    data class ActiveEntry<Payload : Any>(
        val key: String,
        val kind: Kind,
        val postTime: Long,
        val signature: String,
        val payload: Payload,
        val callAnchor: CallChronometerAnchor? = null,
    )

    data class PendingEntry<Payload : Any>(
        val key: String,
        val kind: Kind,
        val postTime: Long,
        val signature: String,
        val payload: Payload,
        val reason: PendingReason,
    )

    sealed class RenewalOutcome<out Payload : Any> {
        data class Renewed<Payload : Any>(
            val payload: Payload,
            val postTime: Long,
            val signature: String,
            val callAnchor: CallChronometerAnchor? = null,
        ) : RenewalOutcome<Payload>()

        data class DeferUntilUnlock(val dropVisibleIsland: Boolean) : RenewalOutcome<Nothing>()
        data object RetryTemporary : RenewalOutcome<Nothing>()
        data object Dropped : RenewalOutcome<Nothing>()
    }

    interface Callbacks<Payload : Any> {
        fun isKindEnabled(kind: Kind): Boolean
        fun isScreenInteractive(): Boolean
        fun isKeyguardLocked(): Boolean
        fun registerUnlockReceiver(): Boolean
        fun unregisterUnlockReceiver()
        fun onRenew(entry: ActiveEntry<Payload>): RenewalOutcome<Payload>
        fun onReevaluateBlocked(entry: PendingEntry<Payload>)
        fun onDropIsland(key: String, kind: Kind, reason: String)
        fun onCancelVisibleOnly(key: String, kind: Kind)
    }

    private data class DismissedRecord<Payload : Any>(
        val kind: Kind,
        val signature: String,
        val monoMs: Long,
        val payload: Payload? = null,
    )

    private data class ActiveInfo(val kind: Kind, val signature: String)

    // Owned exclusively by [scheduler]'s single thread.
    // Insertion order preserves oldest-first eviction for [maxActiveKeepIslands] and [maxEntries].
    private val activeEntries = LinkedHashMap<String, ActiveEntry<Payload>>()
    private val renewalHandles = HashMap<String, Cancellable>()
    private val pendingUnlock = boundedMap<PendingEntry<Payload>>(maxEntries)
    private val dismissed = boundedMap<DismissedRecord<Payload>>(maxEntries)
    private val removedPostTimes = boundedMap<Long>(maxEntries * 2)
    private var receiverRegistered = false
    private var unlockRetryHandle: Cancellable? = null

    /** Snapshot changes made by callers whose queued task has not finished yet (see [enqueueUnderLock]). */
    private var queuedWrites = 0
    private val snapshotLock = Any()

    // Lock-free read snapshots. Callers update their own key at once under [snapshotLock] in the
    // exact same order as their task is queued; [scheduler]'s thread publishes the settled state
    // once no caller write is waiting in the queue.
    @Volatile var hasCallState: Boolean = false
        private set
    @Volatile var hasKeepState: Boolean = false
        private set
    private val dismissedSnapshot = ConcurrentHashMap<String, DismissedRecord<Payload>>()
    private val callAnchorSnapshot = ConcurrentHashMap<String, CallChronometerAnchor>()
    private val activeSnapshot = ConcurrentHashMap<String, ActiveInfo>()
    private val pendingSnapshot = ConcurrentHashMap<String, Kind>()

    /** Fast lock-free read for `handleSbn`. */
    fun isCallDismissed(key: String): Boolean = dismissedSnapshot[key]?.kind == Kind.CALL

    /** Fast lock-free read for `handleSbn`. */
    fun isCallPending(key: String): Boolean = pendingSnapshot[key] == Kind.CALL

    /** Fast lock-free read for `handleSbn`: dismissed keep-until-read stays dismissed only for the same message. */
    fun isKeepDismissed(key: String, signature: String): Boolean {
        val rec = dismissedSnapshot[key] ?: return false
        return rec.kind == Kind.KEEP_UNTIL_READ && rec.signature == signature
    }

    /** Fast lock-free read for `handleSbn` so normal updates stay immune to wall-clock shifts. */
    fun callChronometerAnchor(key: String): CallChronometerAnchor? = callAnchorSnapshot[key]

    /** Fast lock-free read for `onNotificationRemoved`. */
    fun activeKind(key: String): Kind? = activeSnapshot[key]?.kind

    fun hasAnyState(kind: Kind): Boolean = when (kind) {
        Kind.CALL -> hasCallState
        Kind.KEEP_UNTIL_READ -> hasKeepState
    }

    fun recordShown(
        key: String,
        kind: Kind,
        postTime: Long,
        signature: String,
        payload: Payload,
        callAnchor: CallChronometerAnchor? = null,
    ) {
        synchronized(snapshotLock) {
            activeSnapshot[key] = ActiveInfo(kind, signature)
            pendingSnapshot.remove(key)
            val existingDismissed = dismissedSnapshot[key]
            if (existingDismissed != null && existingDismissed.kind == Kind.KEEP_UNTIL_READ &&
                kind == Kind.KEEP_UNTIL_READ && existingDismissed.signature != signature
            ) {
                dismissedSnapshot.remove(key)
            }
            if (kind == Kind.CALL) {
                hasCallState = true
                if (callAnchor != null) callAnchorSnapshot[key] = callAnchor
            } else {
                hasKeepState = true
            }
            enqueueUnderLock {
                if (!callbacks.isKindEnabled(kind)) return@enqueueUnderLock
                val removedAt = removedPostTimes[key]
                if (removedAt != null && postTime <= removedAt) return@enqueueUnderLock
                val dis = dismissed[key]
                if (dis != null && dis.kind == kind) {
                    if (kind == Kind.CALL || dis.signature == signature) return@enqueueUnderLock
                    dismissed.remove(key)
                }
                val existing = activeEntries[key]
                if (existing != null && postTime < existing.postTime) return@enqueueUnderLock

                pendingUnlock.remove(key)
                // Re-insert so the latest shown/updated key moves to the newest position.
                activeEntries.remove(key)
                val entry = ActiveEntry(
                    key = key,
                    kind = kind,
                    postTime = postTime,
                    signature = signature,
                    payload = payload,
                    callAnchor = callAnchor,
                )
                activeEntries[key] = entry
                scheduleRenewalOnThread(key, kind, renewalIntervalSecs)
                enforceActiveLimitsOnThread(justAddedKey = key)
                syncReceiverOnThread()
                publishSnapshotsOnThread()
            }
        }
    }

    fun deferUntilUnlock(
        key: String,
        kind: Kind,
        postTime: Long,
        signature: String,
        payload: Payload,
    ) {
        synchronized(snapshotLock) {
            pendingSnapshot[key] = kind
            if (kind == Kind.CALL) hasCallState = true else hasKeepState = true
            enqueueUnderLock {
                if (!callbacks.isKindEnabled(kind)) return@enqueueUnderLock
                val removedAt = removedPostTimes[key]
                if (removedAt != null && postTime <= removedAt) return@enqueueUnderLock
                val existingDismissed = dismissed[key]
                if (existingDismissed != null && existingDismissed.kind == kind) {
                    if (kind == Kind.CALL || existingDismissed.signature == signature) return@enqueueUnderLock
                    dismissed.remove(key)
                }
                cancelRenewalOnThread(key)
                callbacks.onCancelVisibleOnly(key, kind)
                pendingUnlock[key] = PendingEntry(
                    key = key,
                    kind = kind,
                    postTime = postTime,
                    signature = signature,
                    payload = payload,
                    reason = PendingReason.BLOCKED_BY_LOCK,
                )
                syncReceiverOnThread()
                publishSnapshotsOnThread()
            }
        }
    }

    fun markUserDismissed(key: String, kind: Kind, signature: String, monoMs: Long) {
        synchronized(snapshotLock) {
            // A repost of the same message can arrive before the queued task runs.
            val shownSignature = signature.ifEmpty { activeSnapshot[key]?.signature.orEmpty() }
            activeSnapshot.remove(key)
            pendingSnapshot.remove(key)
            dismissedSnapshot[key] = DismissedRecord(kind, shownSignature, monoMs)
            if (kind == Kind.CALL) hasCallState = true else hasKeepState = true
            enqueueUnderLock {
                val active = activeEntries[key]
                val pending = pendingUnlock[key]
                val effectiveSignature = signature.ifEmpty { active?.signature ?: pending?.signature.orEmpty() }
                val effectivePayload = active?.payload ?: pending?.payload
                cancelRenewalOnThread(key)
                activeEntries.remove(key)
                pendingUnlock.remove(key)
                dismissed[key] = DismissedRecord(kind, effectiveSignature, monoMs, effectivePayload)
                syncReceiverOnThread()
                publishSnapshotsOnThread()
            }
        }
    }

    /**
     * Called when a source key previously tracked as a call (active, pending, or user-dismissed)
     * posts a non-ongoing notification (e.g., Telegram placeholder or new incoming call on the same
     * notification ID). Clears only [Kind.CALL] records and never touches [Kind.KEEP_UNTIL_READ].
     */
    fun onNonCallNotification(key: String, dropIsland: Boolean) {
        val relevant = activeKind(key) == Kind.CALL ||
            isCallDismissed(key) ||
            isCallPending(key)
        if (!relevant) return
        synchronized(snapshotLock) {
            if (activeSnapshot[key]?.kind == Kind.CALL) activeSnapshot.remove(key)
            if (pendingSnapshot[key] == Kind.CALL) pendingSnapshot.remove(key)
            dismissedSnapshot.computeIfPresent(key) { _, rec -> if (rec.kind == Kind.CALL) null else rec }
            callAnchorSnapshot.remove(key)
            enqueueUnderLock {
                val hadCall = activeEntries[key]?.kind == Kind.CALL ||
                    pendingUnlock[key]?.kind == Kind.CALL ||
                    dismissed[key]?.kind == Kind.CALL
                if (!hadCall) return@enqueueUnderLock
                if (activeEntries[key]?.kind == Kind.CALL) {
                    cancelRenewalOnThread(key)
                    activeEntries.remove(key)
                }
                if (pendingUnlock[key]?.kind == Kind.CALL) {
                    pendingUnlock.remove(key)
                }
                if (dismissed[key]?.kind == Kind.CALL) {
                    dismissed.remove(key)
                }
                if (dropIsland) {
                    callbacks.onDropIsland(key, Kind.CALL, "not_call")
                }
                syncReceiverOnThread()
                publishSnapshotsOnThread()
            }
        }
    }

    /**
     * Drops active and pending state of [kind] for [key] when the same notification key transitions
     * to another type (e.g. a plain message becomes an OTP code or live progress job).
     */
    fun clearActive(key: String, kind: Kind) {
        if (activeKind(key) != kind && pendingSnapshot[key] != kind) return
        synchronized(snapshotLock) {
            if (activeSnapshot[key]?.kind == kind) activeSnapshot.remove(key)
            if (pendingSnapshot[key] == kind) pendingSnapshot.remove(key)
            if (kind == Kind.CALL) callAnchorSnapshot.remove(key)
            enqueueUnderLock {
                var changed = false
                if (activeEntries[key]?.kind == kind) {
                    cancelRenewalOnThread(key)
                    activeEntries.remove(key)
                    changed = true
                }
                if (pendingUnlock[key]?.kind == kind) {
                    pendingUnlock.remove(key)
                    changed = true
                }
                if (changed) {
                    syncReceiverOnThread()
                    publishSnapshotsOnThread()
                }
            }
        }
    }

    /** Clears user-dismissal for a keep-until-read key when a new message with a different signature arrives. */
    fun onNewMessageSignature(key: String, newSignature: String) {
        val snap = dismissedSnapshot[key]
        if (snap != null && snap.kind == Kind.KEEP_UNTIL_READ && snap.signature != newSignature) {
            synchronized(snapshotLock) {
                dismissedSnapshot.computeIfPresent(key) { _, cur ->
                    if (cur.kind == Kind.KEEP_UNTIL_READ && cur.signature != newSignature) null else cur
                }
                enqueueUnderLock {
                    val cur = dismissed[key]
                    if (cur != null && cur.kind == Kind.KEEP_UNTIL_READ && cur.signature != newSignature) {
                        dismissed.remove(key)
                        publishSnapshotsOnThread()
                    }
                }
            }
        }
    }

    /** Drops active/pending/dismissed state when a source notification is removed or filtered out. */
    fun onSourceRemoved(key: String, postTime: Long = Long.MAX_VALUE, dropIsland: Boolean = false) {
        val hadAny = hasCallState || hasKeepState ||
            activeSnapshot.containsKey(key) ||
            pendingSnapshot.containsKey(key) ||
            dismissedSnapshot.containsKey(key) ||
            callAnchorSnapshot.containsKey(key)
        if (!hadAny) return
        synchronized(snapshotLock) {
            activeSnapshot.remove(key)
            pendingSnapshot.remove(key)
            dismissedSnapshot.remove(key)
            callAnchorSnapshot.remove(key)
            enqueueUnderLock {
                if (postTime != Long.MAX_VALUE) {
                    val prev = removedPostTimes[key] ?: Long.MIN_VALUE
                    if (postTime > prev) removedPostTimes[key] = postTime
                }
                val kind = activeEntries[key]?.kind ?: pendingUnlock[key]?.kind
                cancelRenewalOnThread(key)
                activeEntries.remove(key)
                pendingUnlock.remove(key)
                dismissed.remove(key)
                if (dropIsland && kind != null) {
                    callbacks.onDropIsland(key, kind, "source_removed")
                }
                syncReceiverOnThread()
                publishSnapshotsOnThread()
            }
        }
    }

    /** Cancels every active/pending/dismissed record for [kind] (e.g. when its setting is turned off). */
    fun onSettingDisabled(kind: Kind) {
        if (!hasAnyState(kind)) return
        synchronized(snapshotLock) {
            activeSnapshot.entries.removeIf { it.value.kind == kind }
            pendingSnapshot.entries.removeIf { it.value == kind }
            dismissedSnapshot.entries.removeIf { it.value.kind == kind }
            if (kind == Kind.CALL) {
                callAnchorSnapshot.clear()
                hasCallState = false
            } else {
                hasKeepState = false
            }
            enqueueUnderLock {
                cancelAllOnThread(kind)
            }
        }
    }

    /**
     * Drops active, pending, and dismissed entries of [kind] for which [stillEnabled] returns false
     * (per-channel or global live toggle).
     */
    fun pruneDisabled(kind: Kind, stillEnabled: (key: String, payload: Payload?) -> Boolean) {
        if (!hasAnyState(kind)) return
        synchronized(snapshotLock) {
            enqueueUnderLock {
                val keysToDrop = LinkedHashSet<String>()
                var changed = false

                val activeIter = activeEntries.entries.iterator()
                while (activeIter.hasNext()) {
                    val (k, v) = activeIter.next()
                    if (v.kind == kind && !stillEnabled(k, v.payload)) {
                        cancelRenewalOnThread(k)
                        keysToDrop += k
                        activeIter.remove()
                        changed = true
                    }
                }
                val pendingIter = pendingUnlock.entries.iterator()
                while (pendingIter.hasNext()) {
                    val (k, v) = pendingIter.next()
                    if (v.kind == kind && (k in keysToDrop || !stillEnabled(k, v.payload))) {
                        keysToDrop += k
                        pendingIter.remove()
                        changed = true
                    }
                }
                val dismissedIter = dismissed.entries.iterator()
                while (dismissedIter.hasNext()) {
                    val (k, v) = dismissedIter.next()
                    if (v.kind == kind && (k in keysToDrop || !stillEnabled(k, v.payload))) {
                        dismissedIter.remove()
                        changed = true
                    }
                }
                for (k in keysToDrop) {
                    callbacks.onDropIsland(k, kind, "setting_disabled")
                }
                if (changed) {
                    syncReceiverOnThread()
                    publishSnapshotsOnThread()
                }
            }
        }
    }

    /** Invoked by the unlock/screen-on BroadcastReceiver — schedules onto the single thread immediately. */
    fun onUnlockBroadcast(fromUserPresent: Boolean) {
        scheduler.enqueue {
            handleUnlockOnThread(fromUserPresent = fromUserPresent, attempt = 0)
        }
    }

    private fun enforceActiveLimitsOnThread(justAddedKey: String) {
        // 1. Keep at most [maxActiveKeepIslands] concurrent KEEP_UNTIL_READ proxy islands.
        if (maxActiveKeepIslands > 0) {
            var keepCount = activeEntries.values.count { it.kind == Kind.KEEP_UNTIL_READ }
            while (keepCount > maxActiveKeepIslands) {
                val eldest = activeEntries.entries.firstOrNull {
                    it.value.kind == Kind.KEEP_UNTIL_READ && it.key != justAddedKey
                } ?: break
                evictActiveOnThread(eldest.key, eldest.value.kind, "max_active_keep")
                keepCount--
            }
        }
        // 2. Cap total active entries cleanly, cancelling renewal timers and proxy islands on overflow.
        while (activeEntries.size > maxEntries) {
            val eldest = activeEntries.entries.firstOrNull { it.key != justAddedKey } ?: break
            evictActiveOnThread(eldest.key, eldest.value.kind, "capacity_evicted")
        }
    }

    private fun evictActiveOnThread(key: String, kind: Kind, reason: String) {
        cancelRenewalOnThread(key)
        activeEntries.remove(key)
        pendingUnlock.remove(key)
        callbacks.onDropIsland(key, kind, reason)
    }

    private fun cancelAllOnThread(kind: Kind) {
        val keysToDrop = LinkedHashSet<String>()
        val activeIter = activeEntries.entries.iterator()
        while (activeIter.hasNext()) {
            val (k, v) = activeIter.next()
            if (v.kind == kind) {
                cancelRenewalOnThread(k)
                keysToDrop += k
                activeIter.remove()
            }
        }
        val pendingIter = pendingUnlock.entries.iterator()
        while (pendingIter.hasNext()) {
            val (k, v) = pendingIter.next()
            if (v.kind == kind) {
                keysToDrop += k
                pendingIter.remove()
            }
        }
        val dismissedIter = dismissed.entries.iterator()
        while (dismissedIter.hasNext()) {
            if (dismissedIter.next().value.kind == kind) dismissedIter.remove()
        }
        for (k in keysToDrop) {
            callbacks.onDropIsland(k, kind, "setting_disabled")
        }
        syncReceiverOnThread()
        publishSnapshotsOnThread()
    }

    private fun handleUnlockOnThread(fromUserPresent: Boolean, attempt: Int) {
        unlockRetryHandle?.cancel()
        unlockRetryHandle = null
        if (pendingUnlock.isEmpty()) {
            syncReceiverOnThread()
            publishSnapshotsOnThread()
            return
        }
        if (!callbacks.isScreenInteractive()) return
        if (callbacks.isKeyguardLocked()) {
            if (fromUserPresent && attempt < maxUnlockRetries && pendingUnlock.isNotEmpty()) {
                unlockRetryHandle = scheduler.schedule(unlockRetryDelayMs, TimeUnit.MILLISECONDS) {
                    handleUnlockOnThread(fromUserPresent = true, attempt = attempt + 1)
                }
            }
            return
        }

        val items = pendingUnlock.values.toList()
        pendingUnlock.clear()
        for (item in items) {
            if (!callbacks.isKindEnabled(item.kind)) {
                cancelAllOnThread(item.kind)
                continue
            }
            val dis = dismissed[item.key]
            if (dis != null && dis.kind == item.kind &&
                (item.kind == Kind.CALL || dis.signature == item.signature)
            ) {
                continue
            }
            when (item.reason) {
                PendingReason.BLOCKED_BY_LOCK -> callbacks.onReevaluateBlocked(item)
                PendingReason.RENEWAL_DEFERRED -> executeRenewalOnThread(item.key, item.kind)
            }
        }
        syncReceiverOnThread()
        publishSnapshotsOnThread()
    }

    private fun scheduleRenewalOnThread(key: String, kind: Kind, delaySecs: Long) {
        cancelRenewalOnThread(key)
        val handle = scheduler.schedule(delaySecs.coerceAtLeast(1L), TimeUnit.SECONDS) {
            renewalHandles.remove(key)
            executeRenewalOnThread(key, kind)
        }
        renewalHandles[key] = handle
    }

    private fun executeRenewalOnThread(key: String, kind: Kind) {
        if (!callbacks.isKindEnabled(kind)) {
            cancelAllOnThread(kind)
            return
        }
        val entry = activeEntries[key] ?: return
        if (entry.kind != kind) return
        val dis = dismissed[key]
        if (dis != null && dis.kind == kind && (kind == Kind.CALL || dis.signature == entry.signature)) {
            activeEntries.remove(key)
            cancelRenewalOnThread(key)
            syncReceiverOnThread()
            publishSnapshotsOnThread()
            return
        }

        when (val outcome = callbacks.onRenew(entry)) {
            is RenewalOutcome.Renewed -> {
                // Re-check entry still active and not superseded during callback.
                if (activeEntries[key] === entry) {
                    activeEntries[key] = entry.copy(
                        postTime = outcome.postTime,
                        signature = outcome.signature,
                        payload = outcome.payload,
                        callAnchor = outcome.callAnchor,
                    )
                    scheduleRenewalOnThread(key, kind, renewalIntervalSecs)
                }
            }
            is RenewalOutcome.DeferUntilUnlock -> {
                if (outcome.dropVisibleIsland) {
                    callbacks.onCancelVisibleOnly(key, kind)
                }
                pendingUnlock[key] = PendingEntry(
                    key = key,
                    kind = kind,
                    postTime = entry.postTime,
                    signature = entry.signature,
                    payload = entry.payload,
                    reason = PendingReason.RENEWAL_DEFERRED,
                )
            }
            RenewalOutcome.RetryTemporary -> {
                // Keep the renewal chain alive across transient island-gate / open-reply-box delays.
                if (activeEntries[key] === entry) {
                    scheduleRenewalOnThread(key, kind, temporaryRetrySecs)
                }
            }
            RenewalOutcome.Dropped -> {
                cancelRenewalOnThread(key)
                activeEntries.remove(key)
                pendingUnlock.remove(key)
                callbacks.onDropIsland(key, kind, "renewal_dropped")
            }
        }
        syncReceiverOnThread()
        publishSnapshotsOnThread()
    }

    private fun cancelRenewalOnThread(key: String) {
        renewalHandles.remove(key)?.cancel()
    }

    private fun syncReceiverOnThread() {
        val wantReceiver = pendingUnlock.isNotEmpty()
        if (wantReceiver && !receiverRegistered) {
            receiverRegistered = callbacks.registerUnlockReceiver()
        } else if (!wantReceiver && receiverRegistered) {
            unlockRetryHandle?.cancel()
            unlockRetryHandle = null
            callbacks.unregisterUnlockReceiver()
            receiverRegistered = false
        }
    }

    /**
     * Must be called while holding [snapshotLock]. Enqueues [task] in the exact order snapshots
     * were mutated (no callbacks or IPC run under the lock) and rolls back [queuedWrites] if
     * enqueueing fails.
     */
    private fun enqueueUnderLock(task: () -> Unit) {
        queuedWrites++
        try {
            scheduler.enqueue {
                try {
                    task()
                } finally {
                    synchronized(snapshotLock) { queuedWrites-- }
                    publishSnapshotsOnThread()
                }
            }
        } catch (t: Throwable) {
            queuedWrites--
            throw t
        }
    }

    private fun publishSnapshotsOnThread() {
        val active = HashMap<String, ActiveInfo>()
        val pending = HashMap<String, Kind>()
        val anchors = HashMap<String, CallChronometerAnchor>()
        var callPresent = false
        var keepPresent = false
        for ((k, v) in activeEntries) {
            active[k] = ActiveInfo(v.kind, v.signature)
            v.callAnchor?.takeIf { v.kind == Kind.CALL }?.let { anchors[k] = it }
            if (v.kind == Kind.CALL) callPresent = true else keepPresent = true
        }
        for ((k, v) in pendingUnlock) {
            pending[k] = v.kind
            if (v.kind == Kind.CALL) callPresent = true else keepPresent = true
        }
        for (v in dismissed.values) {
            if (v.kind == Kind.CALL) callPresent = true else keepPresent = true
        }
        synchronized(snapshotLock) {
            if (queuedWrites > 0) return
            replaceContent(activeSnapshot, active)
            replaceContent(pendingSnapshot, pending)
            replaceContent(callAnchorSnapshot, anchors)
            replaceContent(dismissedSnapshot, dismissed)
            hasCallState = callPresent
            hasKeepState = keepPresent
        }
    }

    /** Updates [target] in place; unlike clear-and-refill, readers never miss an entry that stays. */
    private fun <V : Any> replaceContent(target: ConcurrentHashMap<String, V>, source: Map<String, V>) {
        for ((k, v) in source) target[k] = v
        for (k in target.keys) if (k !in source) target.remove(k)
    }

    companion object {
        const val DEFAULT_RENEWAL_INTERVAL_SECS = 3000L
        const val DEFAULT_TEMPORARY_RETRY_SECS = 60L
        const val DEFAULT_UNLOCK_RETRY_DELAY_MS = 300L
        const val DEFAULT_MAX_UNLOCK_RETRIES = 3
        const val DEFAULT_MAX_ACTIVE_KEEP_ISLANDS = 5
        const val MAX_ENTRIES = 64

        private fun <V> boundedMap(limit: Int): LinkedHashMap<String, V> =
            object : LinkedHashMap<String, V>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?): Boolean =
                    size > limit
            }
    }
}
