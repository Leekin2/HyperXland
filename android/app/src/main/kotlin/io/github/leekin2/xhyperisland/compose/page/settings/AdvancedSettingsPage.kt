package io.github.leekin2.xhyperisland.compose.page.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.SettingsTileActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.SettingsTileTone
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.page.SettingsCatalog
import io.github.leekin2.xhyperisland.compose.page.SettingsDetail
import io.github.leekin2.xhyperisland.compose.page.SettingsRowId
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.MyDevice
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Reply
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Tune

@Composable
internal fun AdvancedSettingsPage(
    onOpenDetail: (SettingsDetail) -> Unit,
    onBack: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    var showRestartDialog by remember { mutableStateOf(false) }

    DetailPage(
        title = stringResource(R.string.settings_advanced),
        onBack = onBack,
        listState = listState,
    ) {
        item(key = "advanced_rows") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsCatalog.advancedRows.forEach { row ->
                    val tone = row.tone ?: SettingsTileTone.Advanced
                    val icon = advancedRowIcon(row.id)
                    SettingsTileActionWithArrow(
                        title = stringResource(row.title),
                        icon = icon,
                        tone = tone,
                        onClick = {
                            if (row.id == SettingsRowId.RestartScope) {
                                showRestartDialog = true
                            } else {
                                row.detail?.let(onOpenDetail)
                            }
                        },
                    )
                }
            }
        }
    }

    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = { showRestartDialog = false },
    )
}

private fun advancedRowIcon(id: SettingsRowId): ImageVector = when (id) {
    SettingsRowId.DefaultConfig -> MiuixIcons.Symbol.Tune.imageVector
    SettingsRowId.AiConfig -> MiuixIcons.Symbol.Ai.imageVector
    SettingsRowId.ToastApps -> MiuixIcons.Symbol.Reply.imageVector
    SettingsRowId.HookExtension -> MiuixIcons.Symbol.GridView.imageVector
    SettingsRowId.Preset -> MiuixIcons.Symbol.Layers.imageVector
    SettingsRowId.General -> MiuixIcons.Symbol.Settings.imageVector
    SettingsRowId.RestartScope -> MiuixIcons.Symbol.Refresh.imageVector
    SettingsRowId.DebugTools -> MiuixIcons.Symbol.MyDevice.imageVector
    else -> MiuixIcons.Symbol.Settings.imageVector
}
