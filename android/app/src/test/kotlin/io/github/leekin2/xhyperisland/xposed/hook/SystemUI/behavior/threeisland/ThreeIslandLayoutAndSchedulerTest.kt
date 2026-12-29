package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandOrientation
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandScene
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.LayoutFlags
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.MeasureContext
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.NativeMeasureResult
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.SafeInsets
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.SmallIslandSeats
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.SummaryIslandScheduler
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.SummarySwipePolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.CompactIslandGeometry
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.CompactIslandInput
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.FullIslandFrame
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.FullIslandRow
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.IslandContentSize
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.IslandLayoutPolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.PortraitIslandLayout
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.ThreeIslandLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeIslandLayoutAndSchedulerTest {

    @Test
    fun threeIslandLayoutFitsWideScreenAndRejectsNarrowScreen() {
        val wide = ThreeIslandLayout.calculate(
            screenWidth = 1440,
            screenHeight = 3200,
            clockWidth = 150,
            batteryWidth = 170,
            requestedBigWidth = 460,
            minimumBigWidth = 300,
            smallWidth = 100,
            gap = 20,
            rightSmallWidth = 120,
        )
        assertNotNull(wide)
        assertEquals(460, wide!!.bigWidth)
        assertEquals((1440 - 460) / 2, wide.bigX)
        assertEquals(wide.bigX - 20 - 100, wide.leftX)
        assertEquals(wide.bigX + wide.bigWidth + 20, wide.rightX)
        assertTrue(wide.leftX >= 170)
        assertTrue(wide.rightX + 120 <= 1440 - 170)

        val narrow = ThreeIslandLayout.calculate(
            screenWidth = 720,
            screenHeight = 1600,
            clockWidth = 150,
            batteryWidth = 170,
            requestedBigWidth = 400,
            minimumBigWidth = 300,
            smallWidth = 100,
            gap = 20,
        )
        assertNull(narrow)
    }

    @Test
    fun portraitLayoutAnchorsCameraAtPhysicalCenterAndRespectsSafeInsetsAndRtlMargins() {
        val ltr = PortraitIslandLayout.calculate(
            screenWidth = 1200,
            screenHeight = 2600,
            clock = 140,
            battery = 160,
            content = IslandContentSize(left = 120, right = 180),
            cutout = 100,
            small = 90,
            gap = 16,
            leftSmall = true,
            rightSmall = true,
            safeLeft = 40,
            safeRight = 40,
        )
        assertNotNull(ltr)
        // Camera cutout center stays at 600: cameraLeft = 550, bigX = 550 - 120 = 430.
        assertEquals(430, ltr!!.bigX)
        assertEquals(400, ltr.bigWidth)
        assertEquals(430 - 16 - 90, ltr.leftX)
        assertEquals(430 + 400 + 16, ltr.rightX)

        // RTL equivalent: clock and battery swap sides (larger clock/safeInset on right, smaller on left).
        val rtl = PortraitIslandLayout.calculate(
            screenWidth = 1200,
            screenHeight = 2600,
            clock = 160,
            battery = 140,
            content = IslandContentSize(left = 180, right = 120),
            cutout = 100,
            small = 90,
            gap = 16,
            leftSmall = true,
            rightSmall = true,
            safeLeft = 40,
            safeRight = 40,
        )
        assertNotNull(rtl)
        assertEquals(370, rtl!!.bigX)
        assertEquals(400, rtl.bigWidth)
        assertTrue(rtl.leftX >= 160)
        assertTrue(rtl.rightX + 90 <= 1200 - 140)

        // Asymmetric content overflowing into the battery/safeRight area must reject cleanly.
        val cramped = PortraitIslandLayout.calculate(
            screenWidth = 1080,
            screenHeight = 2400,
            clock = 160,
            battery = 240,
            content = IslandContentSize(left = 120, right = 300),
            cutout = 100,
            small = 90,
            gap = 16,
            leftSmall = true,
            rightSmall = true,
        )
        assertNull(cramped)
    }

    @Test
    fun compactGeometryComputesCameraSeatOffsetForAsymmetricContent() {
        val asymmetric = CompactIslandGeometry.calculate(
            CompactIslandInput(
                screenWidth = 1200,
                screenHeight = 2600,
                clock = 120,
                battery = 140,
                cutout = 100,
                maxWidth = 600,
                space = 16,
                smallWidth = 90,
                content = IslandContentSize(left = 80, right = 160),
                margin = 12,
            ),
        )
        assertNotNull(asymmetric)
        assertTrue(CompactIslandGeometry.asymmetric(asymmetric!!))
        assertEquals(40f, CompactIslandGeometry.translation(asymmetric, 1200), 0.01f)

        val symmetric = CompactIslandGeometry.calculate(
            CompactIslandInput(
                screenWidth = 1200,
                screenHeight = 2600,
                clock = 120,
                battery = 140,
                cutout = 100,
                maxWidth = 600,
                space = 16,
                smallWidth = 90,
                content = IslandContentSize(left = 120, right = 120),
                margin = 12,
            ),
        )
        assertNotNull(symmetric)
        assertFalse(CompactIslandGeometry.asymmetric(symmetric!!))
        assertEquals(0f, CompactIslandGeometry.translation(symmetric, 1200), 0.01f)
    }

    @Test
    fun seatAssignmentAndSchedulerRedistributeWhenIslandClosesOrExpands() {
        val seats = SmallIslandSeats()
        seats.assign(primary = "music", extra = "timer")
        assertFalse(seats.primaryOnLeft)
        assertTrue(seats.extraOnLeft)
        assertEquals(false, seats.left("music"))
        assertEquals(true, seats.left("timer"))

        // If "timer" becomes primary after "music" closes, it keeps its physical left seat.
        seats.assign(primary = "timer", extra = "call")
        assertTrue(seats.primaryOnLeft)
        assertFalse(seats.extraOnLeft)
        assertEquals(true, seats.left("timer"))
        assertEquals(false, seats.left("call"))

        // Carousel replacement occupies the touched seat.
        seats.replace(previous = "call", next = "nav")
        assertEquals(false, seats.left("nav"))

        val scheduler = SummaryIslandScheduler()
        val eligible = setOf("a", "b", "c", "d")
        val initial = scheduler.select(listOf("a", "b"), listOf("c", "d"), eligible, capacity = 3)
        assertEquals(listOf("a", "b"), initial.native)
        assertEquals(listOf("c"), initial.extras)

        // Closing/dismissing "b" redistributes the free seat to "c" and promotes "d" into extra.
        val afterClose = scheduler.select(listOf("a", "c"), listOf("d"), eligible, capacity = 3)
        assertEquals(listOf("a", "c"), afterClose.native)
        assertEquals(listOf("d"), afterClose.extras)

        // Swiping away "a" hides it and promotes "d" into its slot; revealing brings hidden back.
        val hidePlan = scheduler.plan(listOf("a", "b", "c"), listOf("d"), reveal = false, downKey = "a")
        assertNotNull(hidePlan)
        assertEquals(listOf("d", "b", "c"), hidePlan!!.visible)
        scheduler.commit(hidePlan)
        assertTrue(scheduler.isHidden("a"))

        // Expanding "b" frees its summary seat and un-hides "a" as backup when no fresh task remains.
        val promoted = scheduler.fillExpandedVacancy(
            previousExpanded = null,
            expanded = "b",
            previousVisible = listOf("d", "b", "c"),
            available = listOf("d", "b", "c", "a"),
        )
        assertEquals("a", promoted)
        assertFalse(scheduler.isHidden("a"))
    }

    @Test
    fun fullRowAdmitsFittingTasksAndLayoutPolicyPlacesThreeIslandsInOrder() {
        val admitted = FullIslandRow.admit(
            native = listOf("big", "small1"),
            candidates = listOf("oversized", "small2"),
        ) { items -> "oversized" !in items }
        assertEquals(listOf("big", "small1", "small2"), admitted)

        val big = Any()
        val primary = Any()
        val extra = Any()
        val keys = mapOf(big to "big", primary to "primary", extra to "extra")
        val scene = IslandScene(
            screenWidth = 1440,
            screenHeight = 3200,
            clockWidth = 140,
            batteryWidth = 160,
            gap = 20,
            cutoutWidth = 100,
            maxWidth = 600,
            safe = SafeInsets.NONE,
            orientation = IslandOrientation.PORTRAIT,
        )
        val outcome = IslandLayoutPolicy.measure(
            MeasureContext(
                scene = scene,
                flags = LayoutFlags(
                    landscapeFull = false,
                    landscapeMore = false,
                    portraitCompact = true,
                    rowMode = false,
                    summarySwipe = true,
                ),
                removePlaceholder = true,
                big = big,
                primary = primary,
                stagedExtras = listOf(extra),
                displayOrder = emptyList(),
                contentSizes = mapOf(big to IslandContentSize(130, 150)),
                nativeResult = NativeMeasureResult(bigWidth = 380, bigWidthWithSmall = 360, bigXWithSmall = 480, marginWidth = 12),
                minBigWidth = 240,
                nativeMusicRight = false,
                keyOf = keys::get,
                seatLeft = { it === extra },
                nativeSmallWidth = { 96 },
            ),
        )
        val layout = outcome.layout
        assertNotNull(layout)
        assertEquals(listOf(extra), outcome.stagedExtras)
        assertTrue(layout!!.leftX < layout.bigX)
        assertTrue(layout.rightX > layout.bigX + layout.bigWidth)

        val capacity = SummarySwipePolicy.capacity(
            moreEnabled = true,
            hasNext = true,
            nextWidth = 120,
            frames = listOf(FullIslandFrame(0, IslandContentSize(100, 100)), FullIslandFrame(220, IslandContentSize(100, 100))),
            rowGap = 20,
            rowAvailable = 600,
            visibleCount = 2,
        )
        assertEquals(3, capacity)
    }

    @Test
    fun threeIslandLayoutAcceptsNarrowFixedBigWidthWhenScreenHasRoom() {
        // Fixed width on keep/pet islands can intentionally be narrower than SystemUI's default minimumBigWidth.
        val layout = ThreeIslandLayout.calculate(
            screenWidth = 1440,
            screenHeight = 3200,
            clockWidth = 140,
            batteryWidth = 160,
            requestedBigWidth = 200,
            minimumBigWidth = 300,
            smallWidth = 96,
            gap = 20,
        )
        assertNotNull(layout)
        assertEquals(200, layout!!.bigWidth)
        assertEquals((1440 - 200) / 2, layout.bigX)
        assertEquals(layout.bigX - 20 - 96, layout.leftX)
        assertEquals(layout.bigX + 200 + 20, layout.rightX)

        // Zero or negative requested widths must still be rejected.
        assertNull(
            ThreeIslandLayout.calculate(
                screenWidth = 1440,
                screenHeight = 3200,
                clockWidth = 140,
                batteryWidth = 160,
                requestedBigWidth = 0,
                minimumBigWidth = 300,
                smallWidth = 96,
                gap = 20,
            ),
        )
    }

    @Test
    fun layoutPolicyClearsStagedExtrasWhenThreeIslandLayoutDoesNotFitWithoutPortraitCompact() {
        val big = Any()
        val primary = Any()
        val extra = Any()
        val keys = mapOf(big to "big", primary to "primary", extra to "extra")
        val narrowScene = IslandScene(
            screenWidth = 720,
            screenHeight = 1600,
            clockWidth = 150,
            batteryWidth = 170,
            gap = 20,
            cutoutWidth = 100,
            maxWidth = 600,
            safe = SafeInsets.NONE,
            orientation = IslandOrientation.PORTRAIT,
        )
        val outcome = IslandLayoutPolicy.measure(
            MeasureContext(
                scene = narrowScene,
                flags = LayoutFlags(
                    landscapeFull = false,
                    landscapeMore = false,
                    portraitCompact = false,
                    rowMode = false,
                    summarySwipe = true,
                ),
                removePlaceholder = false,
                big = big,
                primary = primary,
                stagedExtras = listOf(extra),
                displayOrder = emptyList(),
                contentSizes = emptyMap(),
                nativeResult = NativeMeasureResult(bigWidth = 400, bigWidthWithSmall = 360, bigXWithSmall = 180, marginWidth = 12),
                minBigWidth = 300,
                nativeMusicRight = false,
                keyOf = keys::get,
                seatLeft = { it === extra },
                nativeSmallWidth = { 100 },
            ),
        )
        assertNull(outcome.layout)
        assertTrue(outcome.stagedExtras.isEmpty())
    }
}
