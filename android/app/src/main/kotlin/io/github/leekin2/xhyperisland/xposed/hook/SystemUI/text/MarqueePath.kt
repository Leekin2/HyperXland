package io.github.leekin2.xhyperisland.xposed.hook

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Scroll position at which the beginning of a one-line text shows. Only a line that was laid out wider than
 * its view needs one; HyperOS makes the view of an island title as wide as its text and moves the view.
 */
internal inline fun scrollStart(
    rightToLeft: Boolean,
    layoutWidth: Int,
    viewWidth: Int,
    lineLeft: () -> Float,
    lineRight: () -> Float,
): Int = when {
    layoutWidth <= viewWidth -> 0
    rightToLeft -> ceil(lineRight()).toInt() - viewWidth
    else -> floor(lineLeft()).toInt()
}

/** Scroll position once [passed] pixels were read. The rest of a right-to-left text comes in from the left. */
internal fun scrollPosition(start: Int, passed: Float, rightToLeft: Boolean): Int =
    if (rightToLeft) start - passed.toInt() else start + passed.toInt()
