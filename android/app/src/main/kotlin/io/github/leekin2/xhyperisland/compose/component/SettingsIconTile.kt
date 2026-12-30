package io.github.leekin2.xhyperisland.compose.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Single definition for all colored settings icon tiles across light and dark themes. */
internal enum class SettingsTileTone(
    val lightColor: Color,
    val darkColor: Color,
) {
    Appearance(Color(0xFF6D5DF6), Color(0xFF7B6DF8)),
    Messages(Color(0xFF22B07D), Color(0xFF27BA85)),
    WhenShown(Color(0xFFF08C2E), Color(0xFFF2963D)),
    Filters(Color(0xFFE5566D), Color(0xFFEA6379)),
    MoreIslands(Color(0xFF2F7BFF), Color(0xFF3E86FF)),
    Advanced(Color(0xFF7A828E), Color(0xFF6B7380)),
    Theme(Color(0xFF14A3B8), Color(0xFF1CB0C5)),
    Language(Color(0xFF4B7BEC), Color(0xFF5A88F0)),
    Backup(Color(0xFF5F9E4A), Color(0xFF67A851)),
    StatusReport(Color(0xFF8A6FD1), Color(0xFF967CDA)),
    About(Color(0xFF9AA1AB), Color(0xFF7B828C)),
}

@Composable
internal fun SettingsIconTile(
    icon: ImageVector,
    tone: SettingsTileTone,
    modifier: Modifier = Modifier,
) {
    val bg = if (isDarkTheme()) tone.darkColor else tone.lightColor
    Box(
        modifier = modifier
            .size(TILE_SIZE)
            .clip(TileShape)
            .background(bg, TileShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(TILE_ICON_SIZE),
        )
    }
}

@Composable
internal fun SettingsTileActionWithArrow(
    title: String,
    icon: ImageVector,
    tone: SettingsTileTone,
    summary: String? = null,
    singleLineSummary: Boolean = false,
    endValue: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val startSlot: @Composable () -> Unit = {
        SettingsIconTile(
            icon = icon,
            tone = tone,
            modifier = Modifier.padding(end = 14.dp),
        )
    }
    val endSlot: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!endValue.isNullOrEmpty()) {
                Text(
                    text = endValue,
                    modifier = Modifier.padding(end = 8.dp),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = MiuixIcons.Symbol.Next.imageVector,
                contentDescription = null,
                modifier = Modifier.size(width = 10.dp, height = 16.dp),
                tint = if (enabled) {
                    MiuixTheme.colorScheme.onSurfaceVariantActions
                } else {
                    MiuixTheme.colorScheme.disabledOnSurface
                },
            )
        }
    }
    if (singleLineSummary && summary != null) {
        BasicComponent(
            startAction = startSlot,
            endActions = { endSlot() },
            insideMargin = SettingsItemMargin,
            enabled = enabled,
            onClick = onClick,
        ) {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = if (enabled) {
                    MiuixTheme.colorScheme.onSurface
                } else {
                    MiuixTheme.colorScheme.disabledOnSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = if (enabled) {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                } else {
                    MiuixTheme.colorScheme.disabledOnSecondaryVariant
                },
                maxLines = tileTextLines(),
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        BasicComponent(
            title = title,
            summary = summary,
            startAction = startSlot,
            endActions = { endSlot() },
            insideMargin = SettingsItemMargin,
            enabled = enabled,
            onClick = onClick,
        )
    }
}

private val TILE_SIZE = 30.dp
private val TILE_ICON_SIZE = 18.dp
private val TileShape = RoundedCornerShape(9.dp)

/** Single-row settings entry with a colored icon, short summary, direct switch, and tap-to-open detail. */
@Composable
internal fun SettingsTileSwitchRow(
    title: String,
    icon: ImageVector,
    tone: SettingsTileTone,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    BasicComponent(
        startAction = {
            SettingsIconTile(
                icon = icon,
                tone = tone,
                modifier = Modifier.padding(end = 14.dp),
            )
        },
        endActions = {
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
            )
        },
        insideMargin = SettingsItemMargin,
        enabled = enabled,
        onClick = onClick,
    ) {
        Text(
            text = title,
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            fontWeight = FontWeight.Medium,
            color = if (enabled) {
                MiuixTheme.colorScheme.onSurface
            } else {
                MiuixTheme.colorScheme.disabledOnSurface
            },
            maxLines = tileTextLines(),
            overflow = TextOverflow.Ellipsis,
        )
        if (!summary.isNullOrBlank()) {
            Text(
                text = summary,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = if (enabled) {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                } else {
                    MiuixTheme.colorScheme.disabledOnSecondaryVariant
                },
                maxLines = tileTextLines(),
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One tidy line at normal text sizes; with large system text a second line instead of a cut. */
@Composable
private fun tileTextLines(): Int = if (LocalDensity.current.fontScale > 1.15f) 2 else 1
