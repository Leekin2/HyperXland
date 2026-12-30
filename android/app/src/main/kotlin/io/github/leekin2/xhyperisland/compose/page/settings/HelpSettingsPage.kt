package io.github.leekin2.xhyperisland.compose.page.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.SettingsTileActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.SettingsTileTone
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.leftToRight
import io.github.leekin2.xhyperisland.compose.page.SettingsCatalog
import io.github.leekin2.xhyperisland.compose.page.SettingsDetail
import io.github.leekin2.xhyperisland.compose.page.SettingsRowId
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Tune

@Composable
internal fun HelpSettingsPage(
    onOpenDetail: (SettingsDetail) -> Unit,
    onBack: () -> Unit,
) {
    var showRestartDialog by remember { mutableStateOf(false) }

    DetailPage(
        title = stringResource(R.string.settings_help_group),
        onBack = onBack,
    ) {
        item(key = "help_rows") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsCatalog.helpRows.forEach { row ->
                    val tone = row.tone ?: SettingsTileTone.StatusReport
                    val icon = helpRowIcon(row.id)
                    when (row.id) {
                        SettingsRowId.RestartScope -> SettingsTileActionWithArrow(
                            title = stringResource(row.title),
                            icon = icon,
                            tone = tone,
                            onClick = { showRestartDialog = true },
                        )
                        SettingsRowId.About -> SettingsTileActionWithArrow(
                            title = stringResource(row.title),
                            icon = icon,
                            tone = tone,
                            endValue = leftToRight(BuildConfig.VERSION_NAME),
                            onClick = { onOpenDetail(SettingsDetail.About) },
                        )
                        else -> row.detail?.let { detail ->
                            SettingsTileActionWithArrow(
                                title = stringResource(row.title),
                                icon = icon,
                                tone = tone,
                                onClick = { onOpenDetail(detail) },
                            )
                        }
                    }
                }
            }
        }
    }

    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = { showRestartDialog = false },
        preselectedPackages = setOf("com.android.systemui"),
    )
}

private fun helpRowIcon(id: SettingsRowId): ImageVector = when (id) {
    SettingsRowId.Onboarding -> MiuixIcons.Symbol.Tune.imageVector
    SettingsRowId.StatusReport -> MiuixIcons.Symbol.Ok.imageVector
    SettingsRowId.RestartScope -> MiuixIcons.Symbol.Refresh.imageVector
    SettingsRowId.About -> MiuixIcons.Symbol.Info.imageVector
    else -> MiuixIcons.Symbol.Info.imageVector
}
