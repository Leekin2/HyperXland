package io.github.leekin2.xhyperisland.compose.data

import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.SystemUiEffectLevel
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.percentText
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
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
        assertTrue(messages.matches("pref_call_island"))
        assertTrue(messages.matches("pref_island_reply"))
        assertTrue(messages.matches("pref_recent_messages"))
        assertTrue(messages.matches("pref_island_quick_replies"))
        assertTrue(messages.matches("pref_island_quick_replies_items"))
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

    @Test
    fun presetValidationUsesBackupRulesForQuickRepliesWithoutBreakingOtherKeys() {
        val section = findConfigSection("message_reply")!!
        val valid = PresetStore.validateSectionValues(
            section,
            JSONObject()
                .put("pref_island_reply", true)
                .put("pref_copy_code", true)
                .put("pref_call_island", true)
                .put("pref_xiaomi_reply_box", false)
                .put("pref_island_quick_replies", true)
                .put("pref_island_quick_replies_items", """["  Tamam\n", "", "Yoldayım", "Sonra ararım", "Fazla"]""")
                .put("pref_debug_log", true),
        )
        assertEquals(true, valid.values["pref_island_reply"])
        assertEquals(true, valid.values["pref_copy_code"])
        assertEquals(true, valid.values["pref_call_island"])
        assertEquals(false, valid.values["pref_xiaomi_reply_box"])
        assertEquals(true, valid.values["pref_island_quick_replies"])
        assertEquals("""["Tamam","Yoldayım","Sonra ararım"]""", valid.values["pref_island_quick_replies_items"])
        assertFalse(valid.values.containsKey("pref_debug_log"))
        assertTrue(valid.invalidKeys.isEmpty())

        val brokenTypes = PresetStore.validateSectionValues(
            section,
            JSONObject()
                .put("pref_island_reply", true)
                .put("pref_island_quick_replies", "yes")
                .put("pref_island_quick_replies_items", JSONArray(listOf("Tamam"))),
        )
        assertEquals(true, brokenTypes.values["pref_island_reply"])
        assertFalse(brokenTypes.values.containsKey("pref_island_quick_replies"))
        assertFalse(brokenTypes.values.containsKey("pref_island_quick_replies_items"))
        assertEquals(setOf("pref_island_quick_replies", "pref_island_quick_replies_items"), brokenTypes.invalidKeys)

        val brokenStrings = PresetStore.validateSectionValues(
            section,
            JSONObject()
                .put("pref_island_quick_replies", 123)
                .put("pref_island_quick_replies_items", "not-json"),
        )
        assertTrue(brokenStrings.values.isEmpty())
        assertEquals(setOf("pref_island_quick_replies", "pref_island_quick_replies_items"), brokenStrings.invalidKeys)

        val sizeSection = findConfigSection("appearance_size")!!
        val sizeValidated = PresetStore.validateSectionValues(
            sizeSection,
            JSONObject()
                .put("pref_island_height", 42.5)
                .put("pref_big_island_max_width", 360),
        )
        assertEquals(42.5, sizeValidated.values["pref_island_height"])
        assertEquals(360, sizeValidated.values["pref_big_island_max_width"])
        assertTrue(sizeValidated.invalidKeys.isEmpty())
    }
}
