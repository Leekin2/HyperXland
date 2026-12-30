package io.github.leekin2.xhyperisland.xposed.message

import android.text.TextPaint
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure button-row layout planner shared by island card buttons (`CardButtonLayoutHook`) and
 * notification panel chips (`ReplyActionButtonsHook`).
 *
 * Keeps text size readable (at least 12-13 sp), then follows one consistent rule across all apps
 * and languages:
 * 1. Shrink horizontal padding and inter-button gap first.
 * 2. Allocate width proportionally to each label's width (short buttons stay narrow, long buttons get
 *    the extra space via water-filling).
 * 3. Only if a label still cannot fit on one line, allow up to 2 lines with end ellipsis.
 *
 * When the caller passes each label's unbreakable width (`minWidthsPx`, see [minUnbrokenWidth]),
 * no button is given less than that: a single word is never cut and a long label only breaks
 * between words. If the row cannot honour that, [RowPlan.cutsWords] tells the caller to try a
 * smaller text size (down to [MIN_READABLE_SP], see [shrinkToFit]).
 */
object ButtonChipLayout {

    const val MIN_READABLE_SP = 12f
    const val DEFAULT_CARD_SP = 13f

    /** (horizontalPaddingDp, gapDp) steps from spacious to compact for island card buttons. */
    val CARD_STEPS: Array<IntArray> = arrayOf(
        intArrayOf(10, 8),
        intArrayOf(8, 6),
        intArrayOf(6, 6),
        intArrayOf(4, 4),
    )

    /** (horizontalPaddingDp, gapDp) steps from spacious to compact for panel action chips. */
    val PANEL_STEPS: Array<IntArray> = arrayOf(
        intArrayOf(14, 10),
        intArrayOf(12, 8),
        intArrayOf(10, 8),
        intArrayOf(9, 6),
        intArrayOf(8, 6),
        intArrayOf(7, 5),
        intArrayOf(6, 4),
        intArrayOf(4, 4),
    )

    data class ItemPlan(
        /** Allocated width in px when constrained or filling the row, or null to keep wrap_content. */
        val widthPx: Int?,
        /** Maximum number of lines (1 when the label fits on one line, 2 when wrapping is needed). */
        val maxLines: Int,
    )

    data class RowPlan(
        val horizontalPaddingPx: Int,
        val gapPx: Int,
        val anyWrapped: Boolean,
        val items: List<ItemPlan>,
        /** True when some button got less than its unbreakable width (only known with `minWidthsPx`). */
        val cutsWords: Boolean = false,
    )

    /**
     * Smallest width at which [label] fits in at most [maxLines] lines when it may only break at
     * spaces (or between characters for CJK scripts that have no spaces). A single Latin/Cyrillic
     * word (or any label with `maxLines == 1`) needs its full width.
     */
    fun minUnbrokenWidth(label: String, maxLines: Int = 2, measure: (String) -> Float): Float {
        val text = label.trim()
        if (text.isEmpty()) return 0f
        val full = measure(text)
        if (maxLines < 2) return full
        var best = full
        var i = text.indexOf(' ')
        if (i > 0) {
            while (i > 0) {
                val first = text.substring(0, i).trimEnd()
                val second = text.substring(i + 1).trimStart()
                if (first.isNotEmpty() && second.isNotEmpty()) {
                    val w = maxOf(measure(first), measure(second))
                    if (w < best) best = w
                }
                i = text.indexOf(' ', i + 1)
            }
            return best
        }
        // CJK labels without spaces naturally wrap between characters on 2 lines.
        if (containsCjk(text) && text.length >= 2) {
            var idx = text.offsetByCodePoints(0, 1)
            while (idx < text.length) {
                val w = maxOf(measure(text.substring(0, idx)), measure(text.substring(idx)))
                if (w < best) best = w
                idx = text.offsetByCodePoints(idx, 1)
            }
        }
        return best
    }

