package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarIconLookTest {
    @Test
    fun outOfRangeValuesAreClamped() {
        assertEquals(StatusBarIconLook(80, -6, -8), StatusBarIconLook.of(0, -99, -99))
        assertEquals(StatusBarIconLook(120, 6, 16), StatusBarIconLook.of(500, 99, 99))
    }

    @Test
    fun onlyUntouchedValuesAreDefault() {
        assertTrue(StatusBarIconLook.of(100, 0, 0).isDefault)
        assertFalse(StatusBarIconLook.of(95, 0, 0).isDefault)
        assertFalse(StatusBarIconLook.of(100, 1, 0).isDefault)
        assertFalse(StatusBarIconLook.of(100, 0, -1).isDefault)
    }
}
