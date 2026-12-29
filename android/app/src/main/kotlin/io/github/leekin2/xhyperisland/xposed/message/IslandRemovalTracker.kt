package io.github.leekin2.xhyperisland.xposed.message

/**
 * Tracks recently shown app islands so non-user source removals within [WINDOW_MS]
 * can be recorded in the status report without keeping any notification text.
 */
internal class IslandRemovalTracker(private val maxEntries: Int = MAX_ENTRIES) {

    data class Shown(
        val packageName: String,
        val kind: String,
        val shownAtMonoMs: Long,
    )

    data class Removal(
        val packageName: String,
        val kind: String,
        val reason: String,
    )

    private val shown = LinkedHashMap<String, Shown>(64, 0.75f, true)

    @Synchronized
    fun recordShown(key: String, packageName: String, kind: String, monoMs: Long) {
        shown[key] = Shown(packageName = packageName, kind = kind, shownAtMonoMs = monoMs)
        while (shown.size > maxEntries) {
            val oldest = shown.keys.firstOrNull() ?: break
            shown.remove(oldest)
        }
    }

    /**
     * Consumes [key] and returns a GONE log entry when the source notification was removed
     * within [WINDOW_MS] for a non-user reason.
     */
    @Synchronized
    fun onRemoved(key: String, reason: Int, monoMs: Long): Removal? {
        val entry = shown.remove(key) ?: return null
        val label = reasonLabel(reason) ?: return null
        val elapsedMs = monoMs - entry.shownAtMonoMs
        if (elapsedMs < 0L || elapsedMs > WINDOW_MS) return null
        val secs = elapsedMs / 1_000L
        return Removal(
            packageName = entry.packageName,
            kind = entry.kind,
            reason = "$label ${secs}s",
        )
    }

    companion object {
        const val WINDOW_MS = 30_000L
        const val MAX_ENTRIES = 200

        /**
         * Maps NotificationListenerService removal codes; returns null for user dismissals
         * (1=click, 2=cancel, 3=cancel_all) and unknown negative placeholders.
         */
        fun reasonLabel(reason: Int): String? = when (reason) {
            1, 2, 3 -> null
            5 -> "package_stopped"
            8, 9 -> "app_cancelled"
            10, 11 -> "listener"
            19 -> "timeout"
            else -> if (reason >= 0) "reason_$reason" else null
        }
    }
}
