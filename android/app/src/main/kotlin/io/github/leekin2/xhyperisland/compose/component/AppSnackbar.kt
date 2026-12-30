package io.github.leekin2.xhyperisland.compose.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.SnackbarDefaults
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val SHORTEST_MILLIS = 4_000L
private const val LONGEST_MILLIS = 10_000L
private const val MILLIS_PER_CHARACTER = 60L

/** Miuix cuts a message off after two lines, which is too short for many languages. This shows all of it. */
@Composable
internal fun AppSnackbarHost(state: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    SnackbarHost(state) { data ->
        MessageBar(
            message = data.visuals.message,
            actionLabel = data.visuals.actionLabel,
            onAction = { scope.launch { data.performAction() } },
        )
    }
}

/** Replaces the message on the screen. A long one stays long enough to be read. */
internal suspend fun SnackbarHostState.showText(message: String) {
    newestSnackbarData()?.dismiss()
    val millis = (message.length * MILLIS_PER_CHARACTER).coerceIn(SHORTEST_MILLIS, LONGEST_MILLIS)
    showSnackbar(message, duration = SnackbarDuration.Custom(millis))
}

/** Shows a short bottom bar with a single action button (e.g. restart System UI). */
internal suspend fun SnackbarHostState.showAction(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    newestSnackbarData()?.dismiss()
    val result = showSnackbar(
        message = message,
        actionLabel = actionLabel,
        duration = SnackbarDuration.Custom(6_500L),
    )
    if (result == SnackbarResult.ActionPerformed) {
        onAction()
    }
}

@Composable
private fun MessageBar(
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    val colors = SnackbarDefaults.snackbarColors()
    val corner = SnackbarDefaults.CornerRadius
    Row(
        modifier = Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(SnackbarDefaults.OuterPadding)
            .dropShadow(RoundedCornerShape(corner), Shadow(radius = 10.dp, color = Color.Black, alpha = 0.1f))
            .squircleBackground(color = colors.containerColor, cornerRadius = corner)
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(SnackbarDefaults.InsideMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = message,
            color = colors.contentColor,
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier.weight(1f),
        )
        if (!actionLabel.isNullOrBlank()) {
            Text(
                text = actionLabel,
                color = MiuixTheme.colorScheme.primary,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
