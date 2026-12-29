package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.data.IslandDataManager
import kotlin.math.abs

/** Pure rules for charging-island text replacement, power filtering, and live tick gating. */
internal object ChargePowerPolicy {
    const val MODE_DEFAULT = "default"
    const val MODE_POWER = IslandDataManager.MODE_POWER
    const val MODE_VOLTAGE = IslandDataManager.MODE_VOLTAGE
    const val MODE_CURRENT = IslandDataManager.MODE_CURRENT
    const val MODE_LEVEL = IslandDataManager.MODE_LEVEL
    const val MODE_TEMPERATURE = IslandDataManager.MODE_TEMPERATURE
    const val DURATION_DEFAULT = "default"
    const val DURATION_CUSTOM = "custom"
    const val DURATION_PERSISTENT = "persistent"

    const val MIN_CURRENT_MICRO_AMPS = 20_000L
    const val MIN_POWER_WATTS = 0.5
    const val MAX_POWER_WATTS = 300.0
    const val LIVE_REFRESH_INTERVAL_MS = 1_000L
    const val DEFAULT_RIGHT_LEVEL_REFRESH_INTERVAL_MS = 5_000L
    const val MAX_CHARGE_SAMPLE_AGE_MS = 3_000L

    private val POWER_PATTERN = Regex("\\d+(?:\\.\\d+)?\\s*(?:W|w)(?:\\s*max)?")
    private val LIVE_MODES = setOf(MODE_POWER, MODE_VOLTAGE, MODE_CURRENT, MODE_TEMPERATURE)

    fun isLiveMode(mode: String): Boolean = mode in LIVE_MODES

    fun containsWattage(text: String): Boolean = POWER_PATTERN.containsMatchIn(text)

    /** Rejects stale cached readings on a fresh plug-in so the previous charger's wattage never flashes. */
    fun isSampleFresh(sampledAtMs: Long, nowMs: Long): Boolean =
        sampledAtMs > 0L && nowMs >= sampledAtMs && nowMs - sampledAtMs <= MAX_CHARGE_SAMPLE_AGE_MS

    /** A tenth of a watt only matters on slow chargers; above that it would just flicker every second. */
    fun decimals(watts: Double): Int = if (watts < 9.95) 1 else 0

    fun needsLiveRefresh(leftMode: String, rightMode: String): Boolean =
        isLiveMode(leftMode) || isLiveMode(rightMode)

    fun needsDefaultRightLevelRefresh(rightMode: String, durationMode: String): Boolean =
        rightMode == MODE_DEFAULT && durationMode != DURATION_DEFAULT

    fun refreshIntervalMs(leftMode: String, rightMode: String, durationMode: String): Long? = when {
        needsLiveRefresh(leftMode, rightMode) -> LIVE_REFRESH_INTERVAL_MS
        needsDefaultRightLevelRefresh(rightMode, durationMode) -> DEFAULT_RIGHT_LEVEL_REFRESH_INTERVAL_MS
        else -> null
    }

    /** True when releasing the 5s/10s decimal animator should NOT remove the charge island. */
    fun shouldKeepIslandAfterChargeAnim(
        durationMode: String,
        customDurationMs: Long,
        animDurationMs: Long,
    ): Boolean = when (durationMode) {
        DURATION_PERSISTENT -> true
        DURATION_CUSTOM -> customDurationMs > animDurationMs
        else -> false
    }

    /**
     * Dismisses an island whose lifetime we extended once the user disables the feature,
     * blocks the island, or switches duration back to default; leaves stock islands untouched.
     */
    fun shouldDismissExtendedChargeIsland(
        extended: Boolean,
        enabled: Boolean,
        blocked: Boolean,
        durationMode: String,
    ): Boolean = extended && (!enabled || blocked || durationMode == DURATION_DEFAULT)

    /** Remaining bundle duration in ms; custom subtracts elapsed time since first showing (min 1 s). */
    fun resolveBundleDurationMillis(
        durationMode: String,
        customDurationSecs: Int,
        shownAtMs: Long,
        nowMs: Long,
    ): Long? = when (durationMode) {
        DURATION_CUSTOM -> {
            val totalMs = customDurationSecs.coerceIn(1, 86400).toLong() * 1000L
            val elapsedMs = if (shownAtMs > 0L) (nowMs - shownAtMs).coerceAtLeast(0L) else 0L
            (totalMs - elapsedMs).coerceAtLeast(1_000L)
        }
        DURATION_PERSISTENT -> Int.MAX_VALUE.toLong()
        else -> null
    }

    /**
     * Replaces any wattage token in [originalText], or the entire stock label ("Charging",
     * "Quick charging", "Şarj oluyor", "正在充电"...) on sub-50 W chargers where HyperOS omits wattage.
     */
    fun replaceLeftText(originalText: String, replacement: String): String {
        if (replacement.isEmpty()) return originalText
        return if (POWER_PATTERN.containsMatchIn(originalText)) {
            POWER_PATTERN.replaceFirst(originalText, replacement)
        } else {
            replacement
        }
    }

    /**
     * Computes live charging power in watts exclusively for the charging island.
     * Returns null when not actively charging/plugged, current is below 20 mA trickle noise,
     * or the resulting power falls outside [0.5, 300.0] W so HyperOS's own label stays intact.
     */
    fun computeChargePowerWatts(
        activelyCharging: Boolean,
        plugged: Int,
        currentMicroAmp: Int?,
        voltageMilliVolt: Int?,
    ): Double? {
        if (!activelyCharging || plugged <= 0) return null
        val rawCurrent = currentMicroAmp ?: return null
        val milliVolts = voltageMilliVolt ?: return null
        if (rawCurrent == Int.MIN_VALUE || rawCurrent == 0 || milliVolts <= 0) return null
        val microAmps = abs(rawCurrent.toLong())
        if (microAmps < MIN_CURRENT_MICRO_AMPS) return null
        val watts = (microAmps / 1e6) * (milliVolts / 1e3)
        if (!watts.isFinite() || watts < MIN_POWER_WATTS || watts > MAX_POWER_WATTS) return null
        return watts
    }
}

/**
 * Pure, testable 1-second refresh scheduler for the charging island.
 * Never schedules a timer when ineligible (hidden, screen off, level-only, or weak refs gone).
 */
internal class ChargeLiveTicker(
    private val scheduleTick: (Long, Runnable) -> Unit,
    private val cancelTick: (Runnable) -> Unit,
    private val isEligible: () -> Boolean,
    private val onTick: () -> Unit,
    private val intervalMs: Long = ChargePowerPolicy.LIVE_REFRESH_INTERVAL_MS,
    private val intervalMsProvider: () -> Long = { intervalMs },
) {
    @Volatile
    var isRunning: Boolean = false
        private set

    private val tickTask = Runnable {
        runCatching { runTick() }.onFailure { stop() }
    }

    @Synchronized
    fun sync() {
        if (!isEligible()) {
            stop()
            return
        }
        if (isRunning) return
        isRunning = true
        scheduleTick(intervalMsProvider(), tickTask)
    }

    @Synchronized
    fun stop() {
        if (!isRunning) return
        isRunning = false
        cancelTick(tickTask)
    }

    private fun runTick() {
        val shouldRun = synchronized(this) {
            if (!isRunning || !isEligible()) {
                isRunning = false
                cancelTick(tickTask)
                false
            } else {
                true
            }
        }
        if (!shouldRun) return
        onTick()
        synchronized(this) {
            if (isRunning && isEligible()) {
                scheduleTick(intervalMsProvider(), tickTask)
            } else {
                isRunning = false
                cancelTick(tickTask)
            }
        }
    }
}
