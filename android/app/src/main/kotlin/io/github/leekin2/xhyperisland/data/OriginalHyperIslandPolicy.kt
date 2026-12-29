package io.github.leekin2.xhyperisland.data

/** Observed status of the original HyperIsland module (`io.github.hyperisland`). */
internal enum class OriginalModuleState {
    /** Package is not installed on this device. */
    NOT_INSTALLED,
    /** Package is installed, but disabled/frozen in Android. */
    PACKAGE_DISABLED,
    /** Package is installed and enabled, and confirmed inactive in LSPosed (disabled or not scoped to System UI). */
    LSPOSED_DISABLED,
    /** Package is installed and enabled, and confirmed active in LSPosed or detected live in System UI. */
    LSPOSED_ENABLED,
    /** Package is installed and enabled, but its LSPosed status could not be verified (for example without root). */
    UNKNOWN,
}

/** Supported layouts of LSPosed's `modules_config.db`. */
internal enum class LsposedDbSchema {
    /** LSPosed 2.x (`modules_state` + `scope(module_pkg_name, app_pkg_name, user_id)`). */
    V2,
    /** LSPosed 1.x (`modules(mid, module_pkg_name, enabled)` + `scope(mid, app_pkg_name, user_id)`). */
    V1,
    UNKNOWN,
}

/**
 * Single pure decision engine shared by the Xposed module, the home screen and the status report.
 * Keeping every branch here guarantees all three surfaces agree on standby vs. active behavior.
 */
internal object OriginalHyperIslandPolicy {
    const val PACKAGE_NAME = ScopePackages.ORIGINAL_HYPERISLAND
    const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    const val ORIGINAL_SEND_PERMISSION = "$PACKAGE_NAME.SEND_ISLAND"

    const val STORED_ENABLED = "enabled"
    const val STORED_DISABLED = "disabled"
    const val STORED_UNKNOWN = "unknown"

    private const val PACKAGE_PREFIX = "$PACKAGE_NAME."

    fun resolveState(
        installed: Boolean,
        packageEnabled: Boolean,
        detectedInProcess: Boolean,
        lsposedDbEnabled: Boolean?,
    ): OriginalModuleState = when {
        !installed -> OriginalModuleState.NOT_INSTALLED
        detectedInProcess -> OriginalModuleState.LSPOSED_ENABLED
        !packageEnabled -> OriginalModuleState.PACKAGE_DISABLED
        lsposedDbEnabled == true -> OriginalModuleState.LSPOSED_ENABLED
        lsposedDbEnabled == false -> OriginalModuleState.LSPOSED_DISABLED
        else -> OriginalModuleState.UNKNOWN
    }

    /**
     * Standby rule:
     * - Active in LSPosed / detected in process -> wait unless explicit [runWithOriginal] is on.
     * - Unknown -> wait unless [confirmedOff] (one-tap home action) or [runWithOriginal] is on.
     * - Not installed, frozen, or disabled in LSPosed -> run normally.
     */
    fun shouldStandby(
        state: OriginalModuleState,
        runWithOriginal: Boolean,
        confirmedOff: Boolean,
    ): Boolean = when (state) {
        OriginalModuleState.NOT_INSTALLED,
        OriginalModuleState.PACKAGE_DISABLED,
        OriginalModuleState.LSPOSED_DISABLED,
        -> false

        OriginalModuleState.LSPOSED_ENABLED -> !runWithOriginal
        OriginalModuleState.UNKNOWN -> !runWithOriginal && !confirmedOff
    }

    /**
     * Whenever the original package is installed (even if frozen, since LSPosed may still inject an
     * enabled module APK until turned off in LSPosed), keep the lightweight runtime detector armed inside
     * System UI unless the user explicitly opted into running both together.
     */
    fun shouldArmRuntimeDetector(
        state: OriginalModuleState,
        runWithOriginal: Boolean,
    ): Boolean = when (state) {
        OriginalModuleState.NOT_INSTALLED -> false

        OriginalModuleState.PACKAGE_DISABLED,
        OriginalModuleState.LSPOSED_DISABLED,
        OriginalModuleState.LSPOSED_ENABLED,
        OriginalModuleState.UNKNOWN,
        -> !runWithOriginal
    }

