package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IslandLookTest {
    private val standard = LOOK_VALUES.map { it.standard }
    private val ios = LOOK_VALUES.map { it.ios }

    @Test
    fun namesTheLookThatTheSettingsMake() {
        assertEquals(IslandLook.HYPEROS, lookOf(standard))
        assertEquals(IslandLook.IOS, lookOf(ios))
        assertEquals(IslandLook.OWN, lookOf(listOf<Any>(38.0) + ios.drop(1)))
    }

    @Test
    fun ownValuesSurviveTryingAnotherLook() {
        val own = listOf<Any>(33.5) + ios.drop(1).dropLast(1) + 12.0
        assertEquals(own, decodeLook(encodeLook(own)))
        assertEquals(IslandLook.OWN, lookOf(decodeLook(encodeLook(own))!!))
        assertEquals(standard, decodeLook("{}"))
        assertNull(decodeLook(""))
    }

    @Test
    fun everyValueHasTheTypeItsSettingIsStoredWith() {
        LOOK_VALUES.forEach { value ->
            assertEquals(value.key, value.standard::class, value.ios::class)
            if (value.standard is Number) {
                assertEquals(value.key, value.standard is Double, ConfigStorageSchema.isDouble(value.key, 1L))
            }
        }
        assertEquals(LOOK_VALUES.size, LOOK_VALUES.map { it.key }.toSet().size)
    }
}
