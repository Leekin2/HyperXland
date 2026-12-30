package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.LimitedFontScale
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun IslandLayoutSection(prefs: FlutterPrefsRepository) {
    val style = rememberStringPreference(prefs, IslandBehaviorConfig.STYLE_KEY, IslandBehaviorConfig.DEFAULT)
    val color = rememberStringPreference(prefs, IslandBehaviorConfig.COLOR_KEY, IslandBehaviorConfig.FOLLOW_ISLAND)
    val modernRuntime = remember { HyperOsVersionUtil.hasModernIslandRuntime() }
    val effectiveStyle = IslandBehaviorConfig.effectiveStyle(style.value, modernRuntime)
    val labels = listOf(
        stringResource(R.string.default_option),
        stringResource(R.string.island_behavior_single),
        stringResource(R.string.island_behavior_three),
    )
    val summaries = listOf(
        stringResource(R.string.island_behavior_default_summary),
        stringResource(if (modernRuntime) R.string.island_behavior_single_summary else R.string.requires_hyperos_4),
        stringResource(if (modernRuntime) R.string.island_behavior_three_summary else R.string.requires_hyperos_4),
    )
    val selectedIndex = IslandBehaviorConfig.styles.indexOf(effectiveStyle).coerceAtLeast(0)

    Column {
        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val trackShape = RoundedCornerShape(13.dp)
                val itemShape = RoundedCornerShape(10.dp)
                LimitedFontScale(LAYOUT_SEGMENT_MAX_FONT_SCALE) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(trackShape)
                            .background(MiuixTheme.colorScheme.secondaryContainer, trackShape)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        IslandBehaviorConfig.styles.forEachIndexed { index, candidate ->
                            val isSelected = index == selectedIndex
                            val enabled = modernRuntime || index == 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .clip(itemShape)
                                    .then(
                                        if (isSelected) {
                                            Modifier.background(MiuixTheme.colorScheme.surface, itemShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .semantics {
                                        selected = isSelected
                                        if (!enabled) disabled()
                                    }
                                    .clickable(enabled = enabled, role = Role.RadioButton) {
                                        if (candidate != effectiveStyle) {
                                            prefs.setIslandBehaviorStyle(candidate)
                                            style.value = candidate
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = labels[index],
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = when {
                                        !enabled -> MiuixTheme.colorScheme.disabledOnSurface
                                        isSelected -> MiuixTheme.colorScheme.onSurface
                                        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Text(
                    text = if (modernRuntime) {
                        summaries[selectedIndex]
                    } else {
                        "${summaries[selectedIndex]} · ${stringResource(R.string.requires_hyperos_4)}"
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            AnimatedVisibility(
                visible = effectiveStyle == IslandBehaviorConfig.SINGLE,
                enter = expandVertically(tween(260), expandFrom = Alignment.Top) +
                    slideInVertically(tween(260)) { -it / 3 } + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220), shrinkTowards = Alignment.Top) +
                    slideOutVertically(tween(220)) { -it / 3 } + fadeOut(tween(150)),
            ) {
                Column {
                    PreferenceDropdown(
                        title = stringResource(R.string.island_indicator_color),
                        summary = null,
                        icon = null,
                        items = listOf(
                            stringResource(R.string.follow_background),
                            stringResource(R.string.invert_background),
                            stringResource(R.string.black),
                            stringResource(R.string.white),
                        ),
                        selectedIndex = IslandBehaviorConfig.colors.indexOf(IslandBehaviorConfig.color(color.value)).coerceAtLeast(0),
                    ) { index ->
                        val next = IslandBehaviorConfig.colors[index]
                        prefs.setIslandIndicatorColor(next)
                        color.value = next
                    }
                    LongPreferenceSlider(
                        prefs = prefs,
                        key = IslandBehaviorConfig.INDICATOR_GAP_KEY,
                        titleRes = R.string.island_indicator_gap,
                        minimum = IslandBehaviorConfig.INDICATOR_GAP_MIN,
                        maximum = IslandBehaviorConfig.INDICATOR_GAP_MAX,
                        default = IslandBehaviorConfig.INDICATOR_GAP_DEFAULT,
                        unit = SliderUnit.Dp,
                        showDefaultAsSystem = false,
                    )
                    LongPreferenceSlider(
                        prefs = prefs,
                        key = IslandBehaviorConfig.INDICATOR_ANGLE_KEY,
                        titleRes = R.string.island_indicator_angle,
                        minimum = IslandBehaviorConfig.INDICATOR_ANGLE_MIN,
                        maximum = IslandBehaviorConfig.INDICATOR_ANGLE_MAX,
                        default = IslandBehaviorConfig.INDICATOR_ANGLE_DEFAULT,
                        unit = SliderUnit.Degree,
                        showDefaultAsSystem = false,
                    )
                    LongPreferenceSlider(
                        prefs = prefs,
                        key = IslandBehaviorConfig.INDICATOR_WIDTH_KEY,
                        titleRes = R.string.island_indicator_width,
                        minimum = IslandBehaviorConfig.INDICATOR_WIDTH_MIN,
                        maximum = IslandBehaviorConfig.INDICATOR_WIDTH_MAX,
                        default = IslandBehaviorConfig.INDICATOR_WIDTH_DEFAULT,
                        unit = SliderUnit.Dp,
                        showDefaultAsSystem = false,
                    )
                }
            }
        }
    }
}

private const val LAYOUT_SEGMENT_MAX_FONT_SCALE = 1.25f
