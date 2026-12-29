package io.github.leekin2.xhyperisland.xposed.hook

import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View

/** The buttons a white text or symbol can lie on inside a card. */
internal object CardPlates {
    private const val SEE_THROUGH_ALPHA = 0x60
    private const val GRAY_TOLERANCE = 32
    private const val LIGHT_LEVEL = 160

    /** White stays readable on a colored or dark button. A see-through button takes the color of the page behind it. */
    fun keepsWhite(plate: Int): Boolean {
        if (plate ushr 24 < SEE_THROUGH_ALPHA) return false
        val red = plate shr 16 and 0xFF
        val green = plate shr 8 and 0xFF
        val blue = plate and 0xFF
        val colored = maxOf(red, green, blue) - minOf(red, green, blue) > GRAY_TOLERANCE
        return colored || (red + green + blue) / 3 < LIGHT_LEVEL
    }

    fun keepsWhite(content: View): Boolean = keepsWhite(plateOf(content))

    /** The background of the text or symbol itself, or the one of the view right around it. */
    private fun plateOf(content: View): Int =
        colorOf(content).takeIf { it ushr 24 != 0 } ?: colorOf(content.parent as? View)

    private fun colorOf(view: View?): Int {
        val background = view?.background ?: return 0
        return view.backgroundTintList?.defaultColor ?: solidColor(background)
    }

    private fun solidColor(drawable: Drawable?): Int = when (val shown = drawable?.current) {
        is ColorDrawable -> shown.color
        is GradientDrawable -> shown.color?.defaultColor ?: shown.colors?.firstOrNull() ?: 0
        is DrawableWrapper -> solidColor(shown.drawable)
        is LayerDrawable -> (shown.numberOfLayers - 1 downTo 0)
            .filter { shown.getId(it) != android.R.id.mask }
            .map { solidColor(shown.getDrawable(it)) }
            .firstOrNull { it ushr 24 != 0 } ?: 0
        else -> 0
    }
}
