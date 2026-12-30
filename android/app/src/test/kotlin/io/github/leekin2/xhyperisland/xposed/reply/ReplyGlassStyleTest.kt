package io.github.leekin2.xhyperisland.xposed.reply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyGlassStyleTest {

    private val blurCapableEnv = ReplyGlassStyle.Environment(
        apiLevel = 35,
        crossWindowBlurEnabled = true,
        powerSaveMode = false,
        reduceTransparency = false,
    )

    @Test
    fun defaultMaterialKeepsBitIdenticalSolidBlack() {
        val style = ReplyGlassStyle.resolve(ReplyGlassStyle.ExpandMaterialSnapshot(), blurCapableEnv)
        assertEquals(ReplyGlassStyle.Mode.SOLID_BLACK, style.mode)
        assertEquals(0, style.blurRadiusPx)
        assertEquals(ReplyGlassStyle.SOLID_CARD_BG, style.cardBgArgb)
        assertEquals(ReplyGlassStyle.SOLID_INPUT_BG, style.inputBgArgb)
    }

    @Test
    fun customExpandedGlassModesEnableWindowBlurAndFollowBig() {
        val bigGlass = """{"type":"soft_glass","blur":60,"blendColor":"#FFFFFF","darker":20}"""
        val defaultJson = """{"type":"default"}"""

        val followBig = ReplyGlassStyle.readSnapshot(
            contains = { it == "pref_island_material_big_config" },
            getString = { if (it == "pref_island_material_big_config") bigGlass else "" },
            getBoolean = { key, def -> if (key == "pref_island_material_expand_follow_big") true else def },
            getInt = { _, def -> def },
        )
        val styleFollow = ReplyGlassStyle.resolve(followBig, blurCapableEnv)
        assertEquals(ReplyGlassStyle.Mode.WINDOW_BLUR, styleFollow.mode)
        assertTrue(styleFollow.blurRadiusPx in 24..56)

        // When expand does NOT follow big and expand is default -> solid black stays untouched.
        val separateDefault = ReplyGlassStyle.readSnapshot(
            contains = { it == "pref_island_material_big_config" || it == "pref_island_material_expand_config" },
            getString = { key -> if (key == "pref_island_material_big_config") bigGlass else defaultJson },
            getBoolean = { key, def -> if (key == "pref_island_material_expand_follow_big") false else def },
            getInt = { _, def -> def },
        )
        assertEquals(ReplyGlassStyle.Mode.SOLID_BLACK, ReplyGlassStyle.resolve(separateDefault, blurCapableEnv).mode)

        // Legacy blur expand setting also resolves to glass.
        val legacyBlur = ReplyGlassStyle.readSnapshot(
            contains = { false },
            getString = { "#20FFFFFF" },
            getBoolean = { key, def -> if (key == "pref_island_blur_expand_enabled") true else def },
            getInt = { _, def -> def },
        )
        assertEquals(ReplyGlassStyle.Mode.WINDOW_BLUR, ReplyGlassStyle.resolve(legacyBlur, blurCapableEnv).mode)
    }

    @Test
    fun powerSaverToggleTransitionsLiveBetweenFallbackAndWindowBlurUsingSourceSnapshot() {
        // O-9: Box opened while Power Saver is active gets FALLBACK_TRANSLUCENT, yet keeps
        // sourceSnapshot so turning Power Saver off restores WINDOW_BLUR live.
        val glass = ReplyGlassStyle.ExpandMaterialSnapshot(type = "soft_glass", blurPercent = 65)
        val whileSaving = ReplyGlassStyle.resolve(glass, blurCapableEnv.copy(powerSaveMode = true))
        assertEquals(ReplyGlassStyle.Mode.FALLBACK_TRANSLUCENT, whileSaving.mode)
        assertEquals(0, whileSaving.blurRadiusPx)
        assertTrue(whileSaving.sourceSnapshot.isCustomGlass)

        val afterSavingOff = ReplyGlassStyle.resolve(whileSaving.sourceSnapshot, blurCapableEnv.copy(powerSaveMode = false))
        assertEquals(ReplyGlassStyle.Mode.WINDOW_BLUR, afterSavingOff.mode)
        assertTrue(afterSavingOff.blurRadiusPx in 24..56)

        val backToSavingOn = ReplyGlassStyle.resolve(afterSavingOff.sourceSnapshot, blurCapableEnv.copy(powerSaveMode = true))
        assertEquals(ReplyGlassStyle.Mode.FALLBACK_TRANSLUCENT, backToSavingOn.mode)
        assertEquals(0, backToSavingOn.blurRadiusPx)
    }

    @Test
    fun unsupportedBlurPowerSaverAndReduceTransparencyFallBackSafely() {
        val glass = ReplyGlassStyle.ExpandMaterialSnapshot(type = "liquid_glass", blurPercent = 80)

        val cases = listOf(
            blurCapableEnv.copy(apiLevel = 30),
            blurCapableEnv.copy(crossWindowBlurEnabled = false),
            blurCapableEnv.copy(powerSaveMode = true),
            blurCapableEnv.copy(reduceTransparency = true),
        )
        for (env in cases) {
            val style = ReplyGlassStyle.resolve(glass, env)
            assertEquals("Expected fallback for $env", ReplyGlassStyle.Mode.FALLBACK_TRANSLUCENT, style.mode)
            assertEquals(0, style.blurRadiusPx)
            assertTrue("Fallback card alpha must be >= 0xEB", (style.cardBgArgb ushr 24) >= 0xEB)
        }
    }

    @Test
    fun allGlassAndFallbackStylesMeetWcagContrastOverWhiteAndBlackBackgrounds() {
        val snapshots = listOf(
            ReplyGlassStyle.ExpandMaterialSnapshot(type = "soft_glass", blurPercent = 35, blendRgb = 0xFFFFFF, darkerPercent = 0),
            ReplyGlassStyle.ExpandMaterialSnapshot(type = "liquid_glass", blurPercent = 80, blendRgb = 0xD0E8FF, darkerPercent = 14),
            ReplyGlassStyle.ExpandMaterialSnapshot(type = "highlight_glass", blurPercent = 65, blendRgb = 0xFFE0B2, darkerPercent = 10),
            ReplyGlassStyle.ExpandMaterialSnapshot(type = "gaussian", blurPercent = 90, blendRgb = 0xFFFFFF, darkerPercent = 0),
        )
        val envs = listOf(
            blurCapableEnv,
            blurCapableEnv.copy(crossWindowBlurEnabled = false),
            blurCapableEnv.copy(powerSaveMode = true),
        )
        val backdrops = intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt())

        for (snap in snapshots) {
            for (env in envs) {
                val style = ReplyGlassStyle.resolve(snap, env)
                for (backdrop in backdrops) {
                    val cardSurf = ReplyGlassStyle.compositeOver(style.cardBgArgb, backdrop)
                    val inputSurf = ReplyGlassStyle.compositeOver(style.inputBgArgb, cardSurf)
                    val chipSurf = ReplyGlassStyle.compositeOver(style.chipBgArgb, cardSurf)

                    val titleRatio = ReplyGlassStyle.contrastRatio(ReplyGlassStyle.compositeOver(style.titleColor, cardSurf), cardSurf)
                    val msgRatio = ReplyGlassStyle.contrastRatio(ReplyGlassStyle.compositeOver(style.messageColor, cardSurf), cardSurf)
                    val inputRatio = ReplyGlassStyle.contrastRatio(ReplyGlassStyle.compositeOver(style.inputTextColor, inputSurf), inputSurf)
                    val chipRatio = ReplyGlassStyle.contrastRatio(ReplyGlassStyle.compositeOver(style.chipTextColor, chipSurf), chipSurf)
                    val sendRatio = ReplyGlassStyle.contrastRatio(0xFFFFFFFF.toInt(), style.sendActiveBg)

                    assertTrue("Title contrast $titleRatio < 4.5 ($snap, $env)", titleRatio >= 4.5)
                    assertTrue("Message contrast $msgRatio < 4.5 ($snap, $env)", msgRatio >= 4.5)
                    assertTrue("Input contrast $inputRatio < 4.5 ($snap, $env)", inputRatio >= 4.5)
                    assertTrue("Chip contrast $chipRatio < 4.5 ($snap, $env)", chipRatio >= 4.5)
                    assertTrue("Send button contrast $sendRatio < 4.5 ($snap, $env)", sendRatio >= 4.5)
                }
            }
        }
    }
}
