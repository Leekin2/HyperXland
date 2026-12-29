package io.github.leekin2.xhyperisland.xposed.reply

/**
 * Pure monotonic-time guard preventing accidental taps on a newly swapped island card.
 *
 * When a card is already open for one chat/app and another chat/app replaces it, taps arriving
 * within [guardWindowMs] of the swap are ignored (leaving the card open so the user sees the new
 * person and taps again). First-time cards and new messages from the same chat incur no delay.
 */
internal class CardSwitchGuard(
    private val guardWindowMs: Long = DEFAULT_GUARD_WINDOW_MS,
) {
    private data class ShownCard(
        val sourceKey: String,
        val packageName: String,
        val chat: Long,
        val expiresAtMs: Long,
    )

    private var active: ShownCard? = null
    private var previousSourceKey: String? = null
    private var switchedAtMs: Long? = null

    @Synchronized
    fun onCardShown(
        sourceKey: String,
        packageName: String,
        chat: Long,
        timeoutMs: Long,
        nowMs: Long,
        stillOpenInUi: Boolean = false,
    ) {
        val current = active
        val expiresAt = nowMs + timeoutMs.coerceAtLeast(1_000L)
        val next = ShownCard(sourceKey, packageName, chat, expiresAt)
        val wasOpen = current != null && (stillOpenInUi || nowMs < current.expiresAtMs)
        if (!wasOpen) {
            active = next
            previousSourceKey = null
            switchedAtMs = null
            return
        }
        if (isSameTarget(current!!, next)) {
            active = next
            return
        }
        previousSourceKey = current.sourceKey
        active = next
        switchedAtMs = nowMs
    }

    @Synchronized
    fun shouldIgnoreTap(sourceKey: String, nowMs: Long): Boolean {
        val switchedAt = switchedAtMs ?: return false
        val elapsed = nowMs - switchedAt
        if (elapsed < 0L || elapsed >= guardWindowMs) {
            switchedAtMs = null
            previousSourceKey = null
            return false
        }
        val current = active
        return sourceKey == current?.sourceKey || sourceKey == previousSourceKey
    }

    @Synchronized
    fun onCardClosed(sourceKey: String? = null) {
        if (sourceKey == null || active?.sourceKey == sourceKey) {
            active = null
            previousSourceKey = null
            switchedAtMs = null
        }
    }

    @Synchronized
    fun onSourceRemoved(sourceKey: String) {
        if (active?.sourceKey == sourceKey) {
            active = null
            previousSourceKey = null
            switchedAtMs = null
        }
    }

    @Synchronized
    fun clear() {
        active = null
        previousSourceKey = null
        switchedAtMs = null
    }

    private fun isSameTarget(a: ShownCard, b: ShownCard): Boolean {
        if (a.packageName != b.packageName || a.sourceKey != b.sourceKey) return false
        if (a.chat != 0L && b.chat != 0L) return a.chat == b.chat
        return true
    }

    companion object {
        const val DEFAULT_GUARD_WINDOW_MS = 700L
    }
}

/**
 * Bounded LRU tracker for chat-scoped reply/small-window PendingIntents so distinct chats never
 * overwrite each other's extras via `FLAG_UPDATE_CURRENT` and stale intents never accumulate.
 *
 * Keeps at most [maxPerSourceAction] recent chats per `(action, sourceKey)` (so an already-shown
 * card's button stays alive long enough to hit the `island.chat != entry.chat` guard) and at most
 * [maxTotal] intents overall, returning evicted handles for cancellation.
 */
internal class ReplyIntentTracker<T>(
    private val maxTotal: Int = DEFAULT_MAX_TOTAL,
    private val maxPerSourceAction: Int = DEFAULT_MAX_PER_SOURCE_ACTION,
) {
    data class Slot(
        val action: String,
        val sourceKey: String,
        val chat: Long,
    )

    private val entries = LinkedHashMap<Slot, T>(32, 0.75f, true)

    @Synchronized
    fun track(action: String, sourceKey: String, chat: Long, handle: T): List<T> {
        val slot = Slot(action, sourceKey, chat)
        val evicted = mutableListOf<T>()
        entries.remove(slot)
        entries[slot] = handle

        val sameSource = entries.entries.filter { (k, _) ->
            k.action == action && k.sourceKey == sourceKey
        }
        val excessForSource = sameSource.size - maxPerSourceAction
        if (excessForSource > 0) {
            for (i in 0 until excessForSource) {
                val old = sameSource[i]
                entries.remove(old.key)?.let(evicted::add)
            }
        }

        val iterator = entries.entries.iterator()
        while (entries.size > maxTotal && iterator.hasNext()) {
            val eldest = iterator.next()
            iterator.remove()
            evicted.add(eldest.value)
        }
        return evicted
    }

    /** The notification is gone. Its buttons are only forgotten, as a new one may already use the same key. */
    @Synchronized
    fun forgetSource(sourceKey: String) {
        entries.keys.removeAll { it.sourceKey == sourceKey }
    }

    @Synchronized
    fun clear(): List<T> {
        val all = entries.values.toList()
        entries.clear()
        return all
    }

    @Synchronized
    fun size(): Int = entries.size

    companion object {
        const val DEFAULT_MAX_TOTAL = 128
        const val DEFAULT_MAX_PER_SOURCE_ACTION = 2
    }
}
