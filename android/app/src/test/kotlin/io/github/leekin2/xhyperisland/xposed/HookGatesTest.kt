package io.github.leekin2.xhyperisland.xposed

import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.ExpandedCollapsePreferences
import io.github.leekin2.xhyperisland.data.IslandCornerPreferences
import io.github.leekin2.xhyperisland.homeassistant.HomeAssistantContract
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import io.github.leekin2.xhyperisland.utils.IslandWidthPreferences
import io.github.leekin2.xhyperisland.utils.KEEP_ISLAND_MASTER_KEY
import io.github.leekin2.xhyperisland.utils.PrivacyIslandOptions
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.IslandSwipeActionHook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HookGatesTest {

    private class FakeSettings(
        private val booleans: Map<String, Boolean> = emptyMap(),
        private val ints: Map<String, Int> = emptyMap(),
        private val doubles: Map<String, Double> = emptyMap(),
        private val strings: Map<String, String> = emptyMap(),
        private val appVals: Map<String, List<String>> = emptyMap(),
    ) : HookSettings {
        override fun boolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
        override fun int(key: String, default: Int): Int = ints[key] ?: default
        override fun double(key: String, default: Double): Double = doubles[key] ?: default
        override fun string(key: String, default: String): String = strings[key] ?: default
        override fun appValues(name: String): List<String> = appVals[name].orEmpty()
    }

    @Test
    fun emptySettingsOpenNoGates() {
        assertTrue(HookGates.needed(FakeSettings()).isEmpty())
    }

    @Test
    fun explicitDefaultValuesOpenNoGates() {
        val defaults = FakeSettings(
            booleans = mapOf(
                "pref_temp_hide_behavior_enabled" to false,
                "pref_temp_hide_allow_lockscreen_auto_expand" to false,
                "pref_smooth_island" to false,
                "pref_wifi_tile_disconnect_only" to false,
                "pref_default_marquee" to true,
                "pref_small_island_glow" to false,
                "pref_bluetooth_island_outer_glow" to false,
                "pref_charge_island_outer_glow" to false,
                "pref_hotspot_island" to false,
                "pref_hide_status_bar" to false,
                CorePrefKeys.PREF_XIAOMI_REPLY_BOX to false,
                CorePrefKeys.PREF_CALL_ISLAND to false,
                CorePrefKeys.PREF_RECENT_MESSAGES to false,
                CorePrefKeys.PREF_DEFAULT_KEEP_UNTIL_READ to false,
                "pref_island_blur_small_enabled" to false,
                "pref_island_blur_big_enabled" to false,
                "pref_island_blur_expand_enabled" to false,
                "pref_island_material_small_follow_big" to true,
                "pref_island_material_expand_follow_big" to true,
                ExpandedCollapsePreferences.ENABLED to false,
                ExpandedCollapsePreferences.GESTURE_FOLLOW to false,
                KEEP_ISLAND_MASTER_KEY to true,
                "pref_keep_island" to false,
                "pref_keep_island_show_notification" to false,
                "pref_keep_island_charging_follow_default" to true,
                "pref_keep_island_charging_enabled" to true,
                "pref_keep_island_locked_follow_default" to true,
                "pref_keep_island_locked_enabled" to true,
                PrivacyIslandOptions.ENABLED_KEY to false,
                IslandWidthPreferences.KEEP_ENABLED_KEY to false,
                CatDenSettings.FIXED_WIDTH_ENABLED to false,
                CatDenSettings.SHOW_ON_ISLAND to CatDenSettings.SHOW_ON_ISLAND_DEFAULT,
                HomeAssistantContract.PREF_ENABLED to false,
            ),
            ints = mapOf(
                "pref_island_text_scale" to 100,
                "pref_island_text_area_height" to 0,
                "pref_big_island_max_width" to 0,
                "pref_big_island_min_width" to 0,
                "pref_small_island_width" to 34,
                "pref_small_island_horizontal_offset" to 0,
                "pref_round_icon_radius" to 40,
                "pref_island_icon_size" to 100,
                "pref_outer_glow_range" to 0,
                IslandCornerPreferences.ISLAND to -1,
                IslandCornerPreferences.EXPAND to -1,
                ExpandedCollapsePreferences.TOP_GAP to ExpandedCollapsePreferences.DEFAULT_TOP_GAP.toInt(),
                ExpandedCollapsePreferences.CONTENT_TOP_GAP to ExpandedCollapsePreferences.DEFAULT_CONTENT_TOP_GAP.toInt(),
                "pref_island_text_weight_percent" to 100,
                "pref_island_text_width_percent" to 100,
                "pref_island_time_width_percent" to 100,
            ),
            doubles = mapOf(
                "pref_island_icon_padding" to 8.0,
                "pref_island_height" to 0.0,
                "pref_island_top_offset" to 0.0,
            ),
            strings = mapOf(
                "pref_status_bar_scroll_to_top_mode" to "system",
                "pref_default_marquee_auto_hide" to "off",
                "pref_island_icon_color_mode" to "default",
                "pref_island_mini_bar_behavior" to "system",
                "pref_notification_mini_bar_behavior" to "system",
                "pref_default_outer_glow" to "off",
                "pref_default_island_outer_glow" to "off",
                "pref_island_bg_small_path" to "",
                "pref_island_bg_big_path" to "",
                "pref_island_bg_expand_path" to "",
                "pref_island_material_big_config" to """{"type":"default"}""",
                "pref_island_outline_mode" to "system",
                "pref_focus_outline_mode" to "system",
                ExpandedCollapsePreferences.TYPE to "system",
                "pref_island_text_color_mode" to "default",
                "pref_island_left_text_gravity" to "default",
                "pref_island_right_text_gravity" to "default",
                "pref_focus_notification_text_color_mode" to "default",
                "pref_media_notification_text_color_mode" to "default",
                "pref_expanded_collapse_action" to "none",
                "pref_big_island_collapse_action" to "none",
                IslandBehaviorConfig.STYLE_KEY to IslandBehaviorConfig.DEFAULT,
                CatDenSettings.MODEL_ID to "",
            ),
            appVals = mapOf(
                "marquee" to listOf("default", "off"),
                "marquee_auto_hide" to listOf("default", "off"),
                "outer_glow" to listOf("default", "off"),
                "island_outer_glow" to listOf("default", "off"),
                "forward" to listOf("false"),
                "block" to listOf("false"),
                "keep_until_read" to listOf("default", "off"),
            ),
        )
        assertTrue(HookGates.needed(defaults).isEmpty())
    }

    @Test
    fun eachGateCanBeOpenedIndividually() {
        val cases: List<Pair<HookGroup, FakeSettings>> = listOf(
            HookGroup.LOCKSCREEN_EXPAND to
                FakeSettings(booleans = mapOf("pref_temp_hide_allow_lockscreen_auto_expand" to true)),
            HookGroup.HIDING_RULES to FakeSettings(booleans = mapOf("pref_temp_hide_behavior_enabled" to true)),
            HookGroup.SMOOTH_ISLAND to FakeSettings(booleans = mapOf("pref_smooth_island" to true)),
            HookGroup.SMALL_ICON to FakeSettings(booleans = mapOf("pref_small_island_icon_adjustment" to true)),
            HookGroup.SCROLL_TO_TOP to FakeSettings(strings = mapOf("pref_status_bar_scroll_to_top_mode" to "double_tap")),
            HookGroup.WIFI_TILE to FakeSettings(booleans = mapOf("pref_wifi_tile_disconnect_only" to true)),
            HookGroup.PRIVACY_DOT to FakeSettings(booleans = mapOf("pref_disable_status_bar_privacy_dot" to true)),
            HookGroup.BLUETOOTH_UNLOCK_TOAST to FakeSettings(booleans = mapOf("pref_disable_bluetooth_unlock_toast" to true)),
            HookGroup.BLUETOOTH_ISLAND to FakeSettings(booleans = mapOf("pref_bluetooth_island" to true)),
            HookGroup.HEART_RATE_ISLAND to FakeSettings(booleans = mapOf("pref_heart_rate_island" to true)),
            HookGroup.CHARGE_ISLAND to FakeSettings(booleans = mapOf("pref_charge_island" to true)),
            HookGroup.HOTSPOT_ISLAND to FakeSettings(booleans = mapOf("pref_hotspot_island" to true)),
            HookGroup.HIDE_STATUS_BAR to FakeSettings(booleans = mapOf("pref_hide_status_bar" to true)),
            HookGroup.STATUS_BAR_ICONS to FakeSettings(ints = mapOf("pref_status_bar_icon_scale" to 90)),
            HookGroup.MUSIC_SPECTRUM to FakeSettings(booleans = mapOf("pref_music_island_spectrum" to true)),
            HookGroup.XIAOMI_REPLY_BOX to FakeSettings(booleans = mapOf(CorePrefKeys.PREF_XIAOMI_REPLY_BOX to true)),
            HookGroup.CALL_ISLAND to FakeSettings(booleans = mapOf(CorePrefKeys.PREF_CALL_ISLAND to true)),
            HookGroup.RECORDER_FOCUS to FakeSettings(booleans = mapOf("pref_screen_recorder_island" to true)),
            HookGroup.RECENT_MESSAGES to FakeSettings(booleans = mapOf(CorePrefKeys.PREF_RECENT_MESSAGES to true)),
            HookGroup.MARQUEE to FakeSettings(strings = mapOf("pref_generic_whitelist" to "com.whatsapp")),
            HookGroup.TEXT_SIZE to FakeSettings(ints = mapOf("pref_island_text_scale" to 110)),
            HookGroup.WIDTH to FakeSettings(ints = mapOf("pref_small_island_width" to 40)),
            HookGroup.ICON to FakeSettings(ints = mapOf("pref_round_icon_radius" to 25)),
            HookGroup.ICON_COLOR to FakeSettings(strings = mapOf("pref_island_icon_color_mode" to "white")),
            HookGroup.MINI_BAR to FakeSettings(strings = mapOf("pref_island_mini_bar_behavior" to "hide")),
            HookGroup.NOTIFICATION_MINI_BAR to FakeSettings(strings = mapOf("pref_notification_mini_bar_behavior" to "hide")),
            HookGroup.GLOW to FakeSettings(strings = mapOf("pref_default_outer_glow" to "on")),
            HookGroup.SURFACE to FakeSettings(strings = mapOf("pref_island_material_big_config" to """{"type":"liquid_glass"}""")),
            HookGroup.EXPANDED to FakeSettings(strings = mapOf(ExpandedCollapsePreferences.TYPE to "lively")),
            HookGroup.TEXT_COLOR to FakeSettings(strings = mapOf("pref_island_text_color_mode" to "follow_status_bar")),
            HookGroup.FONT to FakeSettings(ints = mapOf("pref_island_text_weight_percent" to 120)),
            HookGroup.ALIGN to FakeSettings(strings = mapOf("pref_island_left_text_gravity" to "center")),
            HookGroup.FOCUS_TEXT_COLOR to FakeSettings(strings = mapOf("pref_focus_notification_text_color_mode" to "white")),
            HookGroup.MEDIA_TEXT_COLOR to FakeSettings(strings = mapOf("pref_media_notification_text_color_mode" to "black")),
            HookGroup.HEIGHT to FakeSettings(doubles = mapOf("pref_island_height" to 38.0)),
            HookGroup.TOP_OFFSET to FakeSettings(doubles = mapOf("pref_island_top_offset" to 2.5)),
            HookGroup.TOAST to FakeSettings(appVals = mapOf("block" to listOf("true"))),
            HookGroup.SWIPE to FakeSettings(strings = mapOf("pref_expanded_collapse_action" to "dismiss")),
            HookGroup.ISLAND_STYLE to FakeSettings(strings = mapOf(IslandBehaviorConfig.STYLE_KEY to IslandBehaviorConfig.SINGLE)),
            HookGroup.KEEP_ISLAND to FakeSettings(booleans = mapOf("pref_keep_island" to true)),
            HookGroup.CAT to FakeSettings(booleans = mapOf(CatDenSettings.SHOW_ON_ISLAND to true), strings = mapOf(CatDenSettings.MODEL_ID to "123e4567-e89b-12d3-a456-426614174000")),
            HookGroup.HOME_ASSISTANT to FakeSettings(booleans = mapOf(HomeAssistantContract.PREF_ENABLED to true)),
        )

        assertEquals(HookGroup.entries.toSet(), cases.map { it.first }.toSet())
        for ((expectedGroup, settings) in cases) {
            assertEquals("Expected only $expectedGroup", setOf(expectedGroup), HookGates.needed(settings))
        }
    }

    @Test
    fun singleAppChannelSettingsOpenGlowAndMarqueeGates() {
        assertEquals(
            setOf(HookGroup.GLOW),
            HookGates.needed(FakeSettings(appVals = mapOf("outer_glow" to listOf("default", "on")))),
        )
        assertEquals(
            setOf(HookGroup.GLOW),
            HookGates.needed(FakeSettings(appVals = mapOf("outer_glow" to listOf("follow_dynamic")))),
        )
        assertEquals(
            setOf(HookGroup.GLOW),
            HookGates.needed(FakeSettings(appVals = mapOf("island_outer_glow" to listOf("on")))),
        )
        assertEquals(
            setOf(HookGroup.MARQUEE),
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf("pref_default_marquee" to false),
                    strings = mapOf("pref_generic_whitelist" to "com.whatsapp"),
                    appVals = mapOf("marquee" to listOf("off", "on")),
                ),
            ),
        )
        assertEquals(
            setOf(HookGroup.MARQUEE),
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf("pref_default_marquee" to false),
                    strings = mapOf("pref_generic_whitelist" to "com.whatsapp"),
                    appVals = mapOf("marquee_auto_hide" to listOf("default", "1")),
                ),
            ),
        )
        assertEquals(
            setOf(HookGroup.TOAST, HookGroup.MARQUEE),
            HookGates.needed(FakeSettings(appVals = mapOf("forward" to listOf("true")))),
        )
        assertTrue(
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf("pref_default_marquee" to true),
                    strings = mapOf("pref_default_marquee_auto_hide" to "1_override"),
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun keepIslandMasterSwitchBlocksKeepIslandButNotPrivacyIsland() {
        assertTrue(
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf(
                        KEEP_ISLAND_MASTER_KEY to false,
                        "pref_keep_island" to true,
                    ),
                ),
            ).isEmpty(),
        )
        assertEquals(
            setOf(HookGroup.KEEP_ISLAND),
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf(
                        KEEP_ISLAND_MASTER_KEY to false,
                        PrivacyIslandOptions.ENABLED_KEY to true,
                    ),
                ),
            ),
        )
    }

    @Test
    fun fixedWidthGatesStayClosedByDefaultAndOpenWhenEnabled() {
        assertEquals(
            setOf(HookGroup.WIDTH),
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf(IslandWidthPreferences.KEEP_ENABLED_KEY to true),
                ),
            ),
        )
        assertTrue(
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf(
                        KEEP_ISLAND_MASTER_KEY to false,
                        IslandWidthPreferences.KEEP_ENABLED_KEY to true,
                    ),
                ),
            ).isEmpty(),
        )
        assertTrue(
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf(CatDenSettings.FIXED_WIDTH_ENABLED to true, CatDenSettings.SHOW_ON_ISLAND to true),
                    strings = mapOf(CatDenSettings.DISPLAY_MODE to CatDenSettings.KEEP),
                ),
            ).isEmpty(),
        )
        assertEquals(
            setOf(HookGroup.WIDTH),
            HookGates.needed(
                FakeSettings(
                    booleans = mapOf(CatDenSettings.FIXED_WIDTH_ENABLED to true, CatDenSettings.SHOW_ON_ISLAND to true),
                    strings = mapOf(CatDenSettings.DISPLAY_MODE to CatDenSettings.SEPARATE),
                ),
            ),
        )
    }

    @Test
    fun keepUntilReadOpensSwipeGateAndResolvesHideWithoutExplicitSwipePref() {
        assertEquals(
            setOf(HookGroup.SWIPE),
            HookGates.needed(
                FakeSettings(booleans = mapOf(CorePrefKeys.PREF_DEFAULT_KEEP_UNTIL_READ to true)),
            ),
        )
        assertEquals(
            setOf(HookGroup.SWIPE),
            HookGates.needed(
                FakeSettings(appVals = mapOf("keep_until_read" to listOf("default", "on"))),
            ),
        )
        assertEquals("hide_island", IslandSwipeActionHook.resolveEffectiveSwipeAction("none", keepUntilRead = true))
        assertEquals("none", IslandSwipeActionHook.resolveEffectiveSwipeAction("none", keepUntilRead = false))
        assertEquals(
            "cancel_notification",
            IslandSwipeActionHook.resolveEffectiveSwipeAction("cancel_notification", keepUntilRead = true),
        )
    }
}
