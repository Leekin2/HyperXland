package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.SoftGlass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class SoftGlassShaderParamsTest {
    private fun defaultConfig(
        softLight: Double = 0.0,
        saturation: Double = 0.0,
        brightness: Double = 0.0,
        darker: Double = 0.0,
        transparency: Double = 0.0,
        burn: Double = 0.0,
        refraction: Double = 0.0,
        edgeThickness: Double = 0.0,
        shapeEdgeWidth: Double = 0.0,
        shapeEdgePower: Double = 0.0,
        reflectionLighten: Double = 0.0,
        reflection: Double = 0.0,
        directionalLightIntensity: Double = 0.0,
        backgroundSaturation: Double = 0.0,
        backgroundBrightness: Double = 0.0,
        tintColor: Int = 0,
        highlight: Boolean = true,
    ) = SoftGlassConfig(
        blurRadius = 50,
        softLight = softLight,
        saturation = saturation,
        brightness = brightness,
        darker = darker,
        transparency = transparency,
        burn = burn,
        refraction = refraction,
        edgeThickness = edgeThickness,
        shapeEdgeWidth = shapeEdgeWidth,
        shapeEdgePower = shapeEdgePower,
        reflectionLighten = reflectionLighten,
        reflection = reflection,
        directionalLightIntensity = directionalLightIntensity,
        backgroundSaturation = backgroundSaturation,
        backgroundBrightness = backgroundBrightness,
        tintColor = tintColor,
        highlight = highlight,
        syncHyperLight = false,
    )

    @Test
    fun customizeParamsScalesChannelsAndClearsInnerWhiteLayers() {
        val base = FloatArray(42).apply {
            this[4] = 0.2f
            this[5] = 1.0f
            this[6] = 0.5f
            this[7] = 0.4f
            this[15] = 0.25f
            this[16] = 0.35f
            this[19] = 40f
            this[20] = 2f
            this[21] = 10f
            this[23] = 1.2f
            this[24] = 1.0f
            this[28] = 1.4f
            this[32] = 4f
            this[33] = 2f
            this[34] = 0f
            this[35] = 0f
        }
        val config = defaultConfig(
            softLight = 5.0,
            saturation = 20.0,
            brightness = 10.0,
            darker = -25.0,
            shapeEdgeWidth = 50.0,
            shapeEdgePower = 25.0,
            edgeThickness = 10.0,
            reflectionLighten = 5.0,
            reflection = 20.0,
            directionalLightIntensity = 50.0,
            refraction = -50.0,
            backgroundSaturation = 50.0,
            backgroundBrightness = 0.5,
            burn = 0.3,
            highlight = true,
            tintColor = 0x80FF8040.toInt(),
            transparency = 20.0,
        )

        val out = customizeParams(base, config, sceneReflectionLighten = null)

        assertNotSame(base, out)
        assertEquals(0.3f, out[4], TOLERANCE)
        assertEquals(1.2f, out[5], TOLERANCE)
        assertEquals(0.55f, out[6], TOLERANCE)
        assertEquals(0.3f, out[7], TOLERANCE)
        assertEquals(0f, out[15], TOLERANCE)
        assertEquals(0f, out[16], TOLERANCE)
        assertEquals(60f, out[19], TOLERANCE)
        assertEquals(2.5f, out[20], TOLERANCE)
        assertEquals(11f, out[21], TOLERANCE)
        assertEquals(1.8f, out[23], TOLERANCE)
        assertEquals(1.2f, out[24], TOLERANCE)
        assertEquals(2.1f, out[28], TOLERANCE)
        assertEquals(2f, out[32], TOLERANCE)
        assertEquals(3f, out[33], TOLERANCE)
        assertEquals(0.5f, out[34], TOLERANCE)
        assertEquals(0.3f, out[35], TOLERANCE)
        assertEquals(1f, out[11], TOLERANCE)
        assertEquals(128f / 255f, out[12], TOLERANCE)
        assertEquals(64f / 255f, out[13], TOLERANCE)
        assertEquals((128f / 255f) * 1.2f, out[14], TOLERANCE)
    }

    @Test
    fun sceneReflectionOverrideAndDisabledHighlightOverrideShaderChannels() {
        val base = FloatArray(42).apply {
            this[23] = 2.0f
            this[24] = 1.5f
            this[28] = 1.8f
        }
        val config = defaultConfig(
            reflectionLighten = 5.0,
            highlight = false,
            tintColor = 0x00112233,
        )

        val out = customizeParams(base, config, sceneReflectionLighten = -10.0)

        assertEquals(0f, out[23], TOLERANCE)
        assertEquals(0f, out[24], TOLERANCE)
        assertEquals(0f, out[28], TOLERANCE)
        for (channel in 11..14) {
            assertEquals(0f, out[channel], TOLERANCE)
        }
    }

    @Test
    fun applyHighlightSettingLeavesChannelsAloneWhenEnabled() {
        val params = FloatArray(42).apply {
            this[24] = 1.1f
            this[28] = 2.2f
        }
        applyHighlightSetting(params, defaultConfig(highlight = true))
        assertEquals(1.1f, params[24], TOLERANCE)
        assertEquals(2.2f, params[28], TOLERANCE)

        applyHighlightSetting(params, defaultConfig(highlight = false))
        assertEquals(0f, params[24], TOLERANCE)
        assertEquals(0f, params[28], TOLERANCE)
    }

    private companion object {
        const val TOLERANCE = 0.0001f
    }
}
