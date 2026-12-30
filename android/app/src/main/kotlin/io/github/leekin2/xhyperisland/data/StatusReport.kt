package io.github.leekin2.xhyperisland.data

import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What one hooked process answered. */
internal data class ProcessStatus(
    val process: String,
    val versionCode: Int,
    val buildTime: String,
    val startedAt: Long,
    val hooks: List<String> = emptyList(),
    val problems: List<String> = emptyList(),
    /** `time|app letter|kind|action|reason|repeats`, newest last; null outside System UI. */
    val decisions: List<String>? = null,
    val gateOpen: Boolean = false,
    val gateHooked: Boolean = false,
    val gateDetail: String = "",
    val replyBoxDetail: String = "",
    val spectrumRoute: String = "",
    val originalStandby: Boolean = false,
    val originalDetected: Boolean = false,
) {
    /** HyperOS's own switch for the island is off, so no module can show one. */
    val islandSwitchedOff: Boolean get() = !gateOpen && SWITCHED_OFF.containsMatchIn(gateDetail)

    /** The phone allows the island but the plugin says no; seen with a plugin modified by its user. */
    val islandPluginOff: Boolean get() = !gateOpen && PLUGIN_OFF.containsMatchIn(gateDetail)

    private companion object {
        val SWITCHED_OFF = Regex("feature=false property=(0|n|no|off|false) ")
        val PLUGIN_OFF = Regex("window=true feature=false property=(1|y|yes|on|true|unset) ")
    }
}

/**
 * Everything the status page shows and copies. It holds no notification text, no names of people and
 * none of the user's apps: only how many are chosen.
 */
