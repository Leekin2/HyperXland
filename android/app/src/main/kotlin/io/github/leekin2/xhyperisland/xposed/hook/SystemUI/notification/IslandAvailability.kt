package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

/**
 * Pure decision helper for whether the device can display a Super Island.
 *
 * All three plugin signals are required:
 * 1. `DynamicIslandWindowViewCreator` exists in the hooked plugin ClassLoader.
 * 2. `DynamicFeatureConfig.getFEATURE_DYNAMIC_ISLAND()` on that same ClassLoader is true.
 * 3. `notification_focus_protocol >= 3` (1 and 2 are legacy focus notifications only).
 *
 * Positive results are cached for the process lifetime; negative results are re-probed sparsely so
 * early-boot checks recover once the system writes `notification_focus_protocol`.
 */
internal class IslandAvailability(
    private val recheckIntervalMs: Long = DEFAULT_RECHECK_INTERVAL_MS,
) {
    data class Probe(
        val hasWindowViewCreator: Boolean,
        val islandFeature: Boolean?,
        val focusProtocol: Int?,
    )

    data class Result(
        val available: Boolean,
        val warnUnreadable: Boolean = false,
    )

    private var cachedPositive = false
    private var lastNegativeCheckAt = Long.MIN_VALUE
    private var warnedUnreadable = false

    @Synchronized
    fun evaluate(
        gatesHooked: Boolean,
        labOverride: Boolean,
        nowMs: Long,
        probe: () -> Probe,
    ): Result {
        if (labOverride) return Result(available = true)
        if (!gatesHooked) return Result(available = false)
        if (cachedPositive) return Result(available = true)
        if (lastNegativeCheckAt != Long.MIN_VALUE && nowMs - lastNegativeCheckAt < recheckIntervalMs) {
            return Result(available = false)
        }

        val sample = probe()
        val creatorOk = sample.hasWindowViewCreator
        val featureOk = sample.islandFeature == true
        val focusOk = sample.focusProtocol != null && sample.focusProtocol >= MIN_FOCUS_PROTOCOL
        if (creatorOk && featureOk && focusOk) {
            cachedPositive = true
            return Result(available = true)
        }

        lastNegativeCheckAt = nowMs
        val unreadable = sample.focusProtocol == null || (creatorOk && sample.islandFeature == null)
        val shouldWarn = unreadable && !warnedUnreadable
        if (shouldWarn) warnedUnreadable = true
        return Result(available = false, warnUnreadable = shouldWarn)
    }

    @Synchronized
    fun reset() {
        cachedPositive = false
        lastNegativeCheckAt = Long.MIN_VALUE
        warnedUnreadable = false
    }

    companion object {
        const val DEFAULT_RECHECK_INTERVAL_MS = 10_000L
        const val MIN_FOCUS_PROTOCOL = 3
    }
}
