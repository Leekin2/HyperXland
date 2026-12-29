package io.github.leekin2.xhyperisland.data

import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.utils.KEEP_ISLAND_MASTER_KEY
import io.github.leekin2.xhyperisland.xposed.HookGates
import io.github.leekin2.xhyperisland.xposed.HookSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureDefaultsTest {

    private class Settings(private val booleans: Map<String, Boolean> = emptyMap(), private val strings: Map<String, String> = emptyMap()) : HookSettings {
        override fun boolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
        override fun int(key: String, default: Int): Int = default
        override fun double(key: String, default: Double): Double = default
        override fun string(key: String, default: String): String = strings[key] ?: default
        override fun appValues(name: String): List<String> = emptyList()
    }

    @Test
    fun featuresWithTheirOwnEffectStartOff() {
        assertFalse(FeatureDefaults.SETTINGS_HOME_ENTRY)
        assertFalse(CatDenSettings.SHOW_ON_ISLAND_DEFAULT)
    }

    @Test
    fun keepIslandMasterDefaultAloneLoadsNoHook() {
        val settings = Settings(booleans = mapOf(KEEP_ISLAND_MASTER_KEY to FeatureDefaults.KEEP_ISLAND_MASTER))
        assertTrue(HookGates.needed(settings).isEmpty())
    }

    @Test
    fun choosingAPetWithDefaultsLoadsNoHook() {
        val settings = Settings(strings = mapOf(CatDenSettings.MODEL_ID to "123e4567-e89b-12d3-a456-426614174000"))
        assertTrue(HookGates.needed(settings).isEmpty())
    }

    @Test
    fun subSettingDefaultsLoadNoHookWithoutTheirMasterSwitch() {
        val settings = Settings(
            booleans = mapOf(
                "pref_settings_home_entry_same_group" to FeatureDefaults.SETTINGS_HOME_ENTRY_SAME_GROUP,
                "pref_keep_island_auto_hide" to FeatureDefaults.KEEP_ISLAND_AUTO_HIDE,
                "pref_resume_notification" to FeatureDefaults.DOWNLOAD_RESUME_NOTIFICATION,
                "pref_download_show_task_icon" to FeatureDefaults.DOWNLOAD_SHOW_TASK_ICON,
                "pref_round_icon" to FeatureDefaults.ROUND_ICON,
                "pref_island_glass_gyroscope" to FeatureDefaults.GLASS_GYROSCOPE,
                "pref_default_marquee" to FeatureDefaults.DEFAULT_MARQUEE,
                CatDenSettings.EXPANDABLE to CatDenSettings.EXPANDABLE_DEFAULT,
            ),
        )
        assertTrue(HookGates.needed(settings).isEmpty())
    }

    @Test
    fun defaultMarqueeSpeedScalesWithDensityAndRoundsToTen() {
        org.junit.Assert.assertEquals(200, FeatureDefaults.defaultMarqueeSpeedPx(3.5f))
        org.junit.Assert.assertEquals(170, FeatureDefaults.defaultMarqueeSpeedPx(3.0f))
        org.junit.Assert.assertEquals(160, FeatureDefaults.defaultMarqueeSpeedPx(2.75f))
        org.junit.Assert.assertEquals(110, FeatureDefaults.defaultMarqueeSpeedPx(2.0f))
        org.junit.Assert.assertEquals(60, FeatureDefaults.defaultMarqueeSpeedPx(1.0f))
        org.junit.Assert.assertEquals(100, FeatureDefaults.defaultMarqueeSpeedPx(0f))
    }
}
