package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import java.util.concurrent.ConcurrentHashMap

/** Which islands outlive their time because the user is reading the card opened from them, and for how long. */
internal class CardHold(
    private val longestMs: Long,
    private val now: () -> Long,
) {
    private val since = ConcurrentHashMap<String, Long>()

    /** Ask when the time of [key] is up, and again while it waits. False means that the island goes now. */
    fun waits(key: String, open: Boolean): Boolean {
        if (open && now() - since.getOrPut(key, now) < longestMs) return true
        since.remove(key)
        return false
    }

    fun forget(key: String) {
        since.remove(key)
    }

    /** An island nobody asks about any more, because it went another way, does not wait for ever. */
    fun isWaiting(notificationId: Int): Boolean {
        val oldest = now() - longestMs
        since.entries.removeIf { it.value <= oldest }
        return since.keys.any { notificationIdOf(it) == notificationId }
    }

    /** True while any card is actively being held open by the user. */
    fun isAnyWaiting(): Boolean {
        val oldest = now() - longestMs
        since.entries.removeIf { it.value <= oldest }
        return since.isNotEmpty()
    }
}

/** A notification key consists of user, package, id, tag and uid. */
internal fun notificationIdOf(key: String): Int? = key.split('|').getOrNull(2)?.toIntOrNull()
