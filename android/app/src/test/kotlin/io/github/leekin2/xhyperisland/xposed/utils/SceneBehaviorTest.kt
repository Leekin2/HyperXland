package io.github.leekin2.xhyperisland.xposed.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneBehaviorTest {

    private fun stays(customized: Boolean, fullscreen: Boolean, landscape: Boolean, isLandscape: Boolean) =
        SceneBehavior.staysInFullscreen(
            customized = customized,
            hideInFullscreen = fullscreen,
            hideInLandscape = landscape,
            landscape = isLandscape,
        )

    @Test
    fun islandLeavesWithTheStatusBarUnlessTheUserKeepsIt() {
        // Hide rules are off by default; their stored values mean nothing then.
        assertFalse(stays(customized = false, fullscreen = false, landscape = false, isLandscape = false))
        assertFalse(stays(customized = true, fullscreen = true, landscape = false, isLandscape = false))
        assertTrue(stays(customized = true, fullscreen = false, landscape = false, isLandscape = false))
        assertTrue(stays(customized = true, fullscreen = false, landscape = false, isLandscape = true))
    }

    @Test
    fun landscapeCanStillHideIt() {
        assertFalse(stays(customized = true, fullscreen = false, landscape = true, isLandscape = true))
        assertTrue(stays(customized = true, fullscreen = false, landscape = true, isLandscape = false))
    }
}
