package io.github.leekin2.xhyperisland.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyIslandOptionsTest {
    @Test
    fun withoutSavedOptionsThePrivacyIslandAppearsOnItsOwn() {
        val options = PrivacyIslandOptions.decode("")

        assertEquals(PrivacyIslandOptions(), options)
        assertEquals(PrivacyIslandMode.INDEPENDENT, options.mode)
        assertFalse(options.needsKeepIsland(keepIslandEnabled = false))
    }

    @Test
    fun optionsSavedBeforeTheModeExistedStayAttached() {
        val options = PrivacyIslandOptions.decode("hidden|right|right|location,camera,microphone|left|keep")

        assertEquals(PrivacyIslandMode.ATTACHED, options.mode)
        assertTrue(options.needsKeepIsland(keepIslandEnabled = false))
        assertFalse(options.needsKeepIsland(keepIslandEnabled = true))
    }

    @Test
    fun shortTextsKeepAwayFromTheCamera() {
        val options = PrivacyIslandOptions()
        val gap = PrivacyIslandOptions.CAMERA_GAP

        assertEquals("Tinder$gap" to "${gap}定位", options.withCameraGap("Tinder" to "定位"))
        assertEquals("" to "${gap}Camera", options.withCameraGap("" to "Camera"))
    }

    @Test
    fun longAndRightToLeftTextsStayAsTheyAre() {
        val long = "A rather long app name" to ""
        val rtl = "الكاميرا" to "الموقع"

        assertEquals(long, PrivacyIslandOptions().withCameraGap(long))
        assertEquals(rtl, PrivacyIslandOptions().withCameraGap(rtl))
    }

    @Test
    fun onlyAnIconBesideATextIsReducedToOne() {
        val left = PrivacyIslandOptions(iconSide = PrivacyIslandSide.LEFT)

        assertTrue(left.iconSharesSideWithText("Microphone" to "App"))
        assertFalse(left.iconSharesSideWithText(" " to "App"))
        assertTrue(left.copy(iconSide = PrivacyIslandSide.RIGHT).iconSharesSideWithText("" to "App"))
        assertFalse(left.copy(iconSide = PrivacyIslandSide.HIDDEN).iconSharesSideWithText("Microphone" to "App"))
    }

    @Test
    fun previousIndependentSettingsKeepAutoYieldOff() {
        val saved = "hidden|right|left|camera|left|all|independent"
        val options = PrivacyIslandOptions.decode(saved)

        assertEquals(PrivacyIslandMode.INDEPENDENT, options.mode)
        assertEquals(PrivacyIslandSide.LEFT, options.dotSide)
        assertEquals(setOf(PrivacyPermission.CAMERA), options.permissions)
        assertEquals(PrivacyDotScope.ALL_ISLANDS, options.dotScope)
        assertEquals(PrivacyDotGeometry.DEFAULT, options.dotGeometry)
        assertFalse(options.autoYieldEnabled)
        assertEquals(saved, options.encode())
    }

    @Test
    fun switchingModesKeepsTheSettingButOnlyIndependentModeUsesIt() {
        val options = PrivacyIslandOptions(mode = PrivacyIslandMode.INDEPENDENT, autoYield = true)
        val attached = PrivacyIslandOptions.decode(options.copy(mode = PrivacyIslandMode.ATTACHED).encode())

        assertEquals(options, PrivacyIslandOptions.decode(options.encode()))
        assertTrue(options.autoYieldEnabled)
        assertTrue(attached.autoYield)
        assertFalse(attached.autoYieldEnabled)
        assertTrue(attached.copy(mode = PrivacyIslandMode.INDEPENDENT).autoYieldEnabled)
    }

    @Test
    fun signedOffsetsAndSizeRoundTripWithBothAutoYieldSettings() {
        val geometry = PrivacyDotGeometry(offsetXDp = -10, offsetYDp = 5, sizePercent = 30)
        for (autoYield in listOf(false, true)) {
            val options = PrivacyIslandOptions(
                mode = PrivacyIslandMode.INDEPENDENT,
                autoYield = autoYield,
                dotGeometry = geometry,
            )

            assertEquals(options, PrivacyIslandOptions.decode(options.encode()))
        }
    }

    @Test
    fun theDisplayTimeIsKeptWithAndWithoutTheOtherLateFields() {
        val moved = PrivacyDotGeometry(offsetXDp = 4, offsetYDp = -2, sizePercent = 120)
        for (autoYield in listOf(false, true)) for (geometry in listOf(PrivacyDotGeometry.DEFAULT, moved)) {
            val options = PrivacyIslandOptions(autoYield = autoYield, dotGeometry = geometry, displaySeconds = 7)

            assertEquals(options, PrivacyIslandOptions.decode(options.encode()))
        }
    }

    @Test
    fun optionsWithoutADisplayTimeStayAtThreeSecondsAndAreSavedAsBefore() {
        val saved = "hidden|right|left|camera|left|all|independent|true|4,-2,120"
        val options = PrivacyIslandOptions.decode(saved)

        assertEquals(3, options.displaySeconds)
        assertEquals(saved, options.encode())
    }

    @Test
    fun anUnreadableOrTooLongDisplayTimeStaysWithinTheSlider() {
        val saved = PrivacyIslandOptions(displaySeconds = 7).encode().substringBeforeLast('|')

        assertEquals(10, PrivacyIslandOptions.decode("$saved|600").displaySeconds)
        assertEquals(2, PrivacyIslandOptions.decode("$saved|0").displaySeconds)
        assertEquals(3, PrivacyIslandOptions.decode("$saved|true").displaySeconds)
        assertEquals(3, PrivacyIslandOptions.decode("$saved|5|x").displaySeconds)
    }

    @Test
    fun invalidOrOutOfRangeGeometryUsesDefaultsOrSliderLimits() {
        val saved = PrivacyIslandOptions(autoYield = true).encode()
        val options = PrivacyIslandOptions.decode("$saved|-30,9,160")

        assertEquals(PrivacyDotGeometry(offsetXDp = -10, offsetYDp = 6, sizePercent = 150), options.dotGeometry)
        assertEquals(PrivacyDotGeometry.DEFAULT, PrivacyIslandOptions.decode("$saved|,,").dotGeometry)
    }
}
