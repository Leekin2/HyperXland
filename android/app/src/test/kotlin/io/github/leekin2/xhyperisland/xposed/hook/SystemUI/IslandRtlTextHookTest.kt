package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IslandRtlTextHookTest {

    private val arabicLong = "مرحبا كيف حالك اليوم؟"

    @Test
    fun fixesAllFourSideBySystemDirectionCombinationsForOverflowingRtl() {
        val scale = 0.79f
        val measured = 500
        val available = 350
        val overflow = measured * scale - available // 395 - 350 = 45f

        // 1. Right side + LTR system: system passes +overflow -> adjusted = 0f
        assertEquals(
            0f,
            IslandRtlTextHook.computeRtlTranslationX(arabicLong, scale, overflow, measured, available)!!,
            0.001f,
        )
        // 2. Right side + RTL system: system passes 0f -> adjusted = -overflow
        assertEquals(
            -overflow,
            IslandRtlTextHook.computeRtlTranslationX(arabicLong, scale, 0f, measured, available)!!,
            0.001f,
        )
        // 3. Left side + LTR system: system passes 0f -> adjusted = -overflow
        assertEquals(
            -overflow,
            IslandRtlTextHook.computeRtlTranslationX(arabicLong, scale, 0f, measured, available)!!,
            0.001f,
        )
        // 4. Left side + RTL system: system passes +overflow -> adjusted = 0f
        assertEquals(
            0f,
            IslandRtlTextHook.computeRtlTranslationX(arabicLong, scale, overflow, measured, available)!!,
            0.001f,
        )
    }

    @Test
    fun leavesShortRtlLtrAndLtrLeadingMixedUnchanged() {
        // Short Arabic (no overflow)
        assertNull(
            IslandRtlTextHook.computeRtlTranslationX("عمر", 0.79f, 0f, 120, 350),
        )
        // Unscaled Arabic (scale == 1f)
        assertNull(
            IslandRtlTextHook.computeRtlTranslationX(arabicLong, 1.0f, 0f, 500, 350),
        )
        // Long Turkish
        assertNull(
            IslandRtlTextHook.computeRtlTranslationX("Bugün hava çok güzel görünüyor", 0.79f, 45f, 500, 350),
        )
        // Mixed LTR-leading ("Hello مرحبا")
        assertNull(
            IslandRtlTextHook.computeRtlTranslationX("Hello مرحبا بالعالم", 0.79f, 45f, 500, 350),
        )
    }

    @Test
    fun fixesRtlLeadingMixedHebrewAndPersian() {
        // Mixed RTL-leading ("مرحبا Hello")
        assertEquals(
            0f,
            IslandRtlTextHook.computeRtlTranslationX("مرحبا Hello world", 0.79f, 45f, 500, 350)!!,
            0.001f,
        )
        // Hebrew
        assertEquals(
            -45f,
            IslandRtlTextHook.computeRtlTranslationX("שלום מה שלומך היום", 0.79f, 0f, 500, 350)!!,
            0.001f,
        )
        // Persian with leading digits/punctuation (neutral chars skipped)
        assertEquals(
            0f,
            IslandRtlTextHook.computeRtlTranslationX("123: سلام حالت چطوره", 0.79f, 45f, 500, 350)!!,
            0.001f,
        )
    }
}