    private fun containsCjk(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isCjk = cp in 0x4E00..0x9FFF ||
                cp in 0x3400..0x4DBF ||
                cp in 0x3040..0x30FF ||
                cp in 0xAC00..0xD7AF ||
                cp in 0xF900..0xFAFF
            if (isCjk) return true
            i += Character.charCount(cp)
        }
        return false
    }

    /**
     * Measures [labels] with a copy of [paint] and returns the text size and plan for the row: each
     * button gets at least its unbroken width, and the size shrinks from [startPx] toward [minPx] in
     * [stepPx] steps only while some word would still be cut. Shared by both hooks and the visual
     * verifier so all of them follow the same rule.
     */
    fun fitRow(
        labels: List<String>,
        paint: TextPaint,
        startPx: Float,
        minPx: Float,
        stepPx: Float,
        availableWidthPx: Int,
        density: Float,
        steps: Array<IntArray>,
        fillRow: Boolean,
        minButtonWidthPx: Int,
    ): Pair<Float, RowPlan> {
        val measurePaint = TextPaint(paint)
        return shrinkToFit(startPx, minPx, stepPx) { candidatePx ->
            measurePaint.textSize = candidatePx
            val widths = ArrayList<Float>(labels.size)
            val unbroken = ArrayList<Float>(labels.size)
            for (label in labels) {
                widths += if (label.isEmpty()) 0f else measurePaint.measureText(label)
                unbroken += minUnbrokenWidth(label) { measurePaint.measureText(it) }
            }
            plan(widths, availableWidthPx, density, steps, fillRow, minButtonWidthPx, unbroken)
        }
    }

    /**
     * Tries text sizes from [startPx] down to [minPx] in [stepPx] steps and returns the first size
     * whose plan does not cut a word. If none does, returns [minPx] with its plan (end ellipsis).
     */
    fun shrinkToFit(
        startPx: Float,
        minPx: Float,
        stepPx: Float,
        planAt: (Float) -> RowPlan,
    ): Pair<Float, RowPlan> {
        val floor = if (minPx.isFinite() && minPx > 0f) minPx else startPx
        var size = if (startPx.isFinite() && startPx > floor) startPx else floor
        val step = if (stepPx.isFinite() && stepPx > 0f) stepPx else 1f
        var guard = 0
        while (true) {
            val plan = planAt(size)
            if (!plan.cutsWords || size <= floor || guard++ >= 40) return size to plan
            size = maxOf(floor, size - step)
        }
    }

    /**
     * Plans padding, gap, per-button widths, and line counts for [textWidthsPx].
     *
     * When [availableWidthPx] <= 0 (before the first layout pass), falls back to the first step
     * without shrinking or wrapping prematurely.
     */
    fun plan(
        textWidthsPx: List<Float>,
        availableWidthPx: Int,
        density: Float,
        steps: Array<IntArray>,
        fillRow: Boolean,
        minButtonWidthPx: Int = 0,
        minWidthsPx: List<Float>? = null,
    ): RowPlan {
        val count = textWidthsPx.size
        if (count == 0) {
            return RowPlan(0, 0, anyWrapped = false, items = emptyList())
        }
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val safeWidths = textWidthsPx.map { if (it.isFinite() && it > 0f) it else 0f }
        val unbroken = minWidthsPx?.takeIf { it.size == count }?.mapIndexed { i, w ->
            if (w.isFinite() && w > 0f) minOf(w, safeWidths[i]) else 0f
        }
        val minW = minButtonWidthPx.coerceAtLeast(0)

        var padPx = (steps.first()[0] * safeDensity).roundToInt()
        var gapPx = (steps.first()[1] * safeDensity).roundToInt()

        if (availableWidthPx <= 0) {
            val items = List(count) { ItemPlan(widthPx = null, maxLines = 1) }
            return RowPlan(padPx, gapPx, anyWrapped = false, items = items)
        }

        // Step 1: reduce horizontal padding and gap before touching widths or wrapping.
        var fitsSingleLine = false
        for (step in steps) {
            padPx = (step[0] * safeDensity).roundToInt()
            gapPx = (step[1] * safeDensity).roundToInt()
            val totalNeeded = safeWidths.sumOf { maxOf(ceil(it).toInt() + 2 * padPx, minW) } +
                maxOf(0, count - 1) * gapPx
            if (totalNeeded <= availableWidthPx) {
                fitsSingleLine = true
                break
            }
        }

        val totalGaps = maxOf(0, count - 1) * gapPx
        val budget = (availableWidthPx - totalGaps).coerceAtLeast(count)
        val rawNeeds = IntArray(count) { i -> maxOf(ceil(safeWidths[i]).toInt() + 2 * padPx, minW) }

        if (fitsSingleLine) {
            if (!fillRow) {
                return RowPlan(
                    horizontalPaddingPx = padPx,
                    gapPx = gapPx,
                    anyWrapped = false,
                    items = List(count) { ItemPlan(widthPx = null, maxLines = 1) },
                )
            }
            // Distribute slack proportionally to content so short buttons stay noticeably narrower
            // than long buttons while the row still fills its container cleanly.
            val sumNeeds = rawNeeds.sum().coerceAtLeast(1)
            val slack = (budget - sumNeeds).coerceAtLeast(0)
            val allocated = IntArray(count)
            var used = 0
            for (i in 0 until count) {
                val extra = if (i == count - 1) {
                    slack - (used - rawNeeds.take(i).sum())
                } else {
                    (slack.toLong() * rawNeeds[i] / sumNeeds).toInt()
                }
                val w = rawNeeds[i] + extra.coerceAtLeast(0)
                allocated[i] = w
                used += w
            }
            return RowPlan(
                horizontalPaddingPx = padPx,
                gapPx = gapPx,
                anyWrapped = false,
                items = allocated.map { ItemPlan(widthPx = it, maxLines = 1) },
            )
        }

        // Step 2: water-filling allocation — buttons that fit inside their fair share take only
        // what they need; all remaining budget goes to the longer buttons proportionally.
        // With unbreakable widths, every button first gets at least its longest word (or its best
        // two-line split), so a short single-word button is never cut.
        var cutsWords = false
        val floors = unbroken?.let { list ->
            IntArray(count) { i -> minOf(maxOf(ceil(list[i]).toInt() + 2 * padPx, minW), rawNeeds[i]) }
        }
        val allocated = if (floors != null && floors.sum() <= budget) {
            allocateAboveFloors(rawNeeds, floors, budget)
        } else {
            if (floors != null) cutsWords = true
            allocateWaterFill(rawNeeds, budget, minW)
        }

        // Step 3: only buttons whose allocated width is still below their single-line need wrap to 2 lines.
        val items = ArrayList<ItemPlan>(count)
        var anyWrapped = false
        for (i in 0 until count) {
            val contentWidth = ceil(safeWidths[i]).toInt() + 2 * padPx
            val wraps = allocated[i] < contentWidth
            if (wraps) anyWrapped = true
            items += ItemPlan(
                widthPx = allocated[i],
                maxLines = if (wraps) 2 else 1,
            )
        }
        return RowPlan(
            horizontalPaddingPx = padPx,
            gapPx = gapPx,
            anyWrapped = anyWrapped,
            items = items,
            cutsWords = cutsWords,
        )
    }

    /**
     * Gives every button its floor, then fills the rest toward each button's single-line need,
     * smallest missing part first, so as few buttons as possible wrap. When the next one cannot be
     * completed, what is left is shared by the remaining buttons in proportion to what they miss.
     * The sum never exceeds [budget].
     */
    private fun allocateAboveFloors(needs: IntArray, floors: IntArray, budget: Int): IntArray {
        val n = needs.size
        val result = IntArray(n) { floors[it] }
        var extra = budget - floors.sum()
        val order = (0 until n).filter { needs[it] > floors[it] }.sortedBy { needs[it] - floors[it] }
        var pos = 0
        while (pos < order.size) {
            val i = order[pos]
            val deficit = needs[i] - result[i]
            if (deficit > extra) break
            result[i] += deficit
            extra -= deficit
            pos++
        }
        if (pos < order.size && extra > 0) {
            val idx = order.subList(pos, order.size)
            val deficitSum = idx.sumOf { (needs[it] - result[it]).toLong() }.coerceAtLeast(1L)
            var given = 0
            idx.forEachIndexed { k, i ->
                val share = if (k == idx.lastIndex) {
                    extra - given
                } else {
                    ((extra.toLong() * (needs[i] - result[i])) / deficitSum).toInt()
                }
                result[i] += share
                given += share
            }
        }
        return result
    }

    private fun allocateWaterFill(needs: IntArray, budget: Int, minButtonWidthPx: Int): IntArray {
        val n = needs.size
        val result = IntArray(n)
        val assigned = BooleanArray(n)
        var remainingBudget = budget
        var remainingCount = n
        val effectiveMin = minOf(minButtonWidthPx, budget / n).coerceAtLeast(1)

        while (remainingCount > 0) {
            val fairShare = remainingBudget / remainingCount
            var settledAny = false
            for (i in 0 until n) {
                if (assigned[i]) continue
                val need = maxOf(needs[i], effectiveMin)
                if (need <= fairShare) {
                    result[i] = need
                    assigned[i] = true
                    remainingBudget -= need
                    remainingCount--
                    settledAny = true
                }
            }
            if (!settledAny) break
        }

        if (remainingCount > 0) {
            val overflowIndices = (0 until n).filter { !assigned[it] }
            val overflowNeedSum = overflowIndices.sumOf { needs[it].toLong() }.coerceAtLeast(1L)
            var distributed = 0
            overflowIndices.forEachIndexed { pos, idx ->
                val share = if (pos == overflowIndices.lastIndex) {
                    remainingBudget - distributed
                } else {
                    ((remainingBudget.toLong() * needs[idx]) / overflowNeedSum).toInt()
                }.coerceAtLeast(effectiveMin)
                result[idx] = share
                distributed += share
            }
            // Clamp rounding drift so the sum never exceeds budget.
            var overshoot = result.sum() - budget
            if (overshoot > 0) {
                val sorted = overflowIndices.sortedByDescending { result[it] }
                for (idx in sorted) {
                    if (overshoot <= 0) break
                    val canTrim = (result[idx] - effectiveMin).coerceAtLeast(0)
                    val trim = minOf(canTrim, overshoot)
                    result[idx] -= trim
                    overshoot -= trim
                }
            }
        }
        return result
    }
}
