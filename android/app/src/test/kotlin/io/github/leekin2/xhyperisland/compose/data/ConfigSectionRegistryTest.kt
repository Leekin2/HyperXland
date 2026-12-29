package io.github.leekin2.xhyperisland.compose.data

import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.SystemUiEffectLevel
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.percentText
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigSectionRegistryTest {
    @Test
    fun privateKeysAndEndpointUrlsNeverMatchAnyExportSection() {
        for (privateKey in ConfigStorageSchema.privateKeys) {
            assertFalse(
                "Private key $privateKey must not match any config section",
                ConfigSectionGroups.any { it.matches(privateKey) },
            )
        }
        assertFalse(ConfigSectionGroups.any { it.matches("pref_ai_url") })
        assertFalse(ConfigSectionGroups.any { it.matches("pref_home_assistant_url") })
    }

    @Test
    fun step5SectionsIncludeFixedWidthEffectLevelAndCoreKeys() {
        val catDen = ConfigSectionGroups.firstNotNullOfOrNull { it.find("cat_den") }
        assertNotNull(catDen)
        assertTrue(catDen!!.matches(CatDenSettings.FIXED_WIDTH_ENABLED))
        assertTrue(catDen.matches(CatDenSettings.FIXED_WIDTH))

        val effectLevel = ConfigSectionGroups.firstNotNullOfOrNull { it.find("ext_system_ui_effect_level") }
        assertNotNull(effectLevel)
        assertTrue(effectLevel!!.matches(SystemUiEffectLevel.KEY))

        val messages = ConfigSectionGroups.firstNotNullOfOrNull { it.find("message_reply") }!!
        assertTrue(messages.matches("pref_copy_code"))
        assertTrue(messages.matches("pref_island_reply"))
        val general = ConfigSectionGroups.firstNotNullOfOrNull { it.find("general") }!!
        assertTrue(general.matches("pref_run_with_original"))
        val layout = ConfigSectionGroups.firstNotNullOfOrNull { it.find("appearance_layout") }!!
        assertTrue(layout.matches("pref_island_behavior_style"))
    }

    @Test
    fun percentTextFormatsNullAndFloats() {
        assertEquals("--%", percentText(null, Locale.ENGLISH))
        assertEquals("0%", percentText(0f, Locale.ENGLISH))
        assertEquals("78%", percentText(78.9f, Locale.ENGLISH))
        assertEquals("100%", percentText(100f, Locale.ENGLISH))
    }
}
