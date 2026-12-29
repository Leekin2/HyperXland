package io.github.leekin2.xhyperisland.xposed.utils

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.view.WindowInsets
import android.view.WindowManager
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.logDebug

object SceneBehavior {

    const val ACTION_DEFAULT = "default"
    const val ACTION_SMALL_ONLY = "small_only"
    const val ACTION_EXPAND = "expand"
    const val ACTION_SUPPRESS = "suppress"

    private const val PREF_FOREGROUND_PACKAGES = "pref_scene_foreground_packages"
    private const val PREF_FOREGROUND_EXCLUDED_PACKAGES = "pref_scene_excluded_foreground_packages"
    private const val PREF_LEGACY_BLACKLIST = "pref_app_blacklist"
    private const val PREF_DND = "pref_scene_dnd"
    private const val PREF_FULLSCREEN = "pref_scene_fullscreen"
    private const val PREF_LANDSCAPE = "pref_scene_landscape"

    enum class Surface {
        GENERIC_NOTIFICATION,
        TOAST,
        DISPATCHER,
    }

    data class Environment(
        val foregroundPackage: String,
        val isLandscape: Boolean,
        val isImmersiveFullscreen: Boolean,
        val isDndEnabled: Boolean,
    ) {
        val isFullscreenLike: Boolean
            get() = isLandscape || isImmersiveFullscreen
    }

    data class Decision(
        val action: String,
        val environment: Environment,
    ) {
        val shouldSuppress: Boolean
            get() = action == ACTION_SUPPRESS

        fun applyToTriOpt(value: String): String {
            return when (action) {
                ACTION_SMALL_ONLY -> "off"
                ACTION_EXPAND -> "on"
                else -> value
            }
        }

        fun applyToBoolean(value: Boolean): Boolean {
            return when (action) {
                ACTION_SMALL_ONLY -> false
                ACTION_EXPAND -> true
                else -> value
            }
        }
    }

    fun resolve(
        context: Context,
        surface: Surface,
        sourcePackage: String = "",
        channelId: String = "",
    ): Decision {
        val environment = Environment(
            foregroundPackage = "",
            isLandscape = false,
            isImmersiveFullscreen = false,
            isDndEnabled = false,
        )
        val action = resolveAction(context, environment, surface, sourcePackage, channelId)
        return Decision(action, environment)
    }

    fun readEnvironment(context: Context): Environment {
        return Environment(
            foregroundPackage = foregroundPackage(context),
            isLandscape = isLandscape(context),
            isImmersiveFullscreen = isImmersiveFullscreen(context),
            isDndEnabled = isDndEnabled(context),
        )
    }

    private fun resolveAction(
        context: Context,
        environment: Environment,
        surface: Surface,
        sourcePackage: String,
        channelId: String,
    ): String {
        val scopedSourceAction = normalizedAction(
            ConfigManager.getString("pref_scene_source_${sourcePackage}_$channelId", ""),
        )
        if (scopedSourceAction != ACTION_DEFAULT) return scopedSourceAction

        val sourceAction = normalizedAction(
            ConfigManager.getString("pref_scene_source_$sourcePackage", ""),
        )
        if (sourceAction != ACTION_DEFAULT) return sourceAction

        if (surface == Surface.GENERIC_NOTIFICATION && hidesForOpenApp(context, sourcePackage)) return ACTION_SUPPRESS

        val foregroundExcludedPackages = ConfigManager.getString(PREF_FOREGROUND_EXCLUDED_PACKAGES)
        if (!isListed(sourcePackage, foregroundExcludedPackages)) {
            val foregroundPackages = ConfigManager.getString(PREF_FOREGROUND_PACKAGES)
            val legacyBlacklist = ConfigManager.getString(PREF_LEGACY_BLACKLIST)
            val needsForeground = foregroundPackages.isNotBlank() || legacyBlacklist.isNotBlank()
            if (needsForeground) {
                val foregroundPackage = foregroundPackage(context)
                val foregroundAction = normalizedAction(
                    ConfigManager.getString("pref_scene_foreground_$foregroundPackage", ""),
                )
                if (foregroundAction != ACTION_DEFAULT) return foregroundAction
                if (isListed(foregroundPackage, legacyBlacklist)) return ACTION_SMALL_ONLY
            }
        }

        val dndAction = normalizedAction(ConfigManager.getString(PREF_DND, ACTION_DEFAULT))
        if (dndAction != ACTION_DEFAULT && isDndEnabled(context)) {
            return dndAction
        }

        val sceneFullscreenAction = normalizedAction(ConfigManager.getString(PREF_FULLSCREEN, ""))
        val legacyFullscreenAction = legacyFullscreenAction()
        if ((sceneFullscreenAction != ACTION_DEFAULT || legacyFullscreenAction != null) && isImmersiveFullscreen(context)) {
            if (sceneFullscreenAction != ACTION_DEFAULT) return sceneFullscreenAction
            legacyFullscreenAction?.let { return it }
        }

        val sceneLandscapeAction = normalizedAction(ConfigManager.getString(PREF_LANDSCAPE, ""))
        val legacyLandscapeAction = legacyLandscapeAction()
        if ((sceneLandscapeAction != ACTION_DEFAULT || legacyLandscapeAction != null) && isLandscape(context)) {
            if (sceneLandscapeAction != ACTION_DEFAULT) return sceneLandscapeAction
            legacyLandscapeAction?.let { return it }
        }

        val surfaceAction = normalizedAction(
            ConfigManager.getString("pref_scene_surface_${surface.name.lowercase()}", ""),
        )
        return surfaceAction
    }

