package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import io.github.leekin2.xhyperisland.compose.data.IslandMaterialConfig
import io.github.leekin2.xhyperisland.compose.data.IslandMaterialType
import io.github.leekin2.xhyperisland.data.ExpandedCollapsePreferences as AnimKeys
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftGlassPresetTest {

    private fun loadRawPreset(): String {
        val candidates = listOf(
            File("src/main/res/raw/soft_glass_preset.json"),
            File("app/src/main/res/raw/soft_glass_preset.json"),
            File("android/app/src/main/res/raw/soft_glass_preset.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("soft_glass_preset.json not found from ${File(".").absolutePath}")
        return file.readText(Charsets.UTF_8)
    }

    @Test
    fun resourcePresetValidatesWithoutDimensionsDefaultsOrForbiddenKeys() {
        val raw = loadRawPreset()
        assertFalse("Preset must not carry author metadata", raw.contains("\"author\""))
        assertFalse("Preset must not carry keep_island", raw.contains("keep_island"))
        assertFalse("Preset must not carry collapse cancel action", raw.contains("cancel_notification"))

        val validated = SoftGlassPreset.parseAndValidate(raw)
        assertTrue(validated.isNotEmpty())
        LOOK_VALUES.forEach { look ->
            assertFalse("Dimension ${look.key} must come from LOOK_VALUES.ios", validated.containsKey(look.key))
        }
        val bigMat = IslandMaterialConfig.decode(validated[KEY_MATERIAL_BIG] as String)
        assertEquals(IslandMaterialType.SoftGlass, bigMat.type)
        assertEquals(35, bigMat.blur)
        assertEquals("follow_status_bar", validated[KEY_TEXT_COLOR])
        assertEquals("follow_status_bar", validated[KEY_FOCUS_TEXT_COLOR])
        assertEquals("follow_status_bar", validated[KEY_ICON_COLOR])
        assertEquals("lively", validated[AnimKeys.TYPE])
        assertEquals(true, validated[AnimKeys.ENABLED])
    }

    @Test
    fun untrustedFieldsOutsideAllowedSectionsAreIgnored() {
        val poisoned = """
            {
              "author": "LAMINAR",
              "appearance_size": { "pref_island_height": 99.0, "pref_look_own_values": "{}" },
              "keep_island": { "pref_keep_island": true },
              "other": { "pref_big_island_collapse_action": "cancel_notification" },
              "appearance_background": {
                "pref_island_glass_hdr_highlight": true,
                "pref_island_blur_big_enabled": false,
                "pref_generic_whitelist": "com.evil.app"
              },
              "appearance_text": {
                "pref_island_text_color_mode": "follow_status_bar"
              }
            }
        """.trimIndent()
        val validated = SoftGlassPreset.parseAndValidate(poisoned)
        assertEquals(setOf(KEY_GLASS_HDR, KEY_TEXT_COLOR), validated.keys)
    }

    @Test
    fun os3WithBlurFallsBackToReadableGaussianAndDropsLivelyAnimations() {
        val validated = SoftGlassPreset.parseAndValidate(loadRawPreset())
        val os3Blur = SoftGlassPreset.effectiveValues(
            validated = validated,
            softGlassSupported = false,
            blurSupported = true,
            modernRuntime = false,
        )
        val mat = IslandMaterialConfig.decode(os3Blur[KEY_MATERIAL_BIG] as String)
        assertEquals(IslandMaterialType.Gaussian, mat.type)
        assertEquals(35, mat.blur)
        assertNull(os3Blur[KEY_GLASS_HDR])
        assertEquals("follow_status_bar", os3Blur[KEY_TEXT_COLOR])
        assertEquals("follow_status_bar", os3Blur[KEY_ICON_COLOR])
        assertNull(os3Blur[AnimKeys.TYPE])
        assertNull(os3Blur[AnimKeys.PARABOLIC])
        assertEquals(true, os3Blur[AnimKeys.ENABLED])
    }

    @Test
    fun os3WithoutBlurKeepsStockBlackBackgroundAndReadableDefaultTextColor() {
        val validated = SoftGlassPreset.parseAndValidate(loadRawPreset())
        val os3NoBlur = SoftGlassPreset.effectiveValues(
            validated = validated,
            softGlassSupported = false,
            blurSupported = false,
            modernRuntime = false,
        )
        assertNull(os3NoBlur[KEY_MATERIAL_BIG])
        assertNull(os3NoBlur[KEY_GLASS_HDR])
        assertNull(os3NoBlur[KEY_TEXT_COLOR])
        assertNull(os3NoBlur[KEY_FOCUS_TEXT_COLOR])
        assertNull(os3NoBlur[KEY_ICON_COLOR])
        assertNull(os3NoBlur[AnimKeys.TYPE])
        assertEquals(true, os3NoBlur[AnimKeys.ENABLED])
    }
}
