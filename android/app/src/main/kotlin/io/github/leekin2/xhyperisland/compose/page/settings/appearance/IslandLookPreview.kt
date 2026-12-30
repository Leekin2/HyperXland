package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Compact live preview of the island pill for ready-made looks.
 * Readable on both light and dark app surfaces.
 */
@Composable
internal fun IslandLookPreview(
    look: IslandLook,
    modifier: Modifier = Modifier,
) {
    val dark = isDarkTheme()
    val isGlass = look == IslandLook.SOFT_GLASS
    val isIosSized = look == IslandLook.IOS || look == IslandLook.SOFT_GLASS

    val pillHeight by animateDpAsState(
        targetValue = if (isIosSized) 40.dp else 34.dp,
        animationSpec = tween(220),
        label = "look_preview_height",
    )
    val pillRadius by animateDpAsState(
        targetValue = if (isIosSized) 20.dp else 17.dp,
        animationSpec = tween(220),
        label = "look_preview_radius",
    )
    val iconCorner by animateDpAsState(
        targetValue = if (isIosSized) 12.dp else 7.dp,
        animationSpec = tween(220),
        label = "look_preview_icon_corner",
    )

    val stageBrush = if (dark) {
        Brush.horizontalGradient(
            colors = listOf(Color(0xFF1A2233), Color(0xFF263047), Color(0xFF1C2736)),
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(Color(0xFFDCE8FF), Color(0xFFEDF2FA), Color(0xFFE1ECFF)),
        )
    }

    val pillBackground by animateColorAsState(
        targetValue = when {
            isGlass && dark -> Color(0xCC2C3444)
            isGlass && !dark -> Color(0xD9FFFFFF)
            else -> Color(0xFF0C0E12)
        },
        animationSpec = tween(220),
        label = "look_preview_bg",
    )
    val pillBorder by animateColorAsState(
        targetValue = when {
            isGlass && dark -> Color.White.copy(alpha = 0.28f)
            isGlass && !dark -> Color.White.copy(alpha = 0.90f)
            dark -> Color.White.copy(alpha = 0.14f)
            else -> Color.Black.copy(alpha = 0.12f)
        },
        animationSpec = tween(220),
        label = "look_preview_border",
    )
    val primaryTextColor by animateColorAsState(
        targetValue = if (isGlass && !dark) Color(0xFF111418) else Color.White,
        animationSpec = tween(220),
        label = "look_preview_text",
    )
    val secondaryTextColor by animateColorAsState(
        targetValue = if (isGlass && !dark) Color(0xFF424A57) else Color(0xFFD0D5DD),
        animationSpec = tween(220),
        label = "look_preview_subtext",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(stageBrush)
            .border(
                width = 0.75.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = 0.22f),
                shape = RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 16.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        val pillShape = RoundedCornerShape(pillRadius)
        Row(
            modifier = Modifier
                .widthIn(min = 216.dp, max = 300.dp)
                .height(pillHeight)
                .clip(pillShape)
                .background(pillBackground)
                .border(
                    width = if (isGlass) 1.dp else 0.75.dp,
                    color = pillBorder,
                    shape = pillShape,
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(iconCorner))
                        .background(Color(0xFF25D366)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.look_preview_sender),
                    color = primaryTextColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.look_preview_message),
                color = secondaryTextColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun lookShortLabel(look: IslandLook): String = stringResource(
    when (look) {
        IslandLook.HYPEROS -> R.string.look_plain
        IslandLook.IOS -> R.string.look_ios
        IslandLook.SOFT_GLASS -> R.string.look_soft_glass
        IslandLook.OWN -> R.string.look_own
    },
)

/** Static, lightweight mini-stage rendered inside each ready-made look card. */
@Composable
internal fun LookPresetMiniStage(
    look: IslandLook,
    modifier: Modifier = Modifier,
) {
    val dark = isDarkTheme()
    val primary = MiuixTheme.colorScheme.primary
    val stageBrush = when (look) {
        IslandLook.HYPEROS -> if (dark) {
            Brush.linearGradient(listOf(Color(0xFF1B2336), Color(0xFF241D35)))
        } else {
            Brush.linearGradient(listOf(Color(0xFFDCE8FF), Color(0xFFEFE8FF)))
        }
        IslandLook.IOS -> if (dark) {
            Brush.linearGradient(listOf(Color(0xFF1A2438), Color(0xFF192B34)))
        } else {
            Brush.linearGradient(listOf(Color(0xFFE2EDFF), Color(0xFFDCEFF7)))
        }
        IslandLook.SOFT_GLASS -> if (dark) {
            Brush.linearGradient(listOf(Color(0xFF274472), Color(0xFF43326E), Color(0xFF224C4A)))
        } else {
            Brush.linearGradient(listOf(Color(0xFF98C2FF), Color(0xFFC7B2FF), Color(0xFFA6E3D7)))
        }
        IslandLook.OWN -> if (dark) {
            Brush.linearGradient(listOf(Color(0xFF22252C), Color(0xFF2A2E37)))
        } else {
            Brush.linearGradient(listOf(Color(0xFFE9ECF2), Color(0xFFDDE3EE)))
        }
    }
    val isGlass = look == IslandLook.SOFT_GLASS
    val pillHeight = if (look == IslandLook.HYPEROS) 26.dp else 32.dp
    val pillRadius = pillHeight / 2
    val pillBg = when {
        isGlass && dark -> Color(0xC2262E42)
        isGlass && !dark -> Color(0xC2FFFFFF)
        else -> Color(0xFF0B0D11)
    }
    val pillBorder = when {
        isGlass && dark -> Color.White.copy(alpha = 0.34f)
        isGlass && !dark -> Color.White.copy(alpha = 0.94f)
        look == IslandLook.OWN -> primary.copy(alpha = 0.85f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val barPrimary = if (isGlass && !dark) Color(0xD9111318) else Color(0xEBFFFFFF)
    val barSecondary = if (isGlass && !dark) Color(0x73111318) else Color(0x88FFFFFF)
    val dotColor = if (look == IslandLook.OWN) primary else Color(0xFF25D366)
    val dotShape = if (look == IslandLook.HYPEROS) RoundedCornerShape(4.dp) else CircleShape

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(74.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(stageBrush),
        contentAlignment = Alignment.Center,
    ) {
        val pillShape = RoundedCornerShape(pillRadius)
        Row(
            modifier = Modifier
                .widthIn(min = 112.dp, max = 148.dp)
                .fillMaxWidth(0.84f)
                .height(pillHeight)
                .clip(pillShape)
                .background(pillBg, pillShape)
                .border(if (isGlass || look == IslandLook.OWN) 1.25.dp else 0.75.dp, pillBorder, pillShape)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (look == IslandLook.HYPEROS) 13.dp else 15.dp)
                    .clip(dotShape)
                    .background(dotColor, dotShape),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(barPrimary, CircleShape),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(barSecondary, CircleShape),
                )
            }
        }
    }
}