    private fun normalizedAction(value: String): String {
        return when (value.trim().lowercase()) {
            ACTION_SMALL_ONLY -> ACTION_SMALL_ONLY
            ACTION_EXPAND -> ACTION_EXPAND
            ACTION_SUPPRESS -> ACTION_SUPPRESS
            else -> ACTION_DEFAULT
        }
    }

    private fun legacyFullscreenAction(): String? {
        return when (FullscreenBehavior.mode()) {
            FullscreenBehavior.MODE_FALLBACK -> ACTION_SUPPRESS
            FullscreenBehavior.MODE_EXPAND -> ACTION_EXPAND
            else -> null
        }
    }

    private fun legacyLandscapeAction(): String? {
        return when (FullscreenBehavior.landscapeMode()) {
            FullscreenBehavior.MODE_FALLBACK -> ACTION_SUPPRESS
            FullscreenBehavior.MODE_EXPAND -> ACTION_EXPAND
            else -> null
        }
    }

    /**
     * The user's rule "hide the app's own island while it is in the foreground". HyperOS applies it to islands that
     * an app brings itself; ours belong to System UI, so it would never see them. The normal notification stays.
     */
    private fun hidesForOpenApp(context: Context, sourcePackage: String): Boolean =
        sourcePackage.isNotBlank() &&
            ConfigManager.getBoolean("pref_temp_hide_behavior_enabled", false) &&
            ConfigManager.getBoolean("pref_temp_hide_foreground_app", true) &&
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true &&
            foregroundPackage(context) == sourcePackage

    private fun isListed(packageName: String, csv: String): Boolean {
        if (packageName.isBlank()) return false
        if (csv.isBlank()) return false
        return csv.split(',').any { it.trim() == packageName }
    }

    private fun isFullscreenLike(context: Context): Boolean {
        return isLandscape(context) || isImmersiveFullscreen(context)
    }

    private fun foregroundPackage(context: Context): String {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            @Suppress("DEPRECATION")
            am.getRunningTasks(1).firstOrNull()?.topActivity?.packageName.orEmpty()
        } catch (e: Throwable) {
            logDebug("HyperIsland[Scene]") { "get foreground failed: ${e.brief()}" }
            ""
        }
    }

    fun isLandscape(context: Context): Boolean {
        return context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    /** The app in front has taken the status bar away, as videos and games do. */
    private fun isImmersiveFullscreen(context: Context): Boolean = runCatching {
        val insets = context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.windowInsets
        insets != null && !insets.isVisible(WindowInsets.Type.statusBars())
    }.getOrElse {
        logDebug("HyperIsland[Scene]") { "read full screen failed: ${it.brief()}" }
        false
    }

    /**
     * True while HyperOS keeps the closed island off the screen: it goes away together with the status bar.
     * Whatever is sent to the island alone would then not be seen at all.
     */
    fun isIslandHidden(context: Context): Boolean = isImmersiveFullscreen(context) && !staysInFullscreen(
        customized = ConfigManager.getBoolean("pref_temp_hide_behavior_enabled", false),
        hideInFullscreen = ConfigManager.getBoolean("pref_temp_hide_fullscreen", true),
        hideInLandscape = ConfigManager.getBoolean("pref_temp_hide_fullscreen_landscape_disable", false),
        landscape = isLandscape(context),
    )

    /** Whether the user's own hide rules keep the island on screen without a status bar. */
    internal fun staysInFullscreen(
        customized: Boolean,
        hideInFullscreen: Boolean,
        hideInLandscape: Boolean,
        landscape: Boolean,
    ): Boolean = customized && !hideInFullscreen && !(hideInLandscape && landscape)

    private fun isDndEnabled(context: Context): Boolean {
        return try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        } catch (e: Throwable) {
            logDebug("HyperIsland[Scene]") { "read DND failed: ${e.brief()}" }
            false
        }
    }
}
