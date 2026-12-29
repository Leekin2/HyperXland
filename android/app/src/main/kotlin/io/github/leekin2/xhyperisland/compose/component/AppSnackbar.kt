package io.github.leekin2.xhyperisland.compose.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.SnackbarDefaults
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val SHORTEST_MILLIS = 4_000L
private const val LONGEST_MILLIS = 10_000L
private const val MILLIS_PER_CHARACTER = 60L

/** Miuix cuts a message off after two lines, which is too short for many languages. This shows all of it. */
@Composable
internal fun AppSnackbarHost(state: SnackbarHostState) {
    SnackbarHost(state) { data -> MessageBar(data.visuals.message) }
}

/** Replaces the message on the screen. A long one stays long enough to be read. */
internal suspend fun SnackbarHostState.showText(message: String) {
    newestSnackbarData()?.dismiss()
    val millis = (message.length * MILLIS_PER_CHARACTER).coerceIn(SHORTEST_MILLIS, LONGEST_MILLIS)
    showSnackbar(message, duration = SnackbarDuration.Custom(millis))
}

@Composable
private fun MessageBar(message: String) {
    val colors = SnackbarDefaults.snackbarColors()
    val corner = SnackbarDefaults.CornerRadius
    Box(
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(SnackbarDefaults.OuterPadding)
            .dropShadow(RoundedCornerShape(corner), Shadow(radius = 10.dp, color = Color.Black, alpha = 0.1f))
            .squircleBackground(color = colors.containerColor, cornerRadius = corner)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(SnackbarDefaults.InsideMargin),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text = message, color = colors.contentColor, style = MiuixTheme.textStyles.body2)
    }
}
