package io.github.leekin2.xhyperisland.xposed.islanddispatch.invoke

import kotlin.math.ceil

/**
 * Android accepts about five notification updates a second from a process and silently drops the rest. When several
 * come at once, the one that gets lost is often the last, and the island then keeps showing an old state.
 *
 * This keeps the same account as Android's `RateEstimator`, only stricter, because System UI's own updates count as
 * well: an update that would be dropped waits for its turn, and of those that wait for the same notification only the
 * newest is sent. New notifications are not limited and go out at once.
 *
 * @param now milliseconds of a clock that never goes back
 * @param later runs a block after that many milliseconds, on any thread
 */
internal class UpdatePacer(
    private val now: () -> Long,
    private val later: (delayMs: Long, block: () -> Unit) -> Unit,
) {
    /** What Android still knows as posted; it remembers just as many. */
    private val shown = object : LinkedHashMap<Int, Unit>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Unit>): Boolean = size > KNOWN_MAX
    }
    private val waiting = LinkedHashMap<Int, () -> Unit>()
    private var scheduled = false
    private var intervalSecs = MAX_INTERVAL_SECS
    private var lastMs: Long? = null

    /** [send] runs right away or, when Android would drop it, a little later. The calls never overlap or change places. */
    @Synchronized
    fun post(id: Int, send: () -> Unit) {
        when {
            shown.put(id, Unit) == null -> send()
            waiting.isEmpty() && delayMs() == 0L -> sendUpdate(send)
            else -> {
                waiting[id] = send
                schedule()
            }
        }
    }

    /** The notification goes away, and with it an update that is still waiting. */
    @Synchronized
    fun forget(id: Int) {
        shown.remove(id)
        waiting.remove(id)
    }

    @Synchronized
    private fun sendNext() {
        scheduled = false
        if (delayMs() == 0L) {
            val next = waiting.entries.firstOrNull() ?: return
            waiting.remove(next.key)
            try {
                sendUpdate(next.value)
            } finally {
                schedule()
            }
        } else {
            schedule()
        }
    }

    private fun schedule() {
        if (scheduled || waiting.isEmpty()) return
        scheduled = true
        later(delayMs(), ::sendNext)
    }

    private fun sendUpdate(send: () -> Unit) {
        val time = now()
        lastMs?.let { intervalSecs = (KEEP * intervalSecs + (1 - KEEP) * (time - it) / 1000.0).coerceAtMost(MAX_INTERVAL_SECS) }
        lastMs = time
        send()
    }

    private fun delayMs(): Long {
        val last = lastMs ?: return 0L
        val pauseSecs = (MIN_INTERVAL_SECS - KEEP * intervalSecs) / (1 - KEEP)
        return ceil(pauseSecs * 1000.0 - (now() - last)).toLong().coerceAtLeast(0L)
    }

    private companion object {
        /** Weight of the past in Android's running average of the time between two updates. */
        const val KEEP = 0.7
        const val KNOWN_MAX = 100

        /** Four a second; Android's limit is five. */
        const val MIN_INTERVAL_SECS = 0.25

        /** A long quiet time must not allow a longer burst than Android's own, possibly busier, account does. */
        const val MAX_INTERVAL_SECS = 2.0
    }
}
