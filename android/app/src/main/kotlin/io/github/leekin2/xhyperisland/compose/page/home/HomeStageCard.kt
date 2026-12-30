package io.github.leekin2.xhyperisland.compose.page.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.LimitedFontScale
import io.github.leekin2.xhyperisland.compose.component.LocalWallpaperCardBackdrop
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.IslandLook
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomeStatusPill(
    kind: HomeStatusKind,
    modifier: Modifier = Modifier,
) {
    if (kind == HomeStatusKind.Unknown) return
    val isDark = isDarkTheme()
    val (dotColor, bgColor, textColor, labelRes) = when (kind) {
        HomeStatusKind.Working -> StatusPillPalette(
            dot = if (isDark) StatusWorkingDotDark else StatusWorkingDotLight,
            bg = if (isDark) StatusWorkingBgDark else StatusWorkingBgLight,
            text = if (isDark) StatusWorkingDotDark else StatusWorkingTextLight,
            labelRes = R.string.home_status_working,
        )
        HomeStatusKind.Standby -> StatusPillPalette(
            dot = StatusStandbyDot,
            bg = if (isDark) StatusStandbyBgDark else StatusStandbyBgLight,
            text = if (isDark) StatusStandbyTextDark else StatusStandbyTextLight,
            labelRes = R.string.home_status_standby,
        )
        HomeStatusKind.Inactive -> StatusPillPalette(
            dot = StatusInactiveDot,
            bg = if (isDark) StatusInactiveBgDark else StatusInactiveBgLight,
            text = if (isDark) StatusInactiveTextDark else StatusInactiveTextLight,
            labelRes = R.string.home_status_inactive,
        )
        HomeStatusKind.Unknown -> return
    }
    LimitedFontScale(PILL_MAX_FONT_SCALE) {
        Row(
            modifier = modifier
                .clip(CircleShape)
                .background(bgColor, CircleShape)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor, CircleShape),
            )
            Text(
                text = stringResource(labelRes),
                color = textColor,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeStageCard(
    decision: HomeStatusDecision,
    look: IslandLook,
    lookLabel: String,
    appsPreview: HomeAppsPreview,
    appIcons: Map<String, ImageBitmap?>,
    onOpenApps: () -> Unit,
    onSendTest: () -> Unit,
    onCustomTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isDarkTheme()
    val hasGlassWallpaper = LocalWallpaperCardBackdrop.current != null
    val isWorking = decision.kind == HomeStatusKind.Working
    var expanded by rememberSaveable { mutableStateOf(true) }

    val stageStart = if (isDark) StageStartDark else StageStartLight
    val stageEnd = if (isDark) StageEndDark else StageEndLight
    val stageAlpha = if (hasGlassWallpaper) 0.82f else 1f
    val stageShape = RoundedCornerShape(26.dp)
    val cardBorderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    val statusText = when (decision.kind) {
        HomeStatusKind.Working -> stringResource(R.string.home_status_working)
        HomeStatusKind.Standby -> stringResource(R.string.home_status_standby)
        HomeStatusKind.Inactive -> stringResource(R.string.home_status_inactive)
        HomeStatusKind.Unknown -> stringResource(R.string.app_name)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(stageShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        stageStart.copy(alpha = stageAlpha),
                        stageEnd.copy(alpha = stageAlpha),
                    ),
                ),
            )
            .border(0.75.dp, cardBorderColor, stageShape)
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StagePhonePreview(
            isDark = isDark,
            isWorking = isWorking,
            look = look,
            lookLabel = lookLabel,
            expanded = expanded,
            onToggleExpand = { expanded = !expanded },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = statusText },
        )

        StageActionFooter(
            decision = decision,
            appsPreview = appsPreview,
            appIcons = appIcons,
            isDark = isDark,
            onOpenApps = onOpenApps,
            onSendTest = onSendTest,
            onCustomTest = onCustomTest,
        )
    }
}

