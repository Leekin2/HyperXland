package io.github.leekin2.xhyperisland.compose.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** From this system font size on, side-by-side cards are stacked. */
internal const val LARGE_FONT_SCALE = 1.5f

/** Bars have a fixed height, so their text follows the system size only up to [max]. */
@Composable
internal fun LimitedFontScale(max: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    if (density.fontScale <= max) {
        content()
    } else {
        CompositionLocalProvider(LocalDensity provides Density(density.density, max), content = content)
    }
}

/** Keeps versions and @names in left-to-right order inside right-to-left text. */
internal fun leftToRight(text: String): String = "\u2066$text\u2069"
