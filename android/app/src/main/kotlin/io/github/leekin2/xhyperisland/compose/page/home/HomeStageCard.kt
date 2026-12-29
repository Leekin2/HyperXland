package io.github.leekin2.xhyperisland.compose.page.home

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.util.lerp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.LimitedFontScale
import io.github.leekin2.xhyperisland.compose.component.LocalPageActive
import io.github.leekin2.xhyperisland.compose.component.LocalWallpaperCardBackdrop
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeStageCard(
    decision: HomeStatusDecision,
    onSendTest: () -> Unit,
    onCustomTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = isDarkTheme()
    val pageActive = LocalPageActive.current
    val hasGlassWallpaper = LocalWallpaperCardBackdrop.current != null
    val animEnabled = remember(context) { isAnimatorEnabled(context) }

    var introPlayed by rememberSaveable { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val isWorking = decision.kind == HomeStatusKind.Working

    val introProgress = remember { Animatable(if (!animEnabled || introPlayed) 1f else 0f) }
    val expandProgress = remember { Animatable(0f) }

    LaunchedEffect(pageActive, isWorking, animEnabled) {
        if (!isWorking) {
            expanded = false
            expandProgress.snapTo(0f)
            return@LaunchedEffect
        }
        if (!pageActive) {
            expanded = false
            expandProgress.snapTo(0f)
            return@LaunchedEffect
        }
        if (!introPlayed) {
            introPlayed = true
            if (animEnabled) {
                introProgress.snapTo(0f)
                delay(INTRO_START_DELAY_MS)
                introProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                )
            } else {
                introProgress.snapTo(1f)
            }
        } else if (introProgress.value < 1f) {
            introProgress.snapTo(1f)
        }
    }

    LaunchedEffect(pageActive, expanded, animEnabled) {
        if (!pageActive) {
            expanded = false
            expandProgress.snapTo(0f)
            return@LaunchedEffect
        }
        if (expanded) {
            if (animEnabled) {
                expandProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                )
            } else {
                expandProgress.snapTo(1f)
            }
            delay(EXPANDED_HOLD_MS)
            expanded = false
        } else {
            if (animEnabled) {
                expandProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
                )
            } else {
                expandProgress.snapTo(0f)
            }
        }
    }

    fun triggerTry() {
        if (expanded) return
        expanded = true
        onSendTest()
    }

    val stageStart = if (isDark) StageStartDark else StageStartLight
    val stageEnd = if (isDark) StageEndDark else StageEndLight
    val stageAlpha = if (hasGlassWallpaper) 0.82f else 1f
    val statusText = when (decision.kind) {
        HomeStatusKind.Working -> stringResource(R.string.home_status_working)
        HomeStatusKind.Standby -> stringResource(R.string.home_status_standby)
        HomeStatusKind.Inactive -> stringResource(R.string.home_status_inactive)
        HomeStatusKind.Unknown -> ""
    }
    val tryActionLabel = stringResource(R.string.home_stage_action_try)
    val customTestLabel = stringResource(R.string.custom_test_notification)
    val cardDescription = if (statusText.isNotEmpty()) statusText else stringResource(R.string.app_name)
    val stageShape = RoundedCornerShape(28.dp)
    val cardBorderColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 196.dp)
            .clip(stageShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        stageStart.copy(alpha = stageAlpha),
                        stageEnd.copy(alpha = stageAlpha),
                    ),
                ),
            )
            .then(
                if (hasGlassWallpaper) Modifier.border(0.75.dp, cardBorderColor, stageShape) else Modifier,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = cardDescription
            }
            .combinedClickable(
                enabled = decision.showTestAction,
                onClickLabel = tryActionLabel,
                onLongClickLabel = customTestLabel,
                onClick = ::triggerTry,
                onLongClick = onCustomTest,
            ),
    ) {
        Box(modifier = Modifier.fillMaxWidth().heightIn(min = 196.dp)) {
            // Decorative phone illustration is hidden from screen readers; the card describes status and actions.
            StagePhonePreview(
                isDark = isDark,
                isWorking = isWorking,
                introProgress = { introProgress.value },
                expandProgress = { expandProgress.value },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .align(Alignment.TopCenter)
                    .clearAndSetSemantics {},
            )
            StageStatusFooter(
                decision = decision,
                statusText = statusText,
                fadeColor = stageEnd.copy(alpha = stageAlpha),
                onTry = ::triggerTry,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun StagePhonePreview(
    isDark: Boolean,
    isWorking: Boolean,
    introProgress: () -> Float,
    expandProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val sender = stringResource(R.string.home_stage_sample_sender)
    val message = stringResource(R.string.home_stage_sample_message)
    val replyLabel = stringResource(R.string.home_stage_sample_reply)
    val avatarInitial = remember(sender) {
        sender.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "D"
    }
    val phoneSurface = if (isDark) PhoneSurfaceDark else MiuixTheme.colorScheme.background
    val phoneBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    val statusTextColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val phoneShape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp)

    BoxWithConstraints(
        modifier = modifier.padding(top = 20.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val phoneWidth = (maxWidth - 32.dp).coerceIn(220.dp, 340.dp)
        Box(
            modifier = Modifier
                .width(phoneWidth)
                .fillMaxSize(),
        ) {
            // Static phone shell stays on its own layer so island animations do not invalidate the drop shadow.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (!isDark) {
                            Modifier.shadow(
                                elevation = 8.dp,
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
                    .border(1.dp, phoneBorder, phoneShape),
            )
            LimitedFontScale(STAGE_MAX_FONT_SCALE) {
                // Equal slots keep the pill under the camera; a real Row keeps it off the texts and mirrors in RTL.
                val sideSlot = with(LocalDensity.current) { STAGE_SIDE_SLOT.toDp() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = SAMPLE_CLOCK,
                        modifier = Modifier.width(sideSlot),
                        color = statusTextColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isWorking) {
                            RestingIslandPill(
                                avatarInitial = avatarInitial,
                                sender = sender,
                                message = message,
                                isDark = isDark,
                                introProgress = introProgress,
                                expandProgress = expandProgress,
                            )
                        } else {
                            IdleCompactPill(
                                isDark = isDark,
                                expandProgress = expandProgress,
                            )
                        }
                    }
                    Text(
                        text = SAMPLE_BATTERY,
                        modifier = Modifier.width(sideSlot),
                        color = statusTextColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                ExpandedIslandCard(
                    avatarInitial = avatarInitial,
                    sender = sender,
                    message = message,
                    replyLabel = replyLabel,
                    isDark = isDark,
                    cardWidth = (phoneWidth - 24.dp).coerceAtLeast(196.dp),
                    expandProgress = expandProgress,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun IdleCompactPill(
    isDark: Boolean,
    expandProgress: () -> Float,
) {
    Box(
        modifier = Modifier
            .graphicsLayer {
                alpha = (1f - expandProgress() * 2.2f).coerceIn(0f, 1f)
            }
            .width(96.dp)
            .height(32.dp)
            .clip(CircleShape)
            .background(Color.Black, CircleShape)
            .then(
                if (isDark) Modifier.border(1.dp, DarkPillBorder, CircleShape) else Modifier,
            ),
    )
}

@Composable
private fun RestingIslandPill(
    avatarInitial: String,
    sender: String,
    message: String,
    isDark: Boolean,
    introProgress: () -> Float,
    expandProgress: () -> Float,
) {
    Box(
        modifier = Modifier
            .graphicsLayer {
                alpha = (1f - expandProgress() * 2.2f).coerceIn(0f, 1f)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0))
                val minCompactPx = COMPACT_PILL_WIDTH.roundToPx().coerceAtMost(constraints.maxWidth)
                val fullWidth = placeable.width.coerceAtLeast(minCompactPx)
                val progress = introProgress().coerceIn(0f, 1.08f)
                val currentWidth = lerp(minCompactPx.toFloat(), fullWidth.toFloat(), progress)
                    .roundToInt()
                    .coerceIn(minCompactPx, constraints.maxWidth)
                layout(currentWidth, placeable.height) {
                    placeable.place((currentWidth - placeable.width) / 2, 0)
                }
            }
            .height(32.dp)
            .clip(CircleShape)
            .background(Color.Black, CircleShape)
            .then(
                if (isDark) Modifier.border(1.dp, DarkPillBorder, CircleShape) else Modifier,
            )
            .padding(start = 5.dp, end = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.graphicsLayer {
                alpha = ((introProgress() - 0.25f) / 0.75f).coerceIn(0f, 1f)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SampleAvatar(initial = avatarInitial, size = 22.dp, fontSizeSp = 11f)
            Spacer(Modifier.width(7.dp))
            Text(
                text = sender,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                color = IslandSecondaryText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun ExpandedIslandCard(
    avatarInitial: String,
    sender: String,
    message: String,
    replyLabel: String,
    isDark: Boolean,
    cardWidth: Dp,
    expandProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val cardShape = RoundedCornerShape(26.dp)
    Row(
        modifier = modifier
            .width(cardWidth)
            .graphicsLayer {
                val p = expandProgress().coerceIn(0f, 1.08f)
                alpha = p.coerceIn(0f, 1f)
                scaleX = lerp(0.72f, 1f, p)
                scaleY = lerp(0.55f, 1f, p)
                transformOrigin = TransformOrigin(0.5f, 0f)
            }
            .clip(cardShape)
            .background(Color.Black, cardShape)
            .then(
                if (isDark) Modifier.border(1.dp, DarkPillBorder, cardShape) else Modifier,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SampleAvatar(initial = avatarInitial, size = 36.dp, fontSizeSp = 15f)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sender,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = message,
                color = IslandSecondaryText,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(ReplyChipBackground)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = replyLabel,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun SampleAvatar(
    initial: String,
    size: Dp,
    fontSizeSp: Float,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(listOf(AvatarStart, AvatarEnd)),
                CircleShape,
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

@Composable
private fun StageStatusFooter(
    decision: HomeStatusDecision,
    statusText: String,
    fadeColor: Color,
    onTry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (decision.kind) {
        HomeStatusKind.Working -> StatusWorkingDot
        HomeStatusKind.Standby -> StatusStandbyDot
        HomeStatusKind.Inactive -> StatusInactiveDot
        HomeStatusKind.Unknown -> Color.Transparent
    }
    LimitedFontScale(FOOTER_MAX_FONT_SCALE) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.35f to fadeColor,
                        1f to fadeColor,
                    ),
                )
                .padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (decision.kind != HomeStatusKind.Unknown) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor, CircleShape),
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = statusText,
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (decision.showTestAction) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                role = Role.Button,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onTry,
                            )
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.home_try),
                            color = MiuixTheme.colorScheme.primary,
                            style = MiuixTheme.textStyles.headline1,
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

private fun isAnimatorEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
}.getOrDefault(true)

private const val SAMPLE_CLOCK = "09:41"
private const val SAMPLE_BATTERY = "92"
private const val INTRO_START_DELAY_MS = 150L
private const val EXPANDED_HOLD_MS = 2_200L
private const val STAGE_MAX_FONT_SCALE = 1.15f
private const val FOOTER_MAX_FONT_SCALE = 1.35f
private val STAGE_SIDE_SLOT = 36.sp
private val COMPACT_PILL_WIDTH = 92.dp

private val StageStartLight = Color(0xFFE6ECF9)
private val StageEndLight = Color(0xFFF2EFFB)
private val StageStartDark = Color(0xFF1A2130)
private val StageEndDark = Color(0xFF211C30)
private val PhoneSurfaceDark = Color(0xFF15171C)
private val PhoneShadowColor = Color(0x281E2850)
private val DarkPillBorder = Color(0xFF2C2E33)
private val IslandSecondaryText = Color(0xFFB9BDC4)
private val ReplyChipBackground = Color(0xFF24262B)
private val AvatarStart = Color(0xFF7DD3A8)
private val AvatarEnd = Color(0xFF2EA36B)
private val StatusWorkingDot = Color(0xFF21B35B)
private val StatusStandbyDot = Color(0xFFF0A020)
private val StatusInactiveDot = Color(0xFFE5484D)