internal data class StatusReport(
    val createdAt: Long,
    /** A process that loaded the module before this still runs the previous version. */
    val installedAt: Long,
    /** Started before [installedAt] and System UI silent: the restart after switching the module on is missing. */
    val phoneStartedAt: Long,
    val appVersion: String,
    val versionCode: Int,
    val buildTime: String,
    val framework: String,
    val apiVersion: Int,
    /** See [LsposedSafeMode]; null when it could not be looked up. */
    val lsposedSafeMode: Boolean?,
    /** Null while LSPosed does not answer. */
    val scope: List<String>?,
    /** Label to value, for example `Model` to `25010PN30G`. */
    val device: List<Pair<String, String>>,
    val focusProtocol: Int,
    val chosenApps: Int,
    val messageIslandTimeoutSecs: Int = 5,
    val messageIslandScroll: Boolean = FeatureDefaults.DEFAULT_MARQUEE,
    val messageIslandHideAfterScroll: String = "off",
    val enabledSettings: List<String>,
    /** Other island modules: name to version, null when not installed. */
    val otherModules: List<Pair<String, String?>>,
    val originalStandby: Boolean,
    val originalState: OriginalModuleState = if (originalStandby) {
        OriginalModuleState.LSPOSED_ENABLED
    } else {
        OriginalModuleState.NOT_INSTALLED
    },
    val originalDetectedInProcess: Boolean = false,
    val crashGuardActive: Boolean,
    val processes: Map<String, List<ProcessStatus>>,
) {
    val systemUi: ProcessStatus? get() = processes[SYSTEM_UI]?.firstOrNull { it.decisions != null }

    enum class Finding(val problem: Boolean) {
        LSPOSED_MISSING(true),
        SCOPE_MISSING(true),
        LSPOSED_SAFE_MODE(true),
        ORIGINAL_ACTIVE(true),
        ORIGINAL_UNKNOWN(true),
        CRASH_GUARD(true),
        SYSTEM_UI_SILENT(true),
        SYSTEM_UI_OLD(true),
        ISLAND_UNSUPPORTED(true),
        ISLAND_SWITCHED_OFF(true),
        ISLAND_PLUGIN_OFF(true),
        ISLAND_CLOSED(true),
        NO_APPS(true),
        HOOK_ERRORS(true),
        ORIGINAL_DISABLED(false),
        SYSTEM_UI_READY(false),
        ISLAND_OPEN(false),
        APPS_CHOSEN(false),
    }

    /** The first problem is the one to solve first; later ones are often only its result. */
    fun findings(): List<Finding> = buildList {
        val ui = systemUi
        when {
            scope == null -> add(Finding.LSPOSED_MISSING)
            SYSTEM_UI !in scope -> add(Finding.SCOPE_MISSING)
            lsposedSafeMode == true -> add(Finding.LSPOSED_SAFE_MODE)
            originalStandby && originalState == OriginalModuleState.UNKNOWN -> add(Finding.ORIGINAL_UNKNOWN)
            originalStandby -> add(Finding.ORIGINAL_ACTIVE)
            crashGuardActive -> add(Finding.CRASH_GUARD)
            ui == null -> add(Finding.SYSTEM_UI_SILENT)
            ui.isOld(installedAt, versionCode, buildTime) -> add(Finding.SYSTEM_UI_OLD)
        }
        if (originalState == OriginalModuleState.LSPOSED_DISABLED) {
            add(Finding.ORIGINAL_DISABLED)
        }
        if (ui != null) {
            if (none { it == Finding.SYSTEM_UI_OLD }) add(Finding.SYSTEM_UI_READY)
            add(
                when {
                    ui.gateOpen -> Finding.ISLAND_OPEN
                    focusProtocol < ISLAND_PROTOCOL -> Finding.ISLAND_UNSUPPORTED
                    ui.islandSwitchedOff -> Finding.ISLAND_SWITCHED_OFF
                    ui.islandPluginOff -> Finding.ISLAND_PLUGIN_OFF
                    else -> Finding.ISLAND_CLOSED
                },
            )
            if (errorCount() > 0) add(Finding.HOOK_ERRORS)
        }
        add(if (chosenApps == 0) Finding.NO_APPS else Finding.APPS_CHOSEN)
    }.sortedBy { !it.problem }

    /** Notes about parts a phone does not have are normal and only listed in the text. */
    fun errorCount(): Int = processes.values.flatten().sumOf { process ->
        process.problems.count { it.startsWith(StatusLog.FAILURE) }
    }

    /** English and fixed, so that reports from every language can be compared. */
    fun toText(): String = buildString {
        appendLine("HyperXland status report")
        appendLine("Created: ${time(createdAt, "yyyy-MM-dd HH:mm:ss")}")
        appendLine("App: $appVersion ($versionCode), built $buildTime, installed ${time(installedAt, "yyyy-MM-dd HH:mm:ss")}")
        appendLine("Phone started: ${time(phoneStartedAt, "yyyy-MM-dd HH:mm:ss")}")
        val safeMode = lsposedSafeMode?.let { if (it) "yes" else "no" } ?: "unknown"
        appendLine("Framework: ${framework.ifBlank { "not connected" }}, API $apiVersion, safe mode $safeMode")
        device.forEach { (name, value) -> appendLine("$name: ${value.ifBlank { "unknown" }}") }
        appendLine("Focus protocol: $focusProtocol")
        appendLine("Checks: ${findings().joinToString { it.name.lowercase(Locale.ROOT) }}")
        appendLine("Chosen apps: $chosenApps")
        val scrollState = if (messageIslandScroll) "on" else "off"
        val hideState = messageIslandHideAfterScroll.trim().ifEmpty { "off" }
        appendLine("Message islands: $messageIslandTimeoutSecs s, scroll $scrollState, hide after scroll $hideState")
        appendLine("Settings on: ${enabledSettings.sorted().joinToString().ifEmpty { "none" }}")
        appendLine("Other modules: " + otherModules.joinToString { (name, version) -> formatOtherModule(name, version) })
        appendLine()
        appendLine("Processes")
        scope.orEmpty().sorted().forEach { packageName ->
            val answers = processes[packageName].orEmpty()
            if (answers.isEmpty()) appendLine("- $packageName: no answer (not running or not hooked)")
            answers.forEach { appendProcess(it) }
        }
        val decisions = systemUi?.decisions.orEmpty()
        appendLine()
        appendLine("Last decisions (letters stand for apps)")
        if (decisions.isEmpty()) appendLine("- none")
        decisions.asReversed().forEach { line ->
            val fields = line.split('|')
            if (fields.size == 6) {
                val repeats = if (fields[5] == "1") "" else " x${fields[5]}"
                val at = time(fields[0].toLongOrNull() ?: 0L, "HH:mm:ss")
                appendLine("- $at ${fields[1]} ${fields[2]} ${fields[3]} ${fields[4]}$repeats")
            }
        }
    }.trimEnd()

    private fun formatOtherModule(name: String, version: String?): String {
        if (version == null) return "$name no"
        if (name != "HyperIsland") return "$name $version"
        val tag = OriginalHyperIslandPolicy.statusReportTag(originalState, originalDetectedInProcess)
        return if (tag != null) "$name $version ($tag)" else "$name $version"
    }

    private fun StringBuilder.appendProcess(status: ProcessStatus) {
        appendLine(
            "- ${status.process}: module ${status.versionCode} built ${status.buildTime}, " +
                "since ${time(status.startedAt, "MM-dd HH:mm:ss")}" +
                (if (status.isOld(installedAt, versionCode, buildTime)) " OLD" else "") +
                (if (status.originalStandby) " STANDBY" else "") +
                (if (status.originalDetected) " (original detected)" else ""),
        )
        if (status.gateDetail.isNotEmpty()) {
            appendLine("  island: open=${status.gateOpen} hooked=${status.gateHooked} ${status.gateDetail}")
        }
        if (status.replyBoxDetail.isNotEmpty()) {
            appendLine("  replybox: ${status.replyBoxDetail}")
        }
        if (status.spectrumRoute.isNotEmpty()) {
            appendLine("  spectrum: ${status.spectrumRoute}")
        }
        if (status.hooks.isNotEmpty()) appendLine("  hooks: ${status.hooks.joinToString()}")
        status.problems.forEach { appendLine("  $it") }
    }

    private fun time(millis: Long, pattern: String): String =
        SimpleDateFormat(pattern, Locale.ROOT).format(Date(millis))

    companion object {
        const val SYSTEM_UI = "com.android.systemui"
        const val ISLAND_PROTOCOL = 3
    }
}
