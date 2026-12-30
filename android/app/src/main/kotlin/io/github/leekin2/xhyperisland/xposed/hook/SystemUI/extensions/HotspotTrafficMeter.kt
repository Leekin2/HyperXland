package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.service.notification.StatusBarNotification
import java.util.Locale

internal enum class HotspotSideMode(val storedValue: String) {
    CLIENTS("clients"),
    DATA("data"),
    SPEED("speed"),
    NONE("none");

    fun needsTraffic(): Boolean = this == DATA || this == SPEED

    companion object {
        fun fromStored(raw: String?): HotspotSideMode =
            entries.firstOrNull { it.storedValue == raw?.trim()?.lowercase(Locale.ROOT) } ?: CLIENTS
    }
}

/**
 * Pure state machine and formatter for the Hotspot island.
 *
 * Rules enforced:
 * - Unknown client count (`null`) is kept strictly distinct from confirmed zero (`0`).
 * - When `showZero` is false, the island is hidden only for confirmed `0` clients (not `null`).
 * - When clients are connected (`> 0`) and the byte/speed counter has never advanced (hardware
 *   tethering offload returning 0), `"0 B"` / `"0 B/s"` is never displayed; connected client count
 *   is shown on that side instead.
 * - Pre-session `NetworkStatsManager` bucket bytes are baselined on the first sample so earlier
 *   usage in the same coarse bucket is never counted as current session traffic or speed spikes.
 * - Speed is computed strictly from monotonic `elapsedRealtime()` deltas.
 * - Never handles SSID, passphrase, or MAC addresses.
 */
internal data class HotspotSnapshot(
    val active: Boolean = false,
    /** `null` = unknown (e.g. restored before first client callback), `0` = confirmed zero clients. */
    val connectedClients: Int? = null,
    val sessionBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val counterAdvanced: Boolean = false,
    val nativeIslandPresent: Boolean = false,
)

internal class HotspotTrafficMeter {
    private var baselineIfaceBytes: Long? = null
    private var baselineNetStatsBytes: Long? = null
    private var lastIfaceSessionBytes: Long = 0L
    private var lastIfaceMonoMs: Long = 0L
    private var lastNetStatsSessionBytes: Long = 0L
    private var lastNetStatsMonoMs: Long = 0L
    private var sessionBytes: Long = 0L
    private var speedBytesPerSec: Long = 0L
    private var counterAdvanced: Boolean = false

    fun reset() {
        baselineIfaceBytes = null
        baselineNetStatsBytes = null
        lastIfaceSessionBytes = 0L
        lastIfaceMonoMs = 0L
        lastNetStatsSessionBytes = 0L
        lastNetStatsMonoMs = 0L
        sessionBytes = 0L
        speedBytesPerSec = 0L
        counterAdvanced = false
    }

    /**
     * Feeds a new traffic reading.
     *
     * [netStatsSessionBytes] is the cumulative reading from `NetworkStatsManager` (`UID_TETHERING`)
     * for the current session window, or `< 0` when unavailable or not queried in this tick.
     * The first valid reading establishes a session baseline so pre-session traffic inside the same
     * coarse NetworkStats bucket is excluded.
     *
     * [ifaceTotalBytes] is the raw cumulative `TrafficStats.getTxBytes + getRxBytes` for the active
     * Wi-Fi tethering interface, or `< 0` (`TrafficStats.UNSUPPORTED`) when unavailable.
     *
     * [nowMonoMs] must come from `SystemClock.elapsedRealtime()`.
     */
    fun recordSample(
        netStatsSessionBytes: Long,
        ifaceTotalBytes: Long,
        nowMonoMs: Long,
    ): Pair<Long, Long> {
        var ifaceDeltaSpeed: Long? = null
        var fromIface = lastIfaceSessionBytes
        if (ifaceTotalBytes >= 0L) {
            val base = baselineIfaceBytes
            fromIface = if (base == null || ifaceTotalBytes < base) {
                baselineIfaceBytes = ifaceTotalBytes
                0L
            } else {
                ifaceTotalBytes - base
            }
            val deltaMs = nowMonoMs - lastIfaceMonoMs
            if (lastIfaceMonoMs > 0L && deltaMs >= 250L && fromIface >= lastIfaceSessionBytes) {
                ifaceDeltaSpeed = ((fromIface - lastIfaceSessionBytes) * 1_000L) / deltaMs
            }
            lastIfaceSessionBytes = fromIface
            lastIfaceMonoMs = nowMonoMs
        }

        var netStatsDeltaSpeed: Long? = null
        var fromNetStats = lastNetStatsSessionBytes
        if (netStatsSessionBytes >= 0L) {
            val base = baselineNetStatsBytes
            fromNetStats = if (base == null || netStatsSessionBytes < base) {
                baselineNetStatsBytes = netStatsSessionBytes
                0L
            } else {
                netStatsSessionBytes - base
            }
            val deltaMs = nowMonoMs - lastNetStatsMonoMs
            if (lastNetStatsMonoMs > 0L && deltaMs >= 250L && fromNetStats >= lastNetStatsSessionBytes) {
                netStatsDeltaSpeed = ((fromNetStats - lastNetStatsSessionBytes) * 1_000L) / deltaMs
            }
            lastNetStatsSessionBytes = fromNetStats
            lastNetStatsMonoMs = nowMonoMs
        }

        val bestTotal = maxOf(fromNetStats, fromIface, sessionBytes)
        if (bestTotal > 0L) counterAdvanced = true

        // Prefer live interface TrafficStats for instantaneous speed when it is actively counting;
        // fall back to NetworkStats delta averaged over its own (longer) query interval so a coarse
        // bucket flush cannot create artificial spikes in a 2 s window.
        val computedSpeed = when {
            ifaceDeltaSpeed != null && (fromIface > 0L || netStatsDeltaSpeed == null) -> ifaceDeltaSpeed
            netStatsDeltaSpeed != null -> netStatsDeltaSpeed
            else -> speedBytesPerSec
        }

        sessionBytes = bestTotal
        speedBytesPerSec = computedSpeed.coerceAtLeast(0L)
        return sessionBytes to speedBytesPerSec
    }

