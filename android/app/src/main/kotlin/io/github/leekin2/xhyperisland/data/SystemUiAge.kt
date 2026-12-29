package io.github.leekin2.xhyperisland.data

/**
 * LSPosed counts a System UI that ends within a minute of its start as crashed. The second time since the
 * phone started it turns every module off until the phone restarts, so a restart may have to wait.
 */
internal object SystemUiAge {
    const val SAFE_SECONDS = 65
    private const val TICKS_PER_SECOND = 100.0
    private const val START_TIME_INDEX = 19

    /** Prints `/proc/uptime`, then the process line [secondsToWait] reads. */
    const val COMMAND = "cat /proc/uptime /proc/$(pidof com.android.systemui)/stat"

    /** Seconds until System UI may be restarted; 0 when it has run long enough or its age is unknown. */
    fun secondsToWait(output: String): Int {
        val lines = output.lines()
        val now = lines.firstOrNull()?.substringBefore(' ')?.toDoubleOrNull() ?: return 0
        // The name in brackets may contain spaces, so the fields are counted from the closing bracket.
        val startedTicks = lines.getOrNull(1)?.substringAfterLast(')', "")?.trim()?.split(' ')
            ?.getOrNull(START_TIME_INDEX)?.toLongOrNull() ?: return 0
        val age = (now - startedTicks / TICKS_PER_SECOND).toInt()
        return (SAFE_SECONDS - age).coerceIn(0, SAFE_SECONDS)
    }
}
