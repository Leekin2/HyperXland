package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.LimitedFontScale
import io.github.leekin2.xhyperisland.compose.component.PageTabRow
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class AppearanceSection {
    Size,
    Background,
    TextAndIcons,
    EffectsAndMore,
    Text,
    Icon,
    Outline,
    Animation,
    MoreUi,
}

@Composable
internal fun AppearanceOverviewPage(
    prefs: FlutterPrefsRepository,
    onOpenSection: (AppearanceSection) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var look by remember(prefs) { mutableStateOf(prefs.look(context)) }
    var hasOwn by remember(prefs) { mutableStateOf(prefs.hasOwnLook()) }
    DisposableEffect(prefs) {
        val stop = prefs.addChangeListener { key ->
            if (key == KEY_OWN_LOOK) hasOwn = prefs.hasOwnLook()
            else if (key in ALL_LOOK_WATCHED_KEYS) look = prefs.look(context)
        }
        onDispose(stop)
    }

    AppearanceDetailPage(title = stringResource(R.string.island_appearance), onBack = onBack) {
        item(key = "look_presets_grid") {
            SectionTitle(stringResource(R.string.look_title))
            LookPresetsGrid(
                looks = IslandLook.entries,
                selectedLook = look,
                onSelect = { choice ->
                    // Nothing saved yet: the card leads to where own sizes are set.
                    if (choice == IslandLook.OWN && look != IslandLook.OWN && !hasOwn) {
                        onOpenSection(AppearanceSection.Size)
                    } else {
                        prefs.chooseLook(context, choice)
                    }
                },
            )
        }
        item(key = "island_layout") {
            SectionTitle(stringResource(R.string.island_behavior_section))
            IslandLayoutSection(prefs)
        }
        item(key = "fine_tuning") {
            SectionTitle(stringResource(R.string.appearance_fine_tuning))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(
                    title = stringResource(R.string.appearance_size_position),
                    summary = stringResource(R.string.appearance_size_summary),
                ) { onOpenSection(AppearanceSection.Size) }
                SettingsActionWithArrow(
                    title = stringResource(R.string.appearance_background_glass),
                    summary = stringResource(R.string.appearance_background_summary),
                ) { onOpenSection(AppearanceSection.Background) }
                SettingsActionWithArrow(
                    title = stringResource(R.string.appearance_text_icons),
                    summary = stringResource(R.string.appearance_text_icons_summary),
                ) { onOpenSection(AppearanceSection.TextAndIcons) }
                SettingsActionWithArrow(
                    title = stringResource(R.string.appearance_effects_more),
                    summary = stringResource(R.string.appearance_effects_more_summary),
                ) { onOpenSection(AppearanceSection.EffectsAndMore) }
            }
        }
    }
}

@Composable
internal fun AppearanceTextAndIconsPage(
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    AppearanceDetailPage(
        title = stringResource(R.string.appearance_text_icons),
        onBack = onBack,
        topBarContent = {
            PageTabRow(
                tabs = listOf(
                    stringResource(R.string.appearance_text),
                    stringResource(R.string.appearance_icon),
                ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
            )
        },
    ) {
        if (selectedTab == 0) {
            appearanceTextItems(prefs)
        } else {
            appearanceIconItems(prefs)
        }
    }
}

@Composable
internal fun AppearanceEffectsAndMorePage(
    prefs: FlutterPrefsRepository,
    onOpenSection: (AppearanceSection) -> Unit,
    onBack: () -> Unit,
) {
    AppearanceDetailPage(
        title = stringResource(R.string.appearance_effects_more),
        onBack = onBack,
    ) {
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(
                    title = stringResource(R.string.appearance_outline),
                    summary = stringResource(R.string.appearance_outline_summary),
                ) { onOpenSection(AppearanceSection.Outline) }
                SettingsActionWithArrow(
                    title = stringResource(R.string.appearance_animation),
                    summary = stringResource(R.string.appearance_animation_summary),
                ) { onOpenSection(AppearanceSection.Animation) }
                SettingsActionWithArrow(
                    title = stringResource(R.string.mini_bar_section),
                    summary = stringResource(R.string.mini_bar_section_summary),
                ) { onOpenSection(AppearanceSection.MoreUi) }
            }
        }
    }
}

@Composable
private fun LookPresetsGrid(
    looks: List<IslandLook>,
    selectedLook: IslandLook,
    onSelect: (IslandLook) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val singleColumn = maxWidth < 330.dp || fontScale >= 1.35f
        if (singleColumn) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                looks.forEach { choice ->
                    LookPresetCard(
                        look = choice,
                        selected = choice == selectedLook,
                        onClick = { onSelect(choice) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                looks.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { choice ->
                            LookPresetCard(
                                look = choice,
                                selected = choice == selectedLook,
                                onClick = { onSelect(choice) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LookPresetCard(
    look: IslandLook,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = lookShortLabel(look)
    val subtitle = stringResource(
        when (look) {
            IslandLook.HYPEROS -> R.string.look_hyperos_summary
            IslandLook.IOS -> R.string.look_ios_summary
            IslandLook.SOFT_GLASS -> R.string.look_soft_glass_credit
            IslandLook.OWN -> R.string.look_own_summary
        },
    )
    val cardShape = RoundedCornerShape(20.dp)
    val borderColor = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        Color.Transparent
    }

    AppCard(
        modifier = modifier
            .then(
                if (selected) {
                    Modifier.border(1.75.dp, borderColor, cardShape)
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { this.selected = selected }
                .clickable(role = Role.RadioButton, onClick = onClick)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LookPresetMiniStage(look = look)
            LimitedFontScale(LOOK_CARD_MAX_FONT_SCALE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Ok.imageVector,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val LOOK_CARD_MAX_FONT_SCALE = 1.35f
