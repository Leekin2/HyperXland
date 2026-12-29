package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.LiqudGlass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidGlassCaptureGateTest {

    @Test
    fun hiddenViewRecyclesFrameAndPausesCapture() {
        var recycled = 0
        var hidden = 0
        val deliver = shouldDeliverCapturedFrame(
            canCapture = false,
            hasShader = true,
            onRecycle = { recycled++ },
            onHidden = { hidden++ },
        )
        assertFalse(deliver)
        assertEquals(1, recycled)
        assertEquals(1, hidden)
    }

    @Test
    fun missingShaderRecyclesFrameWithoutDelivering() {
        var recycled = 0
        var hidden = 0
        val deliver = shouldDeliverCapturedFrame(
            canCapture = true,
            hasShader = false,
            onRecycle = { recycled++ },
            onHidden = { hidden++ },
        )
        assertFalse(deliver)
        assertEquals(1, recycled)
        assertEquals(0, hidden)
    }

    @Test
    fun visibleViewWithShaderDeliversFrame() {
        var recycled = 0
        var hidden = 0
        val deliver = shouldDeliverCapturedFrame(
            canCapture = true,
            hasShader = true,
            onRecycle = { recycled++ },
            onHidden = { hidden++ },
        )
        assertTrue(deliver)
        assertEquals(0, recycled)
        assertEquals(0, hidden)
    }
}
