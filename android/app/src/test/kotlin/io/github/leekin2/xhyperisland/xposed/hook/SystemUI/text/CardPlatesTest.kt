package io.github.leekin2.xhyperisland.xposed.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardPlatesTest {

    @Test
    fun whiteFollowsThePageOnSeeThroughAndLightButtons() {
        // No button at all, HyperOS' own light and dark button colors, and a white button.
        for (plate in listOf(0, 0x0F000000, 0x1EFFFFFF, 0xFFFFFFFF.toInt(), 0xFFE5E5EA.toInt())) {
            assertFalse(Integer.toHexString(plate), CardPlates.keepsWhite(plate))
        }
    }

    @Test
    fun whiteStaysOnColoredAndDarkButtons() {
        for (plate in listOf(0xFF34C759.toInt(), 0xFFFF3B30.toInt(), 0xFFFFCC00.toInt(), 0xFF5A595B.toInt(), 0xFF000000.toInt())) {
            assertTrue(Integer.toHexString(plate), CardPlates.keepsWhite(plate))
        }
    }

    @Test
    fun iconsTurnDarkInTheSameCasesAsTexts() {
        val expected = mapOf(
            TextColorPolicy.MODE_DEFAULT to listOf(false, false),
            TextColorPolicy.MODE_BLACK to listOf(true, true),
            TextColorPolicy.MODE_FOLLOW_STATUS_BAR to listOf(false, true),
            TextColorPolicy.MODE_INVERT_STATUS_BAR to listOf(true, false),
        )
        for ((mode, dark) in expected) {
            assertEquals(mode, dark, listOf(false, true).map { TextColorPolicy.wantsDark(mode, statusBarTintBlack = it) })
        }
    }
}
