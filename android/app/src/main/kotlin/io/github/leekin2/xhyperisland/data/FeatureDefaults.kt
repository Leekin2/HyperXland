package io.github.leekin2.xhyperisland.data

import kotlin.math.roundToInt

/**
 * Clean-install values shared by the app screens and the hooks.
 *
 * Rule: on a clean install no extra feature does anything on its own. A value may stay `true` only
 * when a separate master switch (off by default) must be turned on before the hook reads it.
 */
internal object FeatureDefaults {
    /** Adds a row to the system Settings app by itself (`HyperIslandModule`), so it starts off. */
    const val SETTINGS_HOME_ENTRY = false

    /** Read only while [SETTINGS_HOME_ENTRY] is on. */
    const val SETTINGS_HOME_ENTRY_SAME_GROUP = true

    /** Does nothing until "Enable island" (`pref_keep_island`) or a scene is turned on (`HookGates.needsKeepIsland`). */
    const val KEEP_ISLAND_MASTER = true

    /** Read only by the always-on island hook, which loads only after the island is enabled. */
    const val KEEP_ISLAND_AUTO_HIDE = true

    /** The downloads hook stays idle until the Downloads app is selected (`DownloadHook`). */
    const val DOWNLOAD_RESUME_NOTIFICATION = true
    const val DOWNLOAD_SHOW_TASK_ICON = true

    /** Applies only to icons on our own islands, which need a selected app. */
    const val ROUND_ICON = true

    /** Read only while a glass island material is selected. */
    const val GLASS_GYROSCOPE = true

    /** Loads only once an app or toast forwarding is selected (`HookGates.needsMarquee`). */
    const val DEFAULT_MARQUEE = true

    internal const val MARQUEE_SPEED_DP_PER_SEC = 57f

    /** Density-scaled marquee speed in px/s, rounded to 10 (200 px/s at 3.5 density). */
    fun defaultMarqueeSpeedPx(density: Float): Int {
        if (!density.isFinite() || density <= 0f) return 100
        return (((density * MARQUEE_SPEED_DP_PER_SEC) / 10f).roundToInt() * 10).coerceIn(20, 500)
    }
}
