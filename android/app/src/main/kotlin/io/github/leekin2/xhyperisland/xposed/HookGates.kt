package io.github.leekin2.xhyperisland.xposed

import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import io.github.leekin2.xhyperisland.data.ExpandedCollapsePreferences
import io.github.leekin2.xhyperisland.data.IslandCornerPreferences
import io.github.leekin2.xhyperisland.homeassistant.HomeAssistantContract
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.pet.CatIslandHook
import io.github.leekin2.xhyperisland.pet.isPetModelId
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import io.github.leekin2.xhyperisland.utils.IslandWidthPreferences
import io.github.leekin2.xhyperisland.utils.KEEP_ISLAND_MASTER_KEY
import io.github.leekin2.xhyperisland.utils.PrivacyIslandOptions
import io.github.leekin2.xhyperisland.xposed.hook.FocusNotificationTextColorHook
import io.github.leekin2.xhyperisland.xposed.hook.IslandFontTuningHook
import io.github.leekin2.xhyperisland.xposed.hook.IslandMiniBarHook
import io.github.leekin2.xhyperisland.xposed.hook.IslandTextAlignHook
import io.github.leekin2.xhyperisland.xposed.hook.IslandTextColorHook
import io.github.leekin2.xhyperisland.xposed.hook.KeepIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.MarqueeHook
import io.github.leekin2.xhyperisland.xposed.hook.MediaNotificationTextColorHook
import io.github.leekin2.xhyperisland.xposed.hook.NotificationMiniBarHook
import io.github.leekin2.xhyperisland.xposed.hook.PREF_ALLOW_LOCKSCREEN_AUTO_EXPAND
import io.github.leekin2.xhyperisland.xposed.hook.StatusBarTextColorHook
import io.github.leekin2.xhyperisland.xposed.hook.TempHiddenBehaviorHook
import io.github.leekin2.xhyperisland.xposed.hook.TextShadeHook
import io.github.leekin2.xhyperisland.xposed.hook.TimerTextColorHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandBackgroundHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandBlurHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.DynamicIslandVisibilityHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.IslandIconColorHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.IslandTransitionVisualHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.animation.ExpandedCollapseAnimationHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.animation.ExpandedGestureFollowHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.animation.ExpandedLayoutHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.animation.ExpandedLivelyAnimationHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.animation.ExpandedPressTiltHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.IslandSwipeActionHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.SingleIslandDispatchHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.ThreeIslandStyleHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.corner.IslandCornerHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.corner.IslandOfficialMaterialCornerHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.BluetoothIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.BluetoothUnlockToastHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.ChargeIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HeartRateIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HideStatusBarHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarIconLook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarIconsHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HomeAssistantIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HotspotIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.MusicIslandSpectrumHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.PrivacyDotDisableHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.SmallIslandIconHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.SmoothIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarScrollToTopHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarScrollToTopHook.StatusBarScrollToTopMode
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.WifiTileDisconnectHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.BigIslandMinWidthHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.IslandDimenHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.IslandFixedWidthHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.IslandIconHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.IslandTextSizeHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.IslandTopOffsetHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.CallIslandPkgHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.CardMultiLineHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.RecorderFocusHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox.XiaomiReplyBoxHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline.IslandOuterGlowHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline.IslandOutlineHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.toast.ToastUiInterceptHook
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.EnumSet

interface HookSettings {
    fun boolean(key: String, default: Boolean): Boolean
    fun int(key: String, default: Int): Int
    fun double(key: String, default: Double): Double
    fun string(key: String, default: String = ""): String
    fun appValues(name: String): List<String>
}

