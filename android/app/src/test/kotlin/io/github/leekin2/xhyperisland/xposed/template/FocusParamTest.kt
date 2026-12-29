package io.github.leekin2.xhyperisland.xposed.template

import io.github.leekin2.xhyperisland.xposed.renderer.alignWithPhone
import io.github.leekin2.xhyperisland.xposed.renderer.islandColor
import io.github.leekin2.xhyperisland.xposed.renderer.islandProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusParamTest {

    @Test
    fun acceptsValidSixAndEightDigitHexColors() {
        assertEquals("#1A2B3C", islandColor("#1A2B3C"))
        assertEquals("#1a2b3c", islandColor("  #1a2b3c  "))
        assertEquals("#1A2B3C", islandColor("1A2B3C"))
        assertEquals("#80FFAA00", islandColor("#80FFAA00"))
        assertEquals("#80ffaa00", islandColor(" 80ffaa00 "))
    }

    @Test
    fun rejectsInvalidColors() {
        assertNull(islandColor(null))
        assertNull(islandColor(""))
        assertNull(islandColor("   "))
        assertNull(islandColor("#fff"))
        assertNull(islandColor("red"))
        assertNull(islandColor("#12345G"))
        assertNull(islandColor("##1A2B3C"))
        assertNull(islandColor("#1234567"))
        assertNull(islandColor("#123456789"))
    }

    @Test
    fun clampsProgressToZeroThroughHundred() {
        assertEquals(0, islandProgress(-5))
        assertEquals(0, islandProgress(0))
        assertEquals(42, islandProgress(42))
        assertEquals(100, islandProgress(100))
        assertEquals(100, islandProgress(250))
    }

    @Test
    fun `a line in the other script stays on the phone's side`() {
        assertEquals("\u200E\u2068محمد علي\u2069", alignWithPhone("محمد علي", phoneIsRtl = false))
        assertEquals("\u200E\u2068📷 صورة\u2069", alignWithPhone("📷 صورة", phoneIsRtl = false))
        assertEquals("\u200F\u2068Google Play\u2069", alignWithPhone("Google Play", phoneIsRtl = true))
    }

    @Test
    fun `text in the phone's own script and text without letters are left alone`() {
        listOf("Deniz", "Günaydın محمد", "12:45", "%50", "👍", "").forEach {
            assertEquals(it, alignWithPhone(it, phoneIsRtl = false))
        }
        listOf("محمد Ali", "12:45", "").forEach {
            assertEquals(it, alignWithPhone(it, phoneIsRtl = true))
        }
    }

    @Test
    fun `every line is aligned on its own and only once`() {
        val once = alignWithPhone("Selam\nمرحبا", phoneIsRtl = false)
        assertEquals("Selam\n\u200E\u2068مرحبا\u2069", once)
        assertEquals(once, alignWithPhone(once, phoneIsRtl = false))
    }
}
