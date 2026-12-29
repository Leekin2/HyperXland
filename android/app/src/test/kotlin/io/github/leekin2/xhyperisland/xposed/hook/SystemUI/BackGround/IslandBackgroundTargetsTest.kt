package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandBackgroundTargetsTest {
    private val targets = IslandBackgroundTargets { null }

    @Test
    fun resolveIslandTypeMapsKnownSimpleAndFullNames() {
        assertEquals(IslandType.SMALL, targets.resolveIslandType("SmallIsland", ""))
        assertEquals(IslandType.BIG, targets.resolveIslandType("BigIsland", ""))
        assertEquals(IslandType.BIG, targets.resolveIslandType("ShowOnceBigIsland", ""))
        assertEquals(IslandType.EXPAND, targets.resolveIslandType("Expanded", ""))
        assertEquals(IslandType.EXPAND, targets.resolveIslandType("AppExpanded", ""))
        assertEquals(IslandType.EXPAND, targets.resolveIslandType("MiniWindowExpanded", ""))
        assertEquals(IslandType.EXPAND, targets.resolveIslandType("SubAppExpanded", ""))
        assertEquals(IslandType.EXPAND, targets.resolveIslandType("SubMiniWindowExpanded", ""))
        assertEquals(
            IslandType.SMALL,
            targets.resolveIslandType("Unknown", "miui.systemui.dynamicisland.SmallIslandState"),
        )
        assertEquals(
            IslandType.BIG,
            targets.resolveIslandType("Unknown", "miui.systemui.dynamicisland.BigIslandState"),
        )
        assertEquals(
            IslandType.EXPAND,
            targets.resolveIslandType("Unknown", "miui.systemui.dynamicisland.ExpandedState"),
        )
        assertNull(targets.resolveIslandType("Hidden", "miui.systemui.dynamicisland.Hidden"))
    }

    @Test
    fun resolveTargetTypePrefersThreadLocalThenViewTypeBeforeGlobalLastType() {
        // Inside updateDarkLightMode, ThreadLocal carries the destination before View.state updates.
        assertEquals(
            IslandType.EXPAND,
            IslandMaterialTransitionPolicy.resolveTargetType(
                threadType = IslandType.EXPAND,
                viewType = IslandType.BIG,
                lastType = IslandType.SMALL,
            ),
        )
        // Outside updateDarkLightMode, this view's own state must override a stale global lastIslandType.
        assertEquals(
            IslandType.BIG,
            IslandMaterialTransitionPolicy.resolveTargetType(
                threadType = null,
                viewType = IslandType.BIG,
                lastType = IslandType.EXPAND,
            ),
        )
        // Only when neither ThreadLocal nor view inspection resolves a type may lastIslandType apply.
        assertEquals(
            IslandType.SMALL,
            IslandMaterialTransitionPolicy.resolveTargetType(
                threadType = null,
                viewType = null,
                lastType = IslandType.SMALL,
            ),
        )
    }

    @Test
    fun updateBackgroundPreservesActiveFakeTransitionDrawable() {
        assertTrue(IslandMaterialTransitionPolicy.shouldClearBackgroundOnUpdate(isFakeContentView = false, hasActiveFakeVisual = false))
        assertTrue(IslandMaterialTransitionPolicy.shouldClearBackgroundOnUpdate(isFakeContentView = false, hasActiveFakeVisual = true))
        assertTrue(IslandMaterialTransitionPolicy.shouldClearBackgroundOnUpdate(isFakeContentView = true, hasActiveFakeVisual = false))
        assertFalse(IslandMaterialTransitionPolicy.shouldClearBackgroundOnUpdate(isFakeContentView = true, hasActiveFakeVisual = true))
    }
}