enum class HookGroup(val needsStatusBarTint: Boolean = false) {
    LOCKSCREEN_EXPAND,
    HIDING_RULES,
    SMOOTH_ISLAND,
    SMALL_ICON,
    SCROLL_TO_TOP,
    WIFI_TILE,
    PRIVACY_DOT,
    BLUETOOTH_UNLOCK_TOAST,
    BLUETOOTH_ISLAND,
    HEART_RATE_ISLAND,
    CHARGE_ISLAND,
    HOTSPOT_ISLAND,
    HIDE_STATUS_BAR,
    STATUS_BAR_ICONS,
    MUSIC_SPECTRUM,
    XIAOMI_REPLY_BOX,
    CALL_ISLAND,
    RECORDER_FOCUS,
    RECENT_MESSAGES,
    MARQUEE,
    TEXT_SIZE,
    WIDTH,
    ICON,
    ICON_COLOR(needsStatusBarTint = true),
    MINI_BAR,
    NOTIFICATION_MINI_BAR,
    GLOW,
    SURFACE(needsStatusBarTint = true),
    EXPANDED,
    TEXT_COLOR(needsStatusBarTint = true),
    FONT,
    ALIGN,
    FOCUS_TEXT_COLOR(needsStatusBarTint = true),
    MEDIA_TEXT_COLOR(needsStatusBarTint = true),
    HEIGHT,
    TOP_OFFSET,
    TOAST,
    SWIPE,
    ISLAND_STYLE,
    KEEP_ISLAND(needsStatusBarTint = true),
    CAT,
    HOME_ASSISTANT,
}

object HookGates {
    private const val TAG = "HyperIsland[HookGates]"
    private const val RECHECK_DELAY_MS = 200L

    /** Groups behind one plain switch. */
    private val SWITCHES = mapOf(
        HookGroup.LOCKSCREEN_EXPAND to PREF_ALLOW_LOCKSCREEN_AUTO_EXPAND,
        HookGroup.HIDING_RULES to TempHiddenBehaviorHook.PREF_ENABLED,
        HookGroup.SMOOTH_ISLAND to "pref_smooth_island",
        HookGroup.SMALL_ICON to "pref_small_island_icon_adjustment",
        HookGroup.WIFI_TILE to WifiTileDisconnectHook.PREF_ENABLED,
        HookGroup.PRIVACY_DOT to PrivacyDotDisableHook.PREF_ENABLED,
        HookGroup.BLUETOOTH_UNLOCK_TOAST to BluetoothUnlockToastHook.PREF_ENABLED,
        HookGroup.BLUETOOTH_ISLAND to "pref_bluetooth_island",
        HookGroup.HEART_RATE_ISLAND to "pref_heart_rate_island",
        HookGroup.CHARGE_ISLAND to "pref_charge_island",
        HookGroup.HOTSPOT_ISLAND to HotspotIslandHook.PREF_ENABLED,
        HookGroup.HIDE_STATUS_BAR to HideStatusBarHook.PREF_ENABLED,
        HookGroup.MUSIC_SPECTRUM to MusicIslandSpectrumHook.PREF_ENABLED,
        HookGroup.XIAOMI_REPLY_BOX to CorePrefKeys.PREF_XIAOMI_REPLY_BOX,
        HookGroup.CALL_ISLAND to CorePrefKeys.PREF_CALL_ISLAND,
        HookGroup.RECORDER_FOCUS to RecorderFocusHook.PREF_ENABLED,
        HookGroup.RECENT_MESSAGES to CorePrefKeys.PREF_RECENT_MESSAGES,
    )