    /** Clear stale "user confirmed off" flag once the original is detected active, disabled, or uninstalled. */
    fun shouldClearConfirmedOff(state: OriginalModuleState): Boolean = when (state) {
        OriginalModuleState.LSPOSED_ENABLED,
        OriginalModuleState.NOT_INSTALLED,
        OriginalModuleState.PACKAGE_DISABLED,
        -> true

        OriginalModuleState.LSPOSED_DISABLED,
        OriginalModuleState.UNKNOWN,
        -> false
    }

    fun parseStoredLsposedState(raw: String?): Boolean? = when (raw?.trim()?.lowercase()) {
        STORED_ENABLED -> true
        STORED_DISABLED -> false
        else -> null
    }

    fun toStoredLsposedState(state: OriginalModuleState): String = when (state) {
        OriginalModuleState.LSPOSED_ENABLED -> STORED_ENABLED
        OriginalModuleState.LSPOSED_DISABLED -> STORED_DISABLED
        OriginalModuleState.NOT_INSTALLED,
        OriginalModuleState.PACKAGE_DISABLED,
        OriginalModuleState.UNKNOWN,
        -> STORED_UNKNOWN
    }

    /**
     * What to remember after an observation. A failed root read must not erase a known "disabled": the module
     * would fall back to standby, and the runtime detector already covers a later re-enable. A remembered
     * "enabled" is dropped, because it would outvote the user's one-tap confirmation.
     */
    fun nextStoredState(previous: String?, state: OriginalModuleState): String =
        if (state == OriginalModuleState.UNKNOWN && parseStoredLsposedState(previous) == false) {
            STORED_DISABLED
        } else {
            toStoredLsposedState(state)
        }

    fun detectSchema(
        tables: Set<String>,
        moduleColumns: Set<String>,
        moduleStateColumns: Set<String>,
        scopeColumns: Set<String>,
    ): LsposedDbSchema {
        val hasV2 = "modules_state" in tables &&
            "scope" in tables &&
            setOf("module_pkg_name", "user_id", "enabled").all { it in moduleStateColumns } &&
            setOf("module_pkg_name", "app_pkg_name", "user_id").all { it in scopeColumns }
        if (hasV2) return LsposedDbSchema.V2

        val hasV1 = "modules" in tables &&
            "scope" in tables &&
            setOf("mid", "module_pkg_name", "enabled").all { it in moduleColumns } &&
            setOf("mid", "app_pkg_name", "user_id").all { it in scopeColumns }
        if (hasV1) return LsposedDbSchema.V1

        return LsposedDbSchema.UNKNOWN
    }

    fun isActiveInLsposed(moduleEnabled: Boolean?, scopedToTarget: Boolean): Boolean =
        moduleEnabled == true && scopedToTarget

    fun matchesOriginalSignal(
        actions: Iterable<String> = emptyList(),
        receiverClassName: String? = null,
        permission: String? = null,
    ): Boolean {
        if (permission == ORIGINAL_SEND_PERMISSION) return true
        if (receiverClassName != null && receiverClassName.startsWith(PACKAGE_PREFIX)) return true
        return actions.any { it.startsWith(PACKAGE_PREFIX) }
    }

    fun hasOriginalStackFrame(frames: Array<StackTraceElement>): Boolean =
        frames.any { it.className.startsWith(PACKAGE_PREFIX) }

    fun statusReportTag(state: OriginalModuleState, detectedLive: Boolean = false): String? = when (state) {
        OriginalModuleState.NOT_INSTALLED -> null
        OriginalModuleState.PACKAGE_DISABLED -> "frozen"
        OriginalModuleState.LSPOSED_DISABLED -> "off in LSPosed"
        OriginalModuleState.LSPOSED_ENABLED -> if (detectedLive) "active in System UI" else "on in LSPosed"
        OriginalModuleState.UNKNOWN -> "LSPosed status unknown"
    }
}
