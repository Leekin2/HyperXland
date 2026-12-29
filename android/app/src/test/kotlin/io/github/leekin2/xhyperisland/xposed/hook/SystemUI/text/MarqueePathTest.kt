package io.github.leekin2.xhyperisland.xposed.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class MarqueePathTest {
    private val veryWide = 1024 * 1024

    @Test
    fun aTitleAsWideAsItsTextStartsWhereHyperOsPutIt() {
        for (rightToLeft in listOf(false, true)) {
            assertEquals(0, scrollStart(rightToLeft, 900, 900, { fail(); 0f }, { fail(); 0f }))
        }
    }

    @Test
    fun aLineWiderThanItsViewStartsAtItsBeginning() {
        assertEquals(0, scrollStart(false, veryWide, 300, { 0f }, { 900f }))
        assertEquals(600, scrollStart(true, veryWide, 300, { 0f }, { 899.4f }))
        val left = veryWide - 900f
        assertEquals(veryWide - 900, scrollStart(false, veryWide, 300, { left }, { veryWide.toFloat() }))
        assertEquals(veryWide - 300, scrollStart(true, veryWide, 300, { left }, { veryWide.toFloat() }))
    }

    @Test
    fun arabicMovesTheOtherWay() {
        assertEquals(120, scrollPosition(start = 0, passed = 120.8f, rightToLeft = false))
        assertEquals(-120, scrollPosition(start = 0, passed = 120.8f, rightToLeft = true))
        assertEquals(480, scrollPosition(start = 600, passed = 120.8f, rightToLeft = true))
        assertEquals(600, scrollPosition(start = 600, passed = 0f, rightToLeft = true))
    }
}
