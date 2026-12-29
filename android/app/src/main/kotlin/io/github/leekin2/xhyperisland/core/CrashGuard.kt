package io.github.leekin2.xhyperisland.core

/** Decides whether crashes of the host process should pause module hooks. */
object CrashGuard {
    const val LIMIT = 3
    const val WINDOW_MS = 10L * 60L * 1000L

    /**
     * LSPosed counts a System UI that ends within a minute of its start as crashed. The second time it turns
     * every module off until the phone restarts, so the first such crash already pauses ours.
     */
    const val EARLY_MS = 65L * 1000L

    /** Two crashes this close together count the same when it is not known how long the process had lived. */
    const val QUICK_WINDOW_MS = 70L * 1000L
    const val GLOBAL_KEY = "xhyperisland_guard"
    private const val START_NOTE = "xhyperisland start "

    class Crash(val at: Long, val livedMs: Long? = null)

    /** Android keeps this note for the running process and hands it back with the reason the process ended. */
    fun startNote(now: Long): ByteArray = "$START_NOTE$now".toByteArray()

    fun livedMs(note: ByteArray?, endedAt: Long): Long? {
        val text = note?.toString(Charsets.UTF_8) ?: return null
        val startedAt = if (text.startsWith(START_NOTE)) text.removePrefix(START_NOTE).toLongOrNull() else null
        return startedAt?.let { endedAt - it }?.takeIf { it >= 0 }
    }

    fun trippedAt(crashes: Collection<Crash>, ignoreBefore: Long): Long? {
        val recent = crashes.filter { it.at > ignoreBefore }.sortedBy { it.at }
        return recent.indices.lastOrNull { index ->
            val crash = recent[index]
            (crash.livedMs != null && crash.livedMs < EARLY_MS) ||
                (index >= 1 && crash.at - recent[index - 1].at <= QUICK_WINDOW_MS) ||
                (index >= LIMIT - 1 && crash.at - recent[index - (LIMIT - 1)].at <= WINDOW_MS)
        }?.let { recent[it].at }
    }

    fun isActive(trippedAt: Long, resetAt: Long, installedAt: Long): Boolean =
        trippedAt > maxOf(resetAt, installedAt)
}
