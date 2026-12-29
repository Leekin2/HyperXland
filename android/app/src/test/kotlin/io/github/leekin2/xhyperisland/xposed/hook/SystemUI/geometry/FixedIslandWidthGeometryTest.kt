package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixedIslandWidthGeometryTest {
    @Test
    fun singleIslandResizesAroundTheScreenCenterWithExactWidth() {
        val native = IslandHorizontalLayout(180, 60, 60, 110)

        assertEquals(
            IslandHorizontalLayout(221, 80, 81, 89),
            FixedIslandWidthGeometry.single(221, 400, 60, native),
        )
        assertEquals(
            IslandHorizontalLayout(60, 0, 0, 170),
            FixedIslandWidthGeometry.single(50, 400, 60, native),
        )
    }

    @Test
    fun dualIslandDistributesExtraWidthInBothLayoutDirections() {
        val ltr = IslandHorizontalLayout(180, 75, 45, 95)
        val rtl = ltr.copy(x = 125)

        assertEquals(
            IslandHorizontalLayout(300, 135, 105, 35),
            FixedIslandWidthGeometry.besideSmallIsland(300, 400, 60, 48, false, ltr),
        )
        assertEquals(
            IslandHorizontalLayout(300, 135, 105, 65),
            FixedIslandWidthGeometry.besideSmallIsland(300, 400, 60, 48, true, rtl),
        )
        assertEquals(
            IslandHorizontalLayout(120, 45, 15, 125),
            FixedIslandWidthGeometry.besideSmallIsland(120, 400, 60, 48, false, ltr),
        )
    }

    @Test
    fun oversizedDualIslandLeavesRoomForTheSmallIslandAndGap() {
        val ltr = IslandHorizontalLayout(180, 75, 45, 95)
        val rtl = ltr.copy(x = 125)

        assertEquals(
            IslandHorizontalLayout(352, 170, 122, 0),
            FixedIslandWidthGeometry.besideSmallIsland(400, 400, 60, 48, false, ltr),
        )
        assertEquals(
            IslandHorizontalLayout(352, 170, 122, 48),
            FixedIslandWidthGeometry.besideSmallIsland(400, 400, 60, 48, true, rtl),
        )
    }

    @Test
    fun missingDualLayoutStaysAbsent() {
        val absent = IslandHorizontalLayout(0, 0, 0, 0)
        assertEquals(absent, FixedIslandWidthGeometry.besideSmallIsland(220, 400, 60, 48, false, absent))
    }

    @Test
    fun tabletWidthAdjustsMarginFirstAndShrinksBelowNativeMarginWithoutZeroingContent() {
        // PadHelper small-content result: left=60, right=60, margin=180, total=300 on 1200px screen.
        val native = IslandHorizontalLayout(width = 300, leading = 60, trailing = 60, x = 450)

        // Requested width smaller than native margin (150 < 180) still fits content (120) with 30px margin.
        val narrower = FixedIslandWidthGeometry.tablet(150, 1200, originalMargin = 180, native = native)
        assertEquals(TabletIslandHorizontalLayout(IslandHorizontalLayout(150, 60, 60, 525), 30), narrower)

        // Expanding keeps content widths intact and grows area_margin.
        val wider = FixedIslandWidthGeometry.tablet(420, 1200, originalMargin = 180, native = native)
        assertEquals(TabletIslandHorizontalLayout(IslandHorizontalLayout(420, 60, 60, 390), 300), wider)

        // Shrinking below content width collapses margin to 0 and distributes width across both sides.
        val compressed = FixedIslandWidthGeometry.tablet(90, 1200, originalMargin = 180, native = native)
        assertEquals(TabletIslandHorizontalLayout(IslandHorizontalLayout(90, 45, 45, 555), 0), compressed)

        // Clamps to screen width and preserves leading + trailing + margin == width.
        val clamped = FixedIslandWidthGeometry.tablet(1600, 1200, originalMargin = 180, native = native)
        assertEquals(1200, clamped.layout.width)
        assertEquals(0, clamped.layout.x)
        assertEquals(1200, clamped.layout.leading + clamped.layout.trailing + clamped.margin)
    }

    @Test
    fun widthPreviewDoesNotRemeasureOtherIslandsWhenTargetIsOffScreen() {
        // Preview dragging while target is off-screen must not trigger global remeasure.
        assertFalse(
            IslandFixedWidthHook.shouldRequestGlobalRemeasure(
                hasTrackedAttachedView = false,
                widthDp = 160,
                fromConfigChange = false,
            ),
        )
        // Enabling fixed width in settings still triggers immediate measurement for an already-shown island.
        assertTrue(
            IslandFixedWidthHook.shouldRequestGlobalRemeasure(
                hasTrackedAttachedView = false,
                widthDp = 160,
                fromConfigChange = true,
            ),
        )
        // Tracked on-screen target refreshes directly without global remeasure.
        assertFalse(
            IslandFixedWidthHook.shouldRequestGlobalRemeasure(
                hasTrackedAttachedView = true,
                widthDp = 160,
                fromConfigChange = true,
            ),
        )
        assertFalse(
            IslandFixedWidthHook.shouldRequestGlobalRemeasure(
                hasTrackedAttachedView = false,
                widthDp = null,
                fromConfigChange = true,
            ),
        )
    }
}