    fun currentSessionBytes(): Long = sessionBytes
    fun currentSpeedBytesPerSec(): Long = speedBytesPerSec
    fun hasCounterAdvanced(): Boolean = counterAdvanced

    companion object {
        fun shouldShowIsland(
            enabled: Boolean,
            snapshot: HotspotSnapshot,
            showZero: Boolean,
        ): Boolean {
            if (!enabled || !snapshot.active || snapshot.nativeIslandPresent) return false
            if (!showZero && snapshot.connectedClients == 0) return false
            return true
        }

        fun resolveSideTexts(
            leftMode: HotspotSideMode,
            rightMode: HotspotSideMode,
            snapshot: HotspotSnapshot,
            hotspotLabel: String,
            unknownLabel: String,
            formatClients: (Int) -> String,
        ): Pair<String, String> {
            val clients = snapshot.connectedClients
            val hasClients = clients != null && clients > 0
            val counterStuckAtZero = hasClients && !snapshot.counterAdvanced && snapshot.sessionBytes <= 0L

            fun formatMode(mode: HotspotSideMode): String = when (mode) {
                HotspotSideMode.NONE -> ""
                HotspotSideMode.CLIENTS -> clients?.let(formatClients) ?: unknownLabel
                HotspotSideMode.DATA -> if (counterStuckAtZero) {
                    formatClients(clients!!)
                } else {
                    formatBytes(snapshot.sessionBytes)
                }
                HotspotSideMode.SPEED -> if (counterStuckAtZero) {
                    formatClients(clients!!)
                } else {
                    formatSpeed(snapshot.speedBytesPerSec)
                }
            }

            var left = formatMode(leftMode)
            var right = formatMode(rightMode)

            // When both sides would show the identical client count due to stuck-at-zero fallback,
            // keep the hotspot label on the left and the client count on the right.
            if (counterStuckAtZero && left.isNotEmpty() && left == right) {
                left = hotspotLabel
            }
            if (left.isEmpty() && right.isEmpty()) {
                left = hotspotLabel
                right = clients?.let(formatClients) ?: unknownLabel
            } else if (left.isEmpty()) {
                left = hotspotLabel
            }
            return left to right
        }

        fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1_024L -> "$safe B"
                safe < 1_024L * 1_024L -> String.format(Locale.US, "%.1f KB", safe / 1_024.0)
                safe < 1_024L * 1_024L * 1_024L -> String.format(Locale.US, "%.1f MB", safe / (1_024.0 * 1_024.0))
                else -> String.format(Locale.US, "%.2f GB", safe / (1_024.0 * 1_024.0 * 1_024.0))
            }
        }

        fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"
    }
}

/**
 * Detects whether HyperOS itself is currently posting a native Hotspot Super Island so our
 * Hotspot island avoids showing a duplicate second island.
 */
internal object HotspotNativeDetector {
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"
    private const val EXTRA_FOCUS_PARAM = "miui.focus.param"
    private const val EXTRA_FOCUS_CUSTOM = "miui.focus.param.custom"

    private val SYSTEM_HOTSPOT_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.networkstack.tethering",
        "com.google.android.networkstack.tethering",
        "com.xiaomi.misettings",
        "com.miui.securitycenter",
    )

    private val HOTSPOT_TOKENS = listOf(
        "hotspot",
        "tether",
        "softap",
        "wifi_ap",
        "ap_notification",
    )

    fun isNativeHotspotIsland(
        packageName: String?,
        notifId: Int,
        ownNotifId: Int,
        ownerExtra: String?,
        hasFocusParam: Boolean,
        channelId: String?,
        tag: String?,
        key: String?,
        focusParamRaw: String?,
    ): Boolean {
        if (notifId == ownNotifId || ownerExtra == OWNER_MARKER) return false
        if (!hasFocusParam) return false
        if (packageName !in SYSTEM_HOTSPOT_PACKAGES) return false
        val haystack = listOfNotNull(channelId, tag, key, focusParamRaw)
            .joinToString(" ")
            .lowercase(Locale.ROOT)
        return HOTSPOT_TOKENS.any { it in haystack }
    }

    fun isNativeHotspotIsland(sbn: StatusBarNotification, ownNotifId: Int): Boolean {
        val notif = sbn.notification ?: return false
        val extras = notif.extras
        val focusParam = extras?.getString(EXTRA_FOCUS_PARAM)
        val hasFocus = !focusParam.isNullOrEmpty() || extras?.containsKey(EXTRA_FOCUS_CUSTOM) == true
        return isNativeHotspotIsland(
            packageName = sbn.packageName,
            notifId = sbn.id,
            ownNotifId = ownNotifId,
            ownerExtra = extras?.getString(EXTRA_OWNER),
            hasFocusParam = hasFocus,
            channelId = notif.channelId,
            tag = sbn.tag,
            key = sbn.key,
            focusParamRaw = focusParam,
        )
    }

    fun hasActiveNativeHotspotIsland(
        notifications: Array<StatusBarNotification>?,
        ownNotifId: Int,
    ): Boolean {
        if (notifications.isNullOrEmpty()) return false
        return notifications.any { isNativeHotspotIsland(it, ownNotifId) }
    }
}
