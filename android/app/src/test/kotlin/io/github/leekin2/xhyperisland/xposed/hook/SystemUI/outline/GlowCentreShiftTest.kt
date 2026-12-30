package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline

import org.junit.Assert.assertEquals
import org.junit.Test

class GlowCentreShiftTest {
    /** Same formula as the system: translation = centre - width / 2 (view starts at 0). */
    private fun centre(translation: Float, width: Int) = translation + width / 2f

    @Test
    fun ringStaysCentredWhenTheViewShrinksOrGrowsAfterPlacement() {
        for ((before, after) in listOf(900 to 872, 700 to 900, 0 to 640)) {
            val placed = 500f - before / 2f
            val moved = placed + glowCentreShift(0, before, 0, after)
            assertEquals(500f, centre(moved, after), 0f)
        }
    }

    @Test
    fun unchangedLayoutDoesNotMoveTheRing() {
        assertEquals(0f, glowCentreShift(0, 700, 0, 700), 0f)
    }
}
