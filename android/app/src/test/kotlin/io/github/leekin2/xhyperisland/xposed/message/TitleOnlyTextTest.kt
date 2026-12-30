package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleOnlyTextTest {
    private fun resolve(title: String, body: String, label: String? = "Shop") =
        TitleOnlyText.resolve(title, body) { label }

    @Test
    fun appNameTakesTheLeftSideWhenThereIsNoText() {
        assertEquals("Shop" to "50% off today", resolve("50% off today", ""))
        assertEquals("Shop" to "50% off today", resolve("50% off today", " 50% off today "))
    }

    @Test
    fun everythingElseStaysAsItIs() {
        assertEquals("Ada" to "Hello", resolve("Ada", "Hello"))
        assertEquals("Shop" to "", resolve("Shop", ""))
        assertEquals("Sale" to "", resolve("Sale", "", label = null))
        assertEquals("" to "", resolve("", ""))
    }
}
