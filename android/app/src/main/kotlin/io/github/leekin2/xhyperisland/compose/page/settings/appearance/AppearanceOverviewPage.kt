package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository

internal enum class AppearanceSection { Size, Background, Text, Icon, Outline, Animation, MoreUi }

@Composable
internal fun AppearanceOverviewPage(
    prefs: FlutterPrefsRepository,
    onOpenSection: (AppearanceSection) -> Unit,
    onBack: () -> Unit,
) {
    AppearanceDetailPage(title = stringResource(R.string.island_appearance), onBack = onBack) {
        item { IslandLookSection(prefs) }
        item { IslandLayoutSection(prefs) }
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                AppearanceSection.entries.forEach { section ->
                    SettingsActionWithArrow(
                        title = appearanceSectionTitle(section),
                        summary = appearanceSectionSummary(section),
                    ) { onOpenSection(section) }
                }
            }
        }
    }
}

@Composable
private fun appearanceSectionTitle(section: AppearanceSection): String = stringResource(
    when (section) {
        AppearanceSection.Size -> R.string.appearance_size
        AppearanceSection.Background -> R.string.appearance_background
        AppearanceSection.Text -> R.string.appearance_text
        AppearanceSection.Icon -> R.string.appearance_icon
        AppearanceSection.Outline -> R.string.appearance_outline
        AppearanceSection.Animation -> R.string.appearance_animation
        AppearanceSection.MoreUi -> R.string.mini_bar_section
    },
)

@Composable
private fun appearanceSectionSummary(section: AppearanceSection): String = stringResource(
    when (section) {
        AppearanceSection.Size -> R.string.appearance_size_summary
        AppearanceSection.Background -> R.string.appearance_background_summary
        AppearanceSection.Text -> R.string.appearance_text_summary
        AppearanceSection.Icon -> R.string.appearance_icon_summary
        AppearanceSection.Outline -> R.string.appearance_outline_summary
        AppearanceSection.Animation -> R.string.appearance_animation_summary
        AppearanceSection.MoreUi -> R.string.mini_bar_section_summary
    },
)
