package io.github.leekin2.xhyperisland.xposed.message

/**
 * Tracks lifecycle state for ongoing call islands across lock/screen-off deferral,
 * 50-minute renewal deferral, user dismissal, and live setting disablement.
 *
 * Kept Android-free so every transition can be unit tested deterministically.
 */
class CallIslandTracker(private val maxEntries: Int = MAX_ENTRIES) {

    enum class PendingReason {
        /** Call notification arrived while locked or screen-off and was held back by MessageGate. */
        BLOCKED_BY_LOCK,

        /** 50-minute renewal fired while locked or screen-off; renew once the screen unlocks. */
        RENEWAL_DEFERRED,
    }

    data class PendingUnlock(
        val key: String,
        val postTime: Long,
        val reason: PendingReason,
    )

    private val activeKeys = linkedSetOf<String>()
    private val pendingUnlock = boundedMap<PendingUnlock>(maxEntries)
    private val dismissedByUser = boundedMap<Long>(maxEntries)

    @Synchronized
    fun markActive(key: String) {
        activeKeys.add(key)
        pendingUnlock.remove(key)
    }

    @Synchronized
    fun isActive(key: String): Boolean = key in activeKeys

    /**
     * Records that [key] should be re-evaluated once the device is unlocked and interactive.
     * Ignored when the user has already dismissed this call's island.
     */
    @Synchronized
    fun markPendingUnlock(key: String, postTime: Long, reason: PendingReason): Boolean {
        if (dismissedByUser.containsKey(key)) return false
        pendingUnlock[key] = PendingUnlock(key = key, postTime = postTime, reason = reason)
        return true
    }

    @Synchronized
    fun hasPendingUnlock(): Boolean = pendingUnlock.isNotEmpty()

    @Synchronized
    fun pendingCount(): Int = pendingUnlock.size

    /**
     * Drains all pending unlock evaluations so each call is re-evaluated at most once per unlock.
     * Any key dismissed by the user is filtered out.
     */
    @Synchronized
    fun drainPendingUnlock(): List<PendingUnlock> {
        if (pendingUnlock.isEmpty()) return emptyList()
        val items = pendingUnlock.values.filter { !dismissedByUser.containsKey(it.key) }
        pendingUnlock.clear()
        return items
    }

    /** Marks that the user explicitly dismissed this call's island; it must not reappear on unlock or renewal. */
    @Synchronized
    fun markUserDismissed(key: String, monoMs: Long = 0L) {
        dismissedByUser[key] = monoMs
        pendingUnlock.remove(key)
        activeKeys.remove(key)
    }

    @Synchronized
    fun isUserDismissed(key: String): Boolean = dismissedByUser.containsKey(key)

    /** Clears all state for [key] when the source call notification ends or is removed. */
    @Synchronized
    fun onCallRemoved(key: String) {
        activeKeys.remove(key)
        pendingUnlock.remove(key)
        dismissedByUser.remove(key)
    }

    /** Returns every tracked call key (active or pending) and resets all state (e.g. setting turned off). */
    @Synchronized
    fun drainAllAndClear(): Set<String> {
        val all = LinkedHashSet<String>(activeKeys.size + pendingUnlock.size)
        all.addAll(activeKeys)
        all.addAll(pendingUnlock.keys)
        activeKeys.clear()
        pendingUnlock.clear()
        dismissedByUser.clear()
        return all
    }

    companion object {
        const val MAX_ENTRIES = 64

        private fun <V> boundedMap(limit: Int): LinkedHashMap<String, V> =
            object : LinkedHashMap<String, V>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?): Boolean =
                    size > limit
            }
    }
}