@Composable
private fun StagePhonePreview(
    isDark: Boolean,
    isWorking: Boolean,
    look: IslandLook,
    lookLabel: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sender = stringResource(R.string.home_stage_sample_sender)
    val message = stringResource(R.string.home_stage_sample_message)
    val replyLabel = stringResource(R.string.home_stage_sample_reply)
    val tapHint = stringResource(R.string.home_stage_tap_hint)
    val avatarInitial = remember(sender) {
        sender.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "D"
    }
    val phoneSurface = if (isDark) PhoneSurfaceDark else MiuixTheme.colorScheme.background
    val phoneBorder = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)
    val statusTextColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val phoneShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 16.dp, bottomEnd = 16.dp)

    BoxWithConstraints(
        modifier = modifier
            .then(
                if (!isDark) {
                    Modifier.shadow(
                        elevation = 6.dp,
                        shape = phoneShape,
                        clip = false,
                        ambientColor = PhoneShadowColor,
                        spotColor = PhoneShadowColor,
                    )
                } else {
                    Modifier
                },
            )
            .clip(phoneShape)
            .background(phoneSurface, phoneShape)
            .border(1.dp, phoneBorder, phoneShape)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleExpand,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val narrow = maxWidth < 260.dp
        LimitedFontScale(STAGE_MAX_FONT_SCALE) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = SAMPLE_CLOCK,
                        color = statusTextColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = SAMPLE_BATTERY,
                        color = statusTextColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                if (!isWorking && !expanded) {
                    IdleCompactPill(isDark = isDark)
                } else if (expanded) {
                    ExpandedIslandPreview(
                        look = look,
                        isDark = isDark,
                        narrow = narrow,
                        avatarInitial = avatarInitial,
                        sender = sender,
                        message = message,
                        replyLabel = replyLabel,
                    )
                } else {
                    CompactIslandPreview(
                        look = look,
                        isDark = isDark,
                        avatarInitial = avatarInitial,
                        sender = sender,
                        message = message,
                    )
                }

                Text(
                    text = "$lookLabel · $tapHint",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private data class IslandSurfaceColors(
    val background: Color,
    val border: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val iconRadius: Dp,
)

@Composable
private fun islandPreviewColors(look: IslandLook, isDark: Boolean): IslandSurfaceColors {
    val primary = MiuixTheme.colorScheme.primary
    return when (look) {
        IslandLook.SOFT_GLASS -> if (isDark) {
            IslandSurfaceColors(
                background = Color(0xD92B3447),
                border = Color.White.copy(alpha = 0.24f),
                primaryText = Color.White,
                secondaryText = Color(0xFFCED5E2),
                iconRadius = 18.dp,
            )
        } else {
            IslandSurfaceColors(
                background = Color(0xF2F7FAFF),
                border = Color(0x24143266),
                primaryText = Color(0xFF11141A),
                secondaryText = Color(0xFF5A6373),
                iconRadius = 18.dp,
            )
        }
        IslandLook.IOS -> IslandSurfaceColors(
            background = Color(0xFF0A0C10),
            border = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f),
            primaryText = Color.White,
            secondaryText = IslandSecondaryText,
            iconRadius = 18.dp,
        )
        IslandLook.OWN -> IslandSurfaceColors(
            background = Color(0xFF0C0E14),
            border = primary.copy(alpha = 0.7f),
            primaryText = Color.White,
            secondaryText = IslandSecondaryText,
            iconRadius = 12.dp,
        )
        IslandLook.HYPEROS -> IslandSurfaceColors(
            background = Color(0xFF0A0C10),
            border = if (isDark) DarkPillBorder else Color.Black.copy(alpha = 0.10f),
            primaryText = Color.White,
            secondaryText = IslandSecondaryText,
            iconRadius = 8.dp,
        )
    }
}

@Composable
private fun IdleCompactPill(isDark: Boolean) {
    Box(
        modifier = Modifier
            .width(104.dp)
            .height(34.dp)
            .clip(CircleShape)
            .background(Color.Black, CircleShape)
            .then(if (isDark) Modifier.border(1.dp, DarkPillBorder, CircleShape) else Modifier),
    )
}

@Composable
private fun CompactIslandPreview(
    look: IslandLook,
    isDark: Boolean,
    avatarInitial: String,
    sender: String,
    message: String,
) {
    val colors = islandPreviewColors(look, isDark)
    val pillHeight = if (look == IslandLook.HYPEROS) 34.dp else 40.dp
    Row(
        modifier = Modifier
            .fillMaxWidth(0.9f)
            .height(pillHeight)
            .clip(CircleShape)
            .background(colors.background, CircleShape)
            .border(1.dp, colors.border, CircleShape)
            .padding(start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SampleAvatar(
            initial = avatarInitial,
            size = 24.dp,
            cornerRadius = if (look == IslandLook.HYPEROS) 7.dp else 12.dp,
            fontSizeSp = 11f,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = sender,
            color = colors.primaryText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = message,
            color = colors.secondaryText,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ExpandedIslandPreview(
    look: IslandLook,
    isDark: Boolean,
    narrow: Boolean,
    avatarInitial: String,
    sender: String,
    message: String,
    replyLabel: String,
) {
    val colors = islandPreviewColors(look, isDark)
    val cardShape = RoundedCornerShape(if (look == IslandLook.HYPEROS) 18.dp else 22.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.background, cardShape)
            .border(1.dp, colors.border, cardShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SampleAvatar(
            initial = avatarInitial,
            size = 34.dp,
            cornerRadius = colors.iconRadius,
            fontSizeSp = 14f,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sender,
                color = colors.primaryText,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = message,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!narrow) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.primary)
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = replyLabel,
                    color = MiuixTheme.colorScheme.onPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StageActionFooter(
    decision: HomeStatusDecision,
    appsPreview: HomeAppsPreview,
    appIcons: Map<String, ImageBitmap?>,
    isDark: Boolean,
    onOpenApps: () -> Unit,
    onSendTest: () -> Unit,
    onCustomTest: () -> Unit,
) {
    val hasApps = appsPreview.count > 0
    val appsLabel = if (hasApps) {
        pluralStringResource(R.plurals.home_apps_count, appsPreview.count, appsPreview.count)
    } else {
        stringResource(R.string.home_apps_empty_title)
    }
    val chipBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.72f)
    val chipBorder = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
    val tryActionLabel = stringResource(R.string.home_stage_action_try)
    val customTestLabel = stringResource(R.string.custom_test_notification)

    LimitedFontScale(FOOTER_MAX_FONT_SCALE) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenApps)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(chipBg, CircleShape)
                        .border(0.75.dp, chipBorder, CircleShape)
                        .padding(
                            start = if (hasApps && appsPreview.previewPackages.isNotEmpty()) 6.dp else 12.dp,
                            end = 10.dp,
                            top = 6.dp,
                            bottom = 6.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (hasApps && appsPreview.previewPackages.isNotEmpty()) {
                        CompactStackedAppIcons(
                            packages = appsPreview.previewPackages,
                            icons = appIcons,
                        )
                    }
                    Text(
                        text = appsLabel,
                        color = MiuixTheme.colorScheme.onSurface,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = MiuixIcons.Symbol.Next.imageVector,
                        contentDescription = null,
                        modifier = Modifier.size(width = 8.dp, height = 13.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }

            if (decision.showTestAction) {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = tryActionLabel,
                            onLongClickLabel = customTestLabel,
                            onClick = onSendTest,
                            onLongClick = onCustomTest,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.primary, CircleShape)
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.home_try),
                            color = MiuixTheme.colorScheme.onPrimary,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactStackedAppIcons(
    packages: List<String>,
    icons: Map<String, ImageBitmap?>,
) {
    val borderColor = MiuixTheme.colorScheme.surfaceContainer
    val placeholderColor = MiuixTheme.colorScheme.secondaryContainer
    val iconShape = RoundedCornerShape(7.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy((-6).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        packages.forEach { pkg ->
            val bitmap = icons[pkg]
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .border(1.5.dp, borderColor, iconShape)
                    .padding(1.5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(placeholderColor),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun SampleAvatar(
    initial: String,
    size: Dp,
    cornerRadius: Dp,
    fontSizeSp: Float,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(listOf(AvatarStart, AvatarEnd)),
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = Color.White,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private data class StatusPillPalette(
    val dot: Color,
    val bg: Color,
    val text: Color,
    val labelRes: Int,
)

private const val SAMPLE_CLOCK = "09:41"
private const val SAMPLE_BATTERY = "92"
private const val STAGE_MAX_FONT_SCALE = 1.15f
private const val FOOTER_MAX_FONT_SCALE = 1.35f
private const val PILL_MAX_FONT_SCALE = 1.35f

private val StageStartLight = Color(0xFFDCE7FF)
private val StageEndLight = Color(0xFFECE9FE)
private val StageStartDark = Color(0xFF162038)
private val StageEndDark = Color(0xFF1E1832)
private val PhoneSurfaceDark = Color(0xFF0F1116)
private val PhoneShadowColor = Color(0x221E2850)
private val DarkPillBorder = Color(0xFF2C2E33)
private val IslandSecondaryText = Color(0xFFB9BDC4)
private val AvatarStart = Color(0xFF6CE0A7)
private val AvatarEnd = Color(0xFF1E9E63)
private val StatusWorkingDotLight = Color(0xFF1FB155)
private val StatusWorkingDotDark = Color(0xFF2BD469)
private val StatusWorkingTextLight = Color(0xFF127A3B)
private val StatusWorkingBgLight = Color(0x221FB155)
private val StatusWorkingBgDark = Color(0x282BD469)
private val StatusStandbyDot = Color(0xFFF0A020)
private val StatusStandbyTextLight = Color(0xFF9A5B00)
private val StatusStandbyTextDark = Color(0xFFFFCA6B)
private val StatusStandbyBgLight = Color(0x24F0A020)
private val StatusStandbyBgDark = Color(0x29F0A020)
private val StatusInactiveDot = Color(0xFFE5484D)
private val StatusInactiveTextLight = Color(0xFFB4232C)
private val StatusInactiveTextDark = Color(0xFFFF8086)
private val StatusInactiveBgLight = Color(0x20E5484D)
private val StatusInactiveBgDark = Color(0x29E5484D)
