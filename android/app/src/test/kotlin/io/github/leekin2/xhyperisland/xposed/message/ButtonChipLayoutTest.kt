package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonChipLayoutTest {

    @Test
    fun cardTwoButtonsShortAndLongShareWidthProportionallyWithoutWrapping() {
        // e.g. "Yanıtla" (52dp) + "Okundu olarak işaretle" (168dp) inside 312dp card row
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(52f, 168f),
            availableWidthPx = 312,
            density = 1f,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = 52,
        )
        assertEquals(10, plan.horizontalPaddingPx)
        assertEquals(8, plan.gapPx)
        assertFalse(plan.anyWrapped)
        assertEquals(1, plan.items[0].maxLines)
        assertEquals(1, plan.items[1].maxLines)
        val w0 = plan.items[0].widthPx!!
        val w1 = plan.items[1].widthPx!!
        assertTrue("Long button should receive much more width than short button: w0=$w0 w1=$w1", w1 > w0 * 2)
        assertEquals(312 - 8, w0 + w1)
    }

    @Test
    fun cardReducesPaddingAndGapBeforeWrapping() {
        // Total text = 286dp, available = 312dp:
        // (10,8) -> 286 + 40 + 8 = 334 > 312
        // (8,6)  -> 286 + 32 + 6 = 324 > 312
        // (6,6)  -> 286 + 24 + 6 = 316 > 312
        // (4,4)  -> 286 + 16 + 4 = 306 <= 312 -> fits on one line!
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(76f, 210f),
            availableWidthPx = 312,
            density = 1f,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = 52,
        )
        assertEquals(4, plan.horizontalPaddingPx)
        assertEquals(4, plan.gapPx)
        assertFalse(plan.anyWrapped)
        assertTrue(plan.items.all { it.maxLines == 1 })
    }

    @Test
    fun cardLargeFontWaterFillsShortButtonAndWrapsOnlyOverflowingLongButton() {
        // Large font: "Yanıtla" (80dp) + "Отметить как прочитанное" (260dp) inside 312dp
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(80f, 260f),
            availableWidthPx = 312,
            density = 1f,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = 52,
        )
        assertEquals(4, plan.horizontalPaddingPx)
        assertEquals(4, plan.gapPx)
        assertTrue(plan.anyWrapped)
        // Short button takes only its own need (80 + 8 = 88dp), stays on 1 line
        assertEquals(88, plan.items[0].widthPx)
        assertEquals(1, plan.items[0].maxLines)
        // Long button gets all remaining width (312 - 4 - 88 = 220dp) and wraps to 2 lines
        assertEquals(220, plan.items[1].widthPx)
        assertEquals(2, plan.items[1].maxLines)
    }

    @Test
    fun cardThreeLongButtonsFitBudgetAndWrapOverflowingOnes() {
        // "Yanıtla" (55dp), "Sohbeti aç" (82dp), "Okundu olarak işaretle" (180dp) in 312dp
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(55f, 82f, 180f),
            availableWidthPx = 312,
            density = 1f,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = 52,
        )
        assertEquals(4, plan.horizontalPaddingPx)
        assertEquals(4, plan.gapPx)
        assertTrue(plan.anyWrapped)
        val total = plan.items.sumOf { it.widthPx!! } + 2 * plan.gapPx
        assertTrue("Allocated total $total must not exceed available 312", total <= 312)
        assertEquals(1, plan.items[0].maxLines)
        assertEquals(1, plan.items[1].maxLines)
        assertEquals(2, plan.items[2].maxLines)
        assertTrue(plan.items[2].widthPx!! > plan.items[1].widthPx!!)
    }

    @Test
    fun panelChipsKeepWrapContentWhenFittingAndConstrainOnlyOnOverflow() {
        val fits = ButtonChipLayout.plan(
            textWidthsPx = listOf(60f, 150f),
            availableWidthPx = 340,
            density = 1f,
            steps = ButtonChipLayout.PANEL_STEPS,
            fillRow = false,
            minButtonWidthPx = 0,
        )
        assertFalse(fits.anyWrapped)
        assertNull(fits.items[0].widthPx)
        assertNull(fits.items[1].widthPx)

        val overflow = ButtonChipLayout.plan(
            textWidthsPx = listOf(70f, 95f, 220f),
            availableWidthPx = 320,
            density = 1f,
            steps = ButtonChipLayout.PANEL_STEPS,
            fillRow = false,
            minButtonWidthPx = 0,
        )
        assertTrue(overflow.anyWrapped)
        assertEquals(1, overflow.items[0].maxLines)
        assertEquals(1, overflow.items[1].maxLines)
        assertEquals(2, overflow.items[2].maxLines)
        val used = overflow.items.sumOf { it.widthPx!! } + 2 * overflow.gapPx
        assertTrue("Panel overflow total $used must fit in 320", used <= 320)
    }

    @Test
    fun minUnbrokenWidthUsesLongestWordOrBestTwoLineSplit() {
        val measure: (String) -> Float = { it.length * 10f }
        assertEquals(90f, ButtonChipLayout.minUnbrokenWidth("Antworten", measure = measure), 0.01f)
        // "Als gelesen" | "markieren" is the best split (110), not the longest word alone (90).
        assertEquals(110f, ButtonChipLayout.minUnbrokenWidth("Als gelesen markieren", measure = measure), 0.01f)
        assertEquals(60f, ButtonChipLayout.minUnbrokenWidth("Chat öffnen", measure = measure), 0.01f)
        assertEquals(110f, ButtonChipLayout.minUnbrokenWidth("Chat öffnen", maxLines = 1, measure = measure), 0.01f)
        assertEquals(0f, ButtonChipLayout.minUnbrokenWidth("  ", measure = measure), 0.01f)
    }

    @Test
    fun cardThreeGermanLargeFontNeverCutsSingleWordButton() {
        // "Antworten" (90), "Chat öffnen" (100, two-line 56), "Als gelesen markieren" (190, two-line 100)
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(90f, 100f, 190f),
            availableWidthPx = 320,
            density = 1f,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = 52,
            minWidthsPx = listOf(90f, 56f, 100f),
        )
        assertFalse(plan.cutsWords)
        assertEquals(4, plan.horizontalPaddingPx)
        // Single word keeps its full width on one line.
        assertEquals(98, plan.items[0].widthPx)
        assertEquals(1, plan.items[0].maxLines)
        assertTrue(plan.items[1].widthPx!! >= 56 + 8)
        assertTrue(plan.items[2].widthPx!! >= 100 + 8)
        assertEquals(312, plan.items.sumOf { it.widthPx!! })
    }

    @Test
    fun cardShortWordButtonsBecomeSingleLineBeforeLongOne() {
        // Floors fit with room to spare: the small deficit is filled first, the long label wraps.
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(80f, 90f, 200f),
            availableWidthPx = 320,
            density = 1f,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = 52,
            minWidthsPx = listOf(80f, 50f, 110f),
        )
        assertFalse(plan.cutsWords)
        assertEquals(listOf(1, 1, 2), plan.items.map { it.maxLines })
        assertEquals(88, plan.items[0].widthPx)
        assertEquals(98, plan.items[1].widthPx)
        assertEquals(312 - 88 - 98, plan.items[2].widthPx)
    }

    @Test
    fun cutsWordsWhenFloorsDoNotFitAndShrinkFindsSmallerSize() {
        // At 18 px the three labels' floors need more than the row; at a smaller size they fit.
        val baseWidths = listOf(120f, 130f, 260f)
        val baseUnbroken = listOf(120f, 75f, 140f)
        val planAt: (Float) -> ButtonChipLayout.RowPlan = { size ->
            val k = size / 18f
            ButtonChipLayout.plan(
                textWidthsPx = baseWidths.map { it * k },
                availableWidthPx = 340,
                density = 1f,
                steps = ButtonChipLayout.CARD_STEPS,
                fillRow = true,
                minButtonWidthPx = 52,
                minWidthsPx = baseUnbroken.map { it * k },
            )
        }
        assertTrue(planAt(18f).cutsWords)
        val (size, plan) = ButtonChipLayout.shrinkToFit(startPx = 18f, minPx = 16f, stepPx = 0.5f, planAt = planAt)
        assertTrue("size=$size", size < 18f && size >= 16f)
        assertFalse(plan.cutsWords)

        // Nothing fits even at the floor: the floor size is used and the plan still reports the cut.
        val (floorSize, floorPlan) = ButtonChipLayout.shrinkToFit(startPx = 18f, minPx = 17.5f, stepPx = 0.5f, planAt = planAt)
        assertEquals(17.5f, floorSize, 0.001f)
        assertTrue(floorPlan.cutsWords)
    }

    @Test
    fun withoutUnbrokenWidthsPlanIsUnchanged() {
        val old = ButtonChipLayout.plan(listOf(55f, 82f, 180f), 312, 1f, ButtonChipLayout.CARD_STEPS, true, 52)
        assertFalse(old.cutsWords)
        assertEquals(listOf(1, 1, 2), old.items.map { it.maxLines })
    }

    @Test
    fun cjkWithoutSpacesCanBreakAcrossTwoLinesInsteadOfDemandingFullSingleLineWidth() {
        val label = "将这些消息标记为已读" // 10 CJK chars, no spaces
        val measure: (String) -> Float = { it.length * 16f }
        // 5 + 5 chars = 80f instead of 160f full width
        assertEquals(80f, ButtonChipLayout.minUnbrokenWidth(label, maxLines = 2, measure = measure), 0.01f)
        // maxLines = 1 still needs full width
        assertEquals(160f, ButtonChipLayout.minUnbrokenWidth(label, maxLines = 1, measure = measure), 0.01f)
        // Single Latin word without spaces must still keep full width
        assertEquals(144f, ButtonChipLayout.minUnbrokenWidth("Antworten", maxLines = 2, measure = measure), 0.01f)
    }

    @Test
    fun zeroAvailableWidthFallsBackCleanlyWithoutWrapping() {
        val plan = ButtonChipLayout.plan(
            textWidthsPx = listOf(80f, 200f),
            availableWidthPx = 0,
            density = 2f,
            steps = ButtonChipLayout.PANEL_STEPS,
            fillRow = false,
        )
        assertFalse(plan.anyWrapped)
        assertEquals(28, plan.horizontalPaddingPx)
        assertEquals(20, plan.gapPx)
        assertTrue(plan.items.all { it.widthPx == null && it.maxLines == 1 })
    }
}
