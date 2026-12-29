package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChargeModelAccessorsTest {
    data class Glow(val enable: Boolean)
    data class Model(val left: String?, val right: String?, val glowEffect: Glow?)

    /** HyperOS 3 for Android 15 */
    data class ModelWithoutGlow(val left: String?, val right: String?)

    @Test
    fun copiesTheModelWithGlow() {
        val model = Model("90 W", "%50", null)
        val accessors = ChargeModelAccessors.from(Model::class.java)
        assertEquals("90 W", accessors.getLeft.invoke(model))
        assertNotNull(accessors.getGlowEffect)
        val glow = accessors.createGlowEffect(true)
        assertEquals(Model("38 °C", "%50", Glow(true)), accessors.copy(model, "38 °C", "%50", glow))
        assertEquals(Glow(false), accessors.glowAccessors(Glow::class.java).copy.invoke(glow, false))
    }

    @Test
    fun copiesTheModelOfAndroid15() {
        val model = ModelWithoutGlow("90 W", "%50")
        val accessors = ChargeModelAccessors.from(ModelWithoutGlow::class.java)
        assertNull(accessors.getGlowEffect)
        assertEquals(ModelWithoutGlow("90 W", "4,1 V"), accessors.copy(model, "90 W", "4,1 V", null))
        assertNull(accessors.createGlowEffect(true))
    }
}