    private val MATERIAL_TYPE_REGEX = Regex(""""type"\s*:\s*"([^"]+)"""")

    private val configSettings = object : HookSettings {
        override fun boolean(key: String, default: Boolean): Boolean = ConfigManager.getBoolean(key, default)
        override fun int(key: String, default: Int): Int = ConfigManager.getInt(key, default)
        override fun double(key: String, default: Double): Double = ConfigManager.getDouble(key, default)
        override fun string(key: String, default: String): String = ConfigManager.getString(key, default)
        override fun appValues(name: String): List<String> = ConfigManager.appValues(name)
    }

    private val mainHandler by lazy { SafeHandler(TAG) }
    private val installedGroups = EnumSet.noneOf(HookGroup::class.java)

    @Volatile private var started = false
    @Volatile private var statusBarTintInstalled = false
    @Volatile private var activeModule: XposedModule? = null
    @Volatile private var activeParam: PackageLoadedParam? = null

    private val recheckRunnable = Runnable {
        val module = activeModule ?: return@Runnable
        val param = activeParam ?: return@Runnable
        installGroups(module, param, needed(configSettings, includeAppConfigs = true))
    }

    fun needed(prefs: HookSettings): Set<HookGroup> = needed(prefs, includeAppConfigs = true)

    internal fun needed(prefs: HookSettings, includeAppConfigs: Boolean): Set<HookGroup> {
        val groups = EnumSet.noneOf(HookGroup::class.java)
        for ((group, key) in SWITCHES) if (prefs.boolean(key, false)) groups += group
        if (needsScrollToTop(prefs)) groups += HookGroup.SCROLL_TO_TOP
        if (needsStatusBarIcons(prefs)) groups += HookGroup.STATUS_BAR_ICONS
        if (needsMarquee(prefs, includeAppConfigs)) groups += HookGroup.MARQUEE
        if (needsTextSize(prefs)) groups += HookGroup.TEXT_SIZE
        if (needsWidth(prefs)) groups += HookGroup.WIDTH
        if (needsIcon(prefs)) groups += HookGroup.ICON
        if (needsIconColor(prefs)) groups += HookGroup.ICON_COLOR
        if (needsMiniBar(prefs)) groups += HookGroup.MINI_BAR
        if (needsNotificationMiniBar(prefs)) groups += HookGroup.NOTIFICATION_MINI_BAR
        if (needsGlow(prefs, includeAppConfigs)) groups += HookGroup.GLOW
        if (needsSurface(prefs)) groups += HookGroup.SURFACE
        if (needsExpanded(prefs)) groups += HookGroup.EXPANDED
        if (needsTextColor(prefs)) groups += HookGroup.TEXT_COLOR
        if (needsFont(prefs)) groups += HookGroup.FONT
        if (needsAlign(prefs)) groups += HookGroup.ALIGN
        if (needsFocusTextColor(prefs)) groups += HookGroup.FOCUS_TEXT_COLOR
        if (needsMediaTextColor(prefs)) groups += HookGroup.MEDIA_TEXT_COLOR
        if (needsHeight(prefs)) groups += HookGroup.HEIGHT
        if (needsTopOffset(prefs)) groups += HookGroup.TOP_OFFSET
        if (includeAppConfigs && needsToast(prefs)) groups += HookGroup.TOAST
        if (needsSwipe(prefs, includeAppConfigs)) groups += HookGroup.SWIPE
        if (needsIslandStyle(prefs)) groups += HookGroup.ISLAND_STYLE
        if (needsKeepIsland(prefs)) groups += HookGroup.KEEP_ISLAND
        if (needsCat(prefs)) groups += HookGroup.CAT
        if (needsHomeAssistant(prefs)) groups += HookGroup.HOME_ASSISTANT
        return groups
    }

    fun start(module: XposedModule, param: PackageLoadedParam) {
        synchronized(this) {
            activeModule = module
            activeParam = param
            if (started) return
            started = true
        }
        // Install flat-key gates synchronously; defer per-app shard scans to the main looper.
        installGroups(module, param, needed(configSettings, includeAppConfigs = false))
        ConfigManager.addChangeListener {
            mainHandler.removeCallbacks(recheckRunnable)
            mainHandler.postDelayed(recheckRunnable, RECHECK_DELAY_MS)
        }
        mainHandler.post(recheckRunnable)
    }

    private fun installGroups(
        module: XposedModule,
        param: PackageLoadedParam,
        required: Set<HookGroup>,
    ) {
        if (OriginalHyperIslandDetector.isInStandby()) return
        for (group in HookGroup.entries) {
            if (OriginalHyperIslandDetector.isInStandby()) return
            if (group !in required) continue
            val shouldInstall = synchronized(installedGroups) { installedGroups.add(group) }
            if (!shouldInstall) continue
            if (group.needsStatusBarTint) ensureStatusBarTint(module, param)
            installGroup(group, module, param)
        }
    }

    private fun ensureStatusBarTint(module: XposedModule, param: PackageLoadedParam) {
        if (statusBarTintInstalled) return
        synchronized(this) {
            if (statusBarTintInstalled) return
            statusBarTintInstalled = true
        }
        StatusBarTextColorHook.init(module, param)
    }

    private fun installGroup(group: HookGroup, module: XposedModule, param: PackageLoadedParam) {
        when (group) {
            HookGroup.LOCKSCREEN_EXPAND -> TempHiddenBehaviorHook.init(module, param)
            HookGroup.HIDING_RULES -> {
                TempHiddenBehaviorHook.init(module, param)
                TempHiddenBehaviorHook.applyRules(module)
            }
            HookGroup.SMOOTH_ISLAND -> SmoothIslandHook.init(module, param)
            HookGroup.SMALL_ICON -> SmallIslandIconHook.init(module, param)
            HookGroup.SCROLL_TO_TOP -> StatusBarScrollToTopHook.init(module, param)
            HookGroup.WIFI_TILE -> WifiTileDisconnectHook.init(module, param)
            HookGroup.PRIVACY_DOT -> PrivacyDotDisableHook.init(module, param)
            HookGroup.BLUETOOTH_UNLOCK_TOAST -> BluetoothUnlockToastHook.init(module, param)
            HookGroup.BLUETOOTH_ISLAND -> BluetoothIslandHook.init(module, param)
            HookGroup.HEART_RATE_ISLAND -> HeartRateIslandHook.init(module, param)
            HookGroup.CHARGE_ISLAND -> ChargeIslandHook.init(module, param)
            HookGroup.HOTSPOT_ISLAND -> {
                HotspotIslandHook.init(module, param)
                IslandSwipeActionHook.init(module, param)
            }
            HookGroup.HIDE_STATUS_BAR -> HideStatusBarHook.init(module, param)
            HookGroup.STATUS_BAR_ICONS -> StatusBarIconsHook.init(module, param)
            HookGroup.MUSIC_SPECTRUM -> MusicIslandSpectrumHook.init(module, param)
            HookGroup.XIAOMI_REPLY_BOX -> XiaomiReplyBoxHook.init(module, param)
            HookGroup.CALL_ISLAND -> CallIslandPkgHook.init(module, param)
            HookGroup.RECORDER_FOCUS -> RecorderFocusHook.init(module, param)
            HookGroup.RECENT_MESSAGES -> CardMultiLineHook.init(module, param)
            HookGroup.MARQUEE -> MarqueeHook.init(module, param)
            HookGroup.TEXT_SIZE -> IslandTextSizeHook.init(module, param)
            HookGroup.WIDTH -> {
                BigIslandMinWidthHook.init(module, param)
                IslandFixedWidthHook.init(module, param)
            }
            HookGroup.ICON -> IslandIconHook.init(module, param)
            HookGroup.ICON_COLOR -> IslandIconColorHook.init(module, param)
            HookGroup.MINI_BAR -> IslandMiniBarHook.init(module, param)
            HookGroup.NOTIFICATION_MINI_BAR -> NotificationMiniBarHook.init(module, param)
            HookGroup.GLOW -> IslandOuterGlowHook.init(module, param)
            HookGroup.SURFACE -> {
                IslandBackgroundHook.init(module, param)
                IslandBlurHook.init(module, param)
                IslandTransitionVisualHook.init(module, param)
                IslandCornerHook.init(module, param)
                IslandOfficialMaterialCornerHook.init(module, param)
                TextShadeHook.init(module, param)
                IslandOutlineHook.init(module, param)
            }
            HookGroup.EXPANDED -> {
                ExpandedCollapseAnimationHook.init(module, param)
                ExpandedLivelyAnimationHook.init(module, param)
                ExpandedPressTiltHook.init(module, param)
                ExpandedLayoutHook.init(module, param)
                ExpandedGestureFollowHook.init(module, param)
            }
            HookGroup.TEXT_COLOR -> {
                IslandTextColorHook.init(module, param)
                TimerTextColorHook.init(module, param)
            }
            HookGroup.FONT -> IslandFontTuningHook.init(module, param)
            HookGroup.ALIGN -> IslandTextAlignHook.init(module, param)
            HookGroup.FOCUS_TEXT_COLOR -> FocusNotificationTextColorHook.init(module, param)
            HookGroup.MEDIA_TEXT_COLOR -> MediaNotificationTextColorHook.init(module, param)
            HookGroup.HEIGHT -> IslandDimenHook.init(module, param)
            HookGroup.TOP_OFFSET -> IslandTopOffsetHook.init(module, param)
            HookGroup.TOAST -> ToastUiInterceptHook.init(module, param)
            HookGroup.SWIPE -> IslandSwipeActionHook.init(module, param)
            HookGroup.ISLAND_STYLE -> {
                SingleIslandDispatchHook.init(module, param)
                if (HyperOsVersionUtil.isThreeIslandSupported()) {
                    ThreeIslandStyleHook.init(module, param)
                }
            }
            HookGroup.KEEP_ISLAND -> {
                DynamicIslandVisibilityHook.init(module, param)
                KeepIslandHook.init(module, param)
            }
            HookGroup.CAT -> CatIslandHook.init(module, param)
            HookGroup.HOME_ASSISTANT -> HomeAssistantIslandHook.init(module, param)
        }
    }

    private fun needsScrollToTop(prefs: HookSettings): Boolean =
        StatusBarScrollToTopMode.fromStoredValue(prefs.string(StatusBarScrollToTopMode.KEY)) !=
            StatusBarScrollToTopMode.SYSTEM

    private fun hasOwnIslands(prefs: HookSettings, includeAppConfigs: Boolean): Boolean {
        val hasSelectedApps = prefs.string("pref_generic_whitelist")
            .split(',')
            .any { it.isNotBlank() }
        if (hasSelectedApps) return true
        return includeAppConfigs &&
            prefs.appValues("forward").any { it.trim().equals("true", ignoreCase = true) }
    }

    private fun needsMarquee(prefs: HookSettings, includeAppConfigs: Boolean): Boolean {
        if (!hasOwnIslands(prefs, includeAppConfigs)) return false
        if (prefs.boolean("pref_default_marquee", FeatureDefaults.DEFAULT_MARQUEE)) return true
        val autoHide = prefs.string("pref_default_marquee_auto_hide", "off").trim().lowercase()
        if (autoHide.isNotEmpty() && autoHide != "off") return true
        if (!includeAppConfigs) return false
        if (prefs.appValues("marquee").any { it.trim().equals("on", ignoreCase = true) }) return true
        return prefs.appValues("marquee_auto_hide").any { raw ->
            val value = raw.trim().lowercase()
            value.isNotEmpty() && value != "default" && value != "off"
        }
    }

    private fun needsTextSize(prefs: HookSettings): Boolean =
        prefs.int("pref_island_text_scale", 100) != 100 ||
            prefs.int("pref_island_text_area_height", 0) != 0

    private fun needsWidth(prefs: HookSettings): Boolean =
        prefs.int("pref_big_island_max_width", 0) != 0 ||
            prefs.int("pref_big_island_min_width", 0) != 0 ||
            prefs.int("pref_small_island_width", 34) != 34 ||
            prefs.int("pref_small_island_horizontal_offset", 0) != 0 ||
            (prefs.boolean(IslandWidthPreferences.KEEP_ENABLED_KEY, false) &&
                prefs.boolean(KEEP_ISLAND_MASTER_KEY, FeatureDefaults.KEEP_ISLAND_MASTER)) ||
            (prefs.boolean(CatDenSettings.FIXED_WIDTH_ENABLED, false) &&
                prefs.boolean(CatDenSettings.SHOW_ON_ISLAND, CatDenSettings.SHOW_ON_ISLAND_DEFAULT) &&
                CatDenSettings.displayMode(prefs.string(CatDenSettings.DISPLAY_MODE)) == CatDenSettings.SEPARATE)

    private fun needsIcon(prefs: HookSettings): Boolean =
        prefs.int("pref_round_icon_radius", 40) != 40 ||
            prefs.double("pref_island_icon_padding", 8.0) != 8.0 ||
            prefs.int("pref_island_icon_size", 100) != 100

    private fun needsIconColor(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_island_icon_color_mode", "default"), "default")

    private fun needsMiniBar(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_island_mini_bar_behavior", "system"), "system")

    private fun needsNotificationMiniBar(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_notification_mini_bar_behavior", "system"), "system")

    private fun needsGlow(prefs: HookSettings, includeAppConfigs: Boolean): Boolean {
        if (nonDefaultString(prefs.string("pref_default_outer_glow", "off"), "off")) return true
        if (nonDefaultString(prefs.string("pref_default_island_outer_glow", "off"), "off")) return true
        if (prefs.boolean("pref_small_island_glow", false)) return true
        if (prefs.boolean("pref_bluetooth_island_outer_glow", false)) return true
        if (prefs.boolean("pref_charge_island_outer_glow", false)) return true
        if (prefs.int("pref_outer_glow_range", 0) != 0) return true
        if (!includeAppConfigs) return false
        return prefs.appValues("outer_glow").any(::isActiveGlowValue) ||
            prefs.appValues("island_outer_glow").any(::isActiveGlowValue)
    }

    private fun isActiveGlowValue(raw: String): Boolean =
        when (raw.trim().lowercase()) {
            "on", "follow_dynamic" -> true
            else -> false
        }

    private fun needsSurface(prefs: HookSettings): Boolean {
        if (prefs.string("pref_island_bg_small_path").isNotBlank() ||
            prefs.string("pref_island_bg_big_path").isNotBlank() ||
            prefs.string("pref_island_bg_expand_path").isNotBlank()
        ) return true
        if (hasCustomMaterial(prefs)) return true
        if (prefs.int(IslandCornerPreferences.ISLAND, -1) != -1 ||
            prefs.int(IslandCornerPreferences.EXPAND, -1) != -1
        ) return true
        if (nonDefaultString(prefs.string("pref_island_outline_mode", "system"), "system") ||
            nonDefaultString(prefs.string("pref_focus_outline_mode", "system"), "system")
        ) return true
        return false
    }

    private fun hasCustomMaterial(prefs: HookSettings): Boolean {
        val bigRaw = prefs.string("pref_island_material_big_config")
        if (bigRaw.isNotBlank()) {
            if (isCustomMaterialJson(bigRaw)) return true
            if (!prefs.boolean("pref_island_material_small_follow_big", true) &&
                isCustomMaterialJson(prefs.string("pref_island_material_small_config"))
            ) return true
            if (!prefs.boolean("pref_island_material_expand_follow_big", true) &&
                isCustomMaterialJson(prefs.string("pref_island_material_expand_config"))
            ) return true
            return false
        }
        return prefs.boolean("pref_island_blur_small_enabled", false) ||
            prefs.boolean("pref_island_blur_big_enabled", false) ||
            prefs.boolean("pref_island_blur_expand_enabled", false)
    }

    private fun isCustomMaterialJson(raw: String): Boolean {
        if (raw.isBlank()) return false
        val type = MATERIAL_TYPE_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim() ?: return false
        return type in CUSTOM_MATERIAL_TYPES
    }

    private fun needsExpanded(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string(ExpandedCollapsePreferences.TYPE, "system"), "system") ||
            prefs.boolean(ExpandedCollapsePreferences.ENABLED, false) ||
            prefs.boolean(ExpandedCollapsePreferences.GESTURE_FOLLOW, false) ||
            prefs.int(
                ExpandedCollapsePreferences.TOP_GAP,
                ExpandedCollapsePreferences.DEFAULT_TOP_GAP.toInt(),
            ) != ExpandedCollapsePreferences.DEFAULT_TOP_GAP.toInt() ||
            prefs.int(
                ExpandedCollapsePreferences.CONTENT_TOP_GAP,
                ExpandedCollapsePreferences.DEFAULT_CONTENT_TOP_GAP.toInt(),
            ) != ExpandedCollapsePreferences.DEFAULT_CONTENT_TOP_GAP.toInt()

    private fun needsTextColor(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_island_text_color_mode", "default"), "default")

    private fun needsFont(prefs: HookSettings): Boolean =
        prefs.int("pref_island_text_weight_percent", 100) != 100 ||
            prefs.int("pref_island_text_width_percent", 100) != 100 ||
            prefs.int("pref_island_time_width_percent", 100) != 100

    private fun needsAlign(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_island_left_text_gravity", "default"), "default") ||
            nonDefaultString(prefs.string("pref_island_right_text_gravity", "default"), "default")

    private fun needsFocusTextColor(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_focus_notification_text_color_mode", "default"), "default")

    private fun needsMediaTextColor(prefs: HookSettings): Boolean =
        nonDefaultString(prefs.string("pref_media_notification_text_color_mode", "default"), "default")

    private fun needsHeight(prefs: HookSettings): Boolean =
        prefs.double("pref_island_height", 0.0) > 0.0

    private fun needsTopOffset(prefs: HookSettings): Boolean =
        prefs.double("pref_island_top_offset", 0.0) != 0.0

    private fun needsStatusBarIcons(prefs: HookSettings): Boolean = !StatusBarIconLook.of(
        prefs.int(StatusBarIconsHook.PREF_SCALE, StatusBarIconLook.DEFAULT_SCALE),
        prefs.int(StatusBarIconsHook.PREF_OFFSET_Y, 0),
        prefs.int(StatusBarIconsHook.PREF_SIDE_INSET, 0),
    ).isDefault

    private fun needsToast(prefs: HookSettings): Boolean =
        prefs.appValues("forward").any { it.trim().equals("true", ignoreCase = true) } ||
            prefs.appValues("block").any { it.trim().equals("true", ignoreCase = true) }

    private fun needsSwipe(prefs: HookSettings, includeAppConfigs: Boolean): Boolean =
        nonDefaultString(prefs.string("pref_expanded_collapse_action", "none"), "none") ||
            nonDefaultString(prefs.string("pref_big_island_collapse_action", "none"), "none") ||
            prefs.boolean(CorePrefKeys.PREF_DEFAULT_KEEP_UNTIL_READ, false) ||
            (includeAppConfigs && prefs.appValues("keep_until_read").any { it.trim().equals("on", ignoreCase = true) })

    private fun needsIslandStyle(prefs: HookSettings): Boolean =
        IslandBehaviorConfig.effectiveStyle(
            prefs.string(IslandBehaviorConfig.STYLE_KEY, IslandBehaviorConfig.DEFAULT),
            HyperOsVersionUtil.hasModernIslandRuntime(),
        ) != IslandBehaviorConfig.DEFAULT

    private fun needsKeepIsland(prefs: HookSettings): Boolean {
        if (prefs.boolean(PrivacyIslandOptions.ENABLED_KEY, false)) return true
        if (!prefs.boolean(KEEP_ISLAND_MASTER_KEY, FeatureDefaults.KEEP_ISLAND_MASTER)) return false
        if (prefs.boolean("pref_keep_island", false) ||
            prefs.boolean("pref_keep_island_show_notification", false)
        ) return true
        if (!prefs.boolean("pref_keep_island_charging_follow_default", true) &&
            (prefs.boolean("pref_keep_island_charging_enabled", false) ||
                prefs.boolean("pref_keep_island_charging_show_notification", false))
        ) return true
        if (!prefs.boolean("pref_keep_island_locked_follow_default", true) &&
            (prefs.boolean("pref_keep_island_locked_enabled", false) ||
                prefs.boolean("pref_keep_island_locked_show_notification", false))
        ) return true
        return false
    }

    private fun needsCat(prefs: HookSettings): Boolean =
        isPetModelId(prefs.string(CatDenSettings.MODEL_ID, "")) &&
            prefs.boolean(CatDenSettings.SHOW_ON_ISLAND, CatDenSettings.SHOW_ON_ISLAND_DEFAULT)

    private fun needsHomeAssistant(prefs: HookSettings): Boolean =
        prefs.boolean(HomeAssistantContract.PREF_ENABLED, false)

    private fun nonDefaultString(raw: String, default: String): Boolean {
        val value = raw.trim().lowercase()
        return value.isNotEmpty() && value != default
    }

    private val CUSTOM_MATERIAL_TYPES = setOf("gaussian", "highlight_glass", "liquid_glass", "soft_glass")
}
