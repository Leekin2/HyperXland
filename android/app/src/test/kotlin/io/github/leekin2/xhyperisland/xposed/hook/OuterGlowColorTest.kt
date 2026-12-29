package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline.DEFAULT_GLOW_COLOR
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline.outerGlowColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OuterGlowColorTest {
    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()

    @Test
    fun chosenColorAlwaysWins() {
        assertEquals(red, outerGlowColor(red, singleColor = true, baseColor = green))
        assertEquals(red, outerGlowColor(red, singleColor = false, baseColor = green))
    }

    @Test
    fun singleColorWithoutAChoiceUsesTheBaseColor() {
        assertEquals(green, outerGlowColor(null, singleColor = true, baseColor = green))
        assertEquals(DEFAULT_GLOW_COLOR, outerGlowColor(null, singleColor = true, baseColor = null))
    }

    @Test
    fun systemColorsStayWhenSingleColorIsOff() {
        assertNull(outerGlowColor(null, singleColor = false, baseColor = null))
        assertNull(outerGlowColor(null, singleColor = false, baseColor = green))
    }
}
