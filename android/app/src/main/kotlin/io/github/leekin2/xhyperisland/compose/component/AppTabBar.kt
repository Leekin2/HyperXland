package io.github.leekin2.xhyperisland.compose.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leekin2.xhyperisland.compose.theme.UiGlassSettings
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class AppTabItem(
    val icon: ImageVector,
    val label: String,
)

/** Floating pill navigation bar sized to its items with frosted glass backdrop. */
@Composable
internal fun AppTabBar(
    items: List<AppTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop?,
    glassSettings: UiGlassSettings,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val isDark = isDarkTheme()
    val containerColor = MiuixTheme.colorScheme.surfaceContainer
    val borderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    val shadowColor = Color.Black.copy(alpha = if (isDark) 0.36f else 0.18f)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = BAR_OUTER_HORIZONTAL_PADDING)
            .padding(bottom = BAR_BOTTOM_MARGIN + navBottom),
        contentAlignment = Alignment.Center,
    ) {
        val maxItemWidth = ((maxWidth - BAR_INNER_PADDING * 2) / items.size).coerceAtLeast(MIN_TAB_WIDTH)
        val itemWidth = maxItemWidth.coerceAtMost(IDEAL_TAB_WIDTH)
        val surfaceModifier = if (backdrop != null) {
            Modifier.navigationBarBlur(
                backdrop = backdrop,
                color = containerColor,
                settings = glassSettings,
                shape = CircleShape,
            )
        } else {
            Modifier.background(containerColor, CircleShape)
        }

        Row(
            modifier = Modifier
                .shadow(
                    elevation = 10.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = shadowColor,
                    spotColor = shadowColor,
                )
                .clip(CircleShape)
                .then(surfaceModifier)
                .border(0.75.dp, borderColor, CircleShape)
                .height(BAR_HEIGHT)
                .padding(BAR_INNER_PADDING)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                AppTabPill(
                    item = item,
                    selected = index == selectedIndex,
                    enabled = enabled,
                    isDark = isDark,
                    onClick = { onSelect(index) },
                    modifier = Modifier
                        .width(itemWidth)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun AppTabPill(
    item: AppTabItem,
    selected: Boolean,
    enabled: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    val inactive = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val pillBackground by animateColorAsState(
        targetValue = if (selected) primary.copy(alpha = if (isDark) 0.18f else 0.12f) else Color.Transparent,
        animationSpec = tween(SELECTION_ANIM_MS),
        label = "tabPillBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) primary else inactive,
        animationSpec = tween(SELECTION_ANIM_MS),
        label = "tabPillContent",
    )
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(pillBackground, CircleShape)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(21.dp),
            )
            Text(
                text = item.label,
                color = contentColor,
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val BAR_HEIGHT = 60.dp
private val BAR_INNER_PADDING = 5.dp
private val BAR_OUTER_HORIZONTAL_PADDING = 12.dp
private val BAR_BOTTOM_MARGIN = 12.dp
private val IDEAL_TAB_WIDTH = 94.dp
private val MIN_TAB_WIDTH = 64.dp
private const val SELECTION_ANIM_MS = 160
