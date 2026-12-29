package io.github.leekin2.xhyperisland.data

/**
 * In safe mode LSPosed keeps every module off until the phone restarts, while its service answers as if
 * nothing had happened. Only root can tell: from LSPosed's log, which starts anew with every phone start,
 * or from the `lspctl` tool of newer versions.
 */
internal object LsposedSafeMode {
    const val COMMAND =
        "grep -hs LSPosedService-SafeMode /data/adb/lspd/log/verbose_*.log; lspctl status 2>/dev/null </dev/null; true"

    private val toolAnswer = Regex("""^\s*safe mode:\s*yes""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun isOn(output: String): Boolean = "enter safe mode" in output || toolAnswer.containsMatchIn(output)
}
