package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.ExpandedCollapsePreferences as AnimKeys
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandLookTest {
    private val standard = LOOK_VALUES.map { it.standard }
    private val ios = LOOK_VALUES.map { it.ios }
    private val defaultPreset = SoftGlassPreset.PRESET_DEFAULTS
    private val softGlassTarget = mapOf<String, Any>(
        KEY_MATERIAL_BIG to """{"type":"soft_glass","blur":35,"softSchema":3}""",
        KEY_GLASS_HDR to true,
        KEY_TEXT_COLOR to "follow_status_bar",
        KEY_FOCUS_TEXT_COLOR to "follow_status_bar",
        KEY_ICON_COLOR to "follow_status_bar",
        AnimKeys.TYPE to "lively",
        AnimKeys.ENABLED to true,
    )

    @Test
    fun namesTheLookThatTheSettingsMake() {
        assertEquals(IslandLook.HYPEROS, lookOf(standard))
        assertEquals(IslandLook.IOS, lookOf(ios))
        assertEquals(IslandLook.OWN, lookOf(listOf<Any>(38.0) + ios.drop(1)))
    }

    @Test
    fun softGlassIsDistinctFromPlainIosAndPlainHyperOs() {
        val activeSoftGlass = SoftGlassPreset.PRESET_DEFAULTS + softGlassTarget
        assertEquals(IslandLook.HYPEROS, lookOf(standard, defaultPreset, softGlassTarget))
        assertEquals(IslandLook.IOS, lookOf(ios, defaultPreset, softGlassTarget))
        assertEquals(IslandLook.SOFT_GLASS, lookOf(ios, activeSoftGlass, softGlassTarget))
        assertEquals(IslandLook.OWN, lookOf(standard, activeSoftGlass, softGlassTarget))
    }

    @Test
    fun legacyV1OwnLookJsonContinuesToDecode() {
        val own = listOf<Any>(33.5) + ios.drop(1).dropLast(1) + 12.0
        val ownPreset = defaultPreset + mapOf(KEY_TEXT_COLOR to "black")
        val encoded = encodeLook(own, ownPreset)
        assertEquals(own, decodeLook(encoded))
        val decoded = decodeOwnLook(encoded)!!
        assertNull(decoded.exactSnapshot)
        assertEquals(own, decoded.dimensions)
        assertEquals("black", decoded.preset[KEY_TEXT_COLOR])
        assertEquals(IslandLook.OWN, lookOf(decoded.dimensions, decoded.preset, softGlassTarget))
        assertEquals(standard, decodeLook("{}"))
        assertNull(decodeLook(""))
    }

    @Test
    fun ownLookSnapshotCoversEveryKeyTouchedByReadyLooksAndPreservesAbsence() {
        val rawFile = listOf(
            File("src/main/res/raw/soft_glass_preset.json"),
            File("app/src/main/res/raw/soft_glass_preset.json"),
            File("android/app/src/main/res/raw/soft_glass_preset.json"),
        ).first { it.isFile }
        val validatedSoftGlass = SoftGlassPreset.parseAndValidate(rawFile.readText(Charsets.UTF_8))

        // Collect every key touched by SoftGlass, iOS, and HyperOS presets.
        val allTouchedKeys = LinkedHashSet<String>()
        LOOK_VALUES.forEach { allTouchedKeys += it.key }
        allTouchedKeys += validatedSoftGlass.keys
        allTouchedKeys += SoftGlassPreset.PRESET_DEFAULTS.keys
        allTouchedKeys += SoftGlassPreset.CLEAR_ON_RESET_KEYS
        allTouchedKeys += SoftGlassPreset.BACKGROUND_IMAGE_KEYS
        listOf("big", "small", "expand").forEach { state ->
            allTouchedKeys += "pref_island_blur_${state}_enabled"
            allTouchedKeys += "pref_island_blur_${state}_radius"
            allTouchedKeys += "pref_island_blur_${state}_color"
            allTouchedKeys += "pref_island_glass_${state}_enabled"
            allTouchedKeys += "pref_island_refraction_${state}_enabled"
        }

        val missing = allTouchedKeys - OWN_LOOK_KEY_TYPES.keys
        assertTrue("OWN_LOOK_KEY_TYPES is missing keys touched by ready looks: $missing", missing.isEmpty())

        // Simulate a user with custom background image, separate small material, custom blur,
        // and intentionally absent keys (e.g. KEY_GLASS_HDR, KEY_TEXT_COLOR).
        val backingStore = linkedMapOf<String, Any>(
            KEY_ISLAND_HEIGHT to 35.5,
            KEY_BG_BIG to "/data/user/0/custom_bg.png",
            KEY_MATERIAL_SMALL_FOLLOW to false,
            KEY_MATERIAL_SMALL to """{"type":"gaussian","blur":42}""",
            KEY_BLUR_EXPAND to true,
            "pref_island_blur_expand_radius" to 64L,
            "pref_island_blur_expand_color" to "#221100",
        )
        val snapshot = captureExactOwnLook(
            containsKey = { it in backingStore },
            readValue = { key, _ -> backingStore[key]!! },
        )
        val encoded = encodeExactOwnLook(snapshot)
        val decoded = decodeOwnLook(encoded)
        assertNotNull(decoded?.exactSnapshot)

        // Simulate switching to SoftGlass which overwrites/removes keys.
        backingStore.clear()
        backingStore[KEY_ISLAND_HEIGHT] = 37.0
        backingStore[KEY_GLASS_HDR] = true
        backingStore[KEY_TEXT_COLOR] = "follow_status_bar"
        backingStore[KEY_MATERIAL_BIG] = """{"type":"soft_glass","blur":35}"""

        // Restore "My look" and verify exact keys + values + absence.
        restoreExactOwnLook(
            snapshot = decoded!!.exactSnapshot!!,
            removeKey = { backingStore.remove(it) },
            writeValue = { key, value -> backingStore[key] = value },
        )

        assertEquals(35.5, backingStore[KEY_ISLAND_HEIGHT])
        assertEquals("/data/user/0/custom_bg.png", backingStore[KEY_BG_BIG])
        assertEquals(false, backingStore[KEY_MATERIAL_SMALL_FOLLOW])
        assertEquals("""{"type":"gaussian","blur":42}""", backingStore[KEY_MATERIAL_SMALL])
        assertEquals(true, backingStore[KEY_BLUR_EXPAND])
        assertEquals(64L, backingStore["pref_island_blur_expand_radius"])
        assertEquals("#221100", backingStore["pref_island_blur_expand_color"])
        assertFalse("Absent key must be removed on restore", backingStore.containsKey(KEY_GLASS_HDR))
        assertFalse("Absent key must be removed on restore", backingStore.containsKey(KEY_TEXT_COLOR))
        assertFalse("Absent key must be removed on restore", backingStore.containsKey(KEY_MATERIAL_BIG))
    }

    @Test
    fun everyValueHasTheTypeItsSettingIsStoredWith() {
        LOOK_VALUES.forEach { value ->
            assertEquals(value.key, value.standard::class, value.ios::class)
            if (value.standard is Number) {
                assertEquals(value.key, value.standard is Double, ConfigStorageSchema.isDouble(value.key, 1L))
            }
        }
        assertEquals(LOOK_VALUES.size, LOOK_VALUES.map { it.key }.toSet().size)
    }
}
