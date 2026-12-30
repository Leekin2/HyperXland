package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IslandWidthClampTest {

    @Test
    fun clampsTabletMinWidthToMaxPadWidth() {
        assertEquals(600f, BigIslandMinWidthHook.clampPadMinWidthPx(900f, 600f), 0.001f)
        assertEquals(420f, BigIslandMinWidthHook.clampPadMinWidthPx(420f, 600f), 0.001f)
        assertEquals(420f, BigIslandMinWidthHook.clampPadMinWidthPx(420f, null), 0.001f)
        assertEquals(420f, BigIslandMinWidthHook.clampPadMinWidthPx(420f, 0f), 0.001f)
    }

    @Test
    fun clampsTabletMaxWidthToScreenAndMinWidth() {
        assertEquals(1200f, BigIslandMinWidthHook.clampPadMaxWidthPx(1800f, 400f, 1200f), 0.001f)
        assertEquals(500f, BigIslandMinWidthHook.clampPadMaxWidthPx(300f, 500f, 1200f), 0.001f)
        assertEquals(800f, BigIslandMinWidthHook.clampPadMaxWidthPx(800f, 400f, 1200f), 0.001f)
    }

    @Test
    fun widthSnapshotTracksAllFourWidthPreferences() {
        val base = mapOf(
            "pref_big_island_min_width" to 120,
            "pref_big_island_max_width" to 320,
            "pref_small_island_width" to 34,
            "pref_small_island_horizontal_offset" to 0,
        )
        val initial = BigIslandMinWidthHook.readWidthSnapshot { key, def -> base[key] ?: def }
        assertEquals(initial, BigIslandMinWidthHook.readWidthSnapshot { key, def -> base[key] ?: def })
        listOf(
            "pref_big_island_min_width" to 140,
            "pref_big_island_max_width" to 360,
            "pref_small_island_width" to 40,
            "pref_small_island_horizontal_offset" to 6,
        ).forEach { (key, value) ->
            val updated = base + (key to value)
            assertNotEquals(initial, BigIslandMinWidthHook.readWidthSnapshot { k, def -> updated[k] ?: def })
        }
    }

    @Test
    fun `content follows the island when a small one joins`() {
        // Measured on a phone: a 493 px island moves from the screen's middle to x = 433.
        assertEquals(-40.5f, BigIslandMinWidthHook.contentShiftWithSmall(473, 493, 433, 493, 1440)!!, 0.51f)
        // Mirrored layout, and nothing to move.
        assertEquals(41f, BigIslandMinWidthHook.contentShiftWithSmall(474, 492, 515, 492, 1440)!!, 0f)
        assertEquals(0f, BigIslandMinWidthHook.contentShiftWithSmall(474, 492, 474, 492, 1440)!!, 0f)
        // A tablet's island is not in the middle.
        assertNull(BigIslandMinWidthHook.contentShiftWithSmall(100, 492, 60, 492, 2136))
    }
}
