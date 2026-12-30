package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.SettingsTileSwitchRow
import io.github.leekin2.xhyperisland.compose.component.SettingsTileTone
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.showAction
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.page.SettingsCatalog
import io.github.leekin2.xhyperisland.compose.page.SettingsDetail
import io.github.leekin2.xhyperisland.compose.page.SettingsRowId
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import io.github.leekin2.xhyperisland.data.ScopePackages
import io.github.leekin2.xhyperisland.homeassistant.HomeAssistantContract
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.utils.PrivacyIslandOptions
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppRecording
import top.yukonga.miuix.kmp.icon.symbol.Battery
import top.yukonga.miuix.kmp.icon.symbol.Bluetooth
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.MiHome
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Pet
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Smile
import top.yukonga.miuix.kmp.icon.symbol.XiaomiWatchSquare

private data class IslandEntry(
    val detail: ExtensionSettingsDetail,
    val title: Int,
    val enabledKey: String,
    val summary: Int,
    val tone: SettingsTileTone,
    val needsSystemUiRestart: Boolean = false,
)

private val islandEntries = listOf(
    IslandEntry(
        ExtensionSettingsDetail.Bluetooth, R.string.bluetooth_island, KEY_BLUETOOTH_ISLAND,
        R.string.ext_bluetooth_summary, SettingsTileTone.MoreIslands,
    ),
    IslandEntry(
        ExtensionSettingsDetail.HeartRate, R.string.heart_rate_island, KEY_HEART_RATE_ISLAND,
        R.string.ext_heart_rate_summary, SettingsTileTone.Filters,
    ),
    IslandEntry(
        ExtensionSettingsDetail.Charge, R.string.charge_island, KEY_CHARGE_ISLAND,
        R.string.ext_charge_summary, SettingsTileTone.Messages,
    ),
    IslandEntry(
        ExtensionSettingsDetail.Hotspot, R.string.hotspot_island, KEY_HOTSPOT_ISLAND,
        R.string.ext_hotspot_summary, SettingsTileTone.MoreIslands,
    ),
    IslandEntry(
        ExtensionSettingsDetail.FaceUnlock, R.string.face_unlock_island, KEY_FACE_UNLOCK_ISLAND,
        R.string.ext_face_summary, SettingsTileTone.Language,
        needsSystemUiRestart = true,
    ),
    IslandEntry(
        ExtensionSettingsDetail.MusicIslandSpectrum, R.string.music_island, KEY_MUSIC_ISLAND_SPECTRUM,
        R.string.ext_spectrum_summary, SettingsTileTone.StatusReport,
    ),
    IslandEntry(
        ExtensionSettingsDetail.PrivacyIsland, R.string.keep_island_privacy_hint, PrivacyIslandOptions.ENABLED_KEY,
        R.string.ext_privacy_island_summary, SettingsTileTone.Backup,
    ),
)

@Composable
internal fun MoreIslandsPage(
    prefs: FlutterPrefsRepository,
    onOpenDetail: (ExtensionSettingsDetail) -> Unit,
    onOpenSettingsDetail: (SettingsDetail) -> Unit,
    onBack: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showRestartDialog by remember { mutableStateOf(false) }
    val restartMessage = stringResource(R.string.restart_needed_short)
    val restartAction = stringResource(R.string.home_restart_action)
    val scopeFailed = stringResource(R.string.ext_scope_failed)

    val recorderInstalled = remember(context) { ScopePackages.isInstalled(context, PKG_SCREEN_RECORDER) }
    val recorderRestartDialog = remember { mutableStateOf(false) }
    val recorderActions = remember(context, scope, snackbar) {
        HookScopeActions(context, scope, snackbar, recorderRestartDialog)
    }
    val recorderSwitch = rememberScreenRecorderSwitch(prefs, recorderActions)

    val downloadsInstalled = remember(context) { ScopePackages.isInstalled(context, PKG_DOWNLOAD_MANAGER) }
    var downloadsEnabled by remember(prefs) { mutableStateOf(PKG_DOWNLOAD_MANAGER in prefs.enabledPackages()) }
    DisposableEffect(prefs) {
        val stop = prefs.addChangeListener { key ->
            if (key == "pref_generic_whitelist") downloadsEnabled = PKG_DOWNLOAD_MANAGER in prefs.enabledPackages()
        }
        onDispose(stop)
    }

    fun setDownloads(enabled: Boolean) {
        downloadsEnabled = enabled
        prefs.setAppEnabled(PKG_DOWNLOAD_MANAGER, enabled)
    }

    fun notifyRestart() {
        scope.launch {
            snackbar.showAction(restartMessage, restartAction) {
                showRestartDialog = true
            }
        }
    }

    DetailPage(
        title = stringResource(R.string.more_islands),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbar) },
        listState = listState,
    ) {
        item(key = "more_islands_extensions") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                if (downloadsInstalled) {
                    SettingsTileSwitchRow(
                        title = stringResource(R.string.home_downloads_title),
                        icon = MiuixIcons.Symbol.Download.imageVector,
                        tone = SettingsTileTone.MoreIslands,
                        summary = stringResource(R.string.home_downloads_summary),
                        checked = downloadsEnabled,
                        onCheckedChange = ::setDownloads,
                        onClick = { setDownloads(!downloadsEnabled) },
                    )
                }
                islandEntries.forEach { island ->
                    val enabled = rememberBooleanPreference(prefs, island.enabledKey, false)
                    SettingsTileSwitchRow(
                        title = stringResource(island.title),
                        icon = extensionIcon(island.detail),
                        tone = island.tone,
                        summary = stringResource(island.summary),
                        checked = enabled.value,
                        onCheckedChange = { checked ->
                            val granted = !checked || !island.needsSystemUiRestart || XposedScopeService.requestScope(
                                context,
                                listOf("com.android.systemui"),
                            ).onFailure {
                                scope.launch { snackbar.showText(it.message ?: scopeFailed) }
                            }.isSuccess
                            if (granted) {
                                enabled.value = checked
                                prefs.putBoolean(island.enabledKey, checked)
                                if (island.needsSystemUiRestart) notifyRestart()
                            }
                        },
                        onClick = { onOpenDetail(island.detail) },
                    )
                }
                if (recorderInstalled) {
                    SettingsTileSwitchRow(
                        title = stringResource(R.string.ext_screen_recorder_island),
                        icon = extensionIcon(ExtensionSettingsDetail.ScreenRecorder),
                        tone = SettingsTileTone.Filters,
                        summary = stringResource(R.string.ext_screen_recorder_island_summary),
                        checked = recorderSwitch.enabled.value,
                        onCheckedChange = recorderSwitch::set,
                        onClick = { onOpenDetail(ExtensionSettingsDetail.ScreenRecorder) },
                    )
                }
            }
        }
        item(key = "more_islands_extras") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsCatalog.moreIslandsDetailRows.forEach { row ->
                    val detail = row.detail ?: return@forEach
                    val (key, defaultVal, summaryRes) = when (row.id) {
                        SettingsRowId.KeepIsland -> Triple("pref_keep_island", false, R.string.more_keep_island_summary)
                        SettingsRowId.CatDen -> Triple(
                            CatDenSettings.SHOW_ON_ISLAND,
                            CatDenSettings.SHOW_ON_ISLAND_DEFAULT,
                            R.string.more_cat_den_summary,
                        )
                        SettingsRowId.HomeAssistant -> Triple(
                            HomeAssistantContract.PREF_ENABLED,
                            false,
                            R.string.ext_home_assistant_summary,
                        )
                        else -> Triple("", false, 0)
                    }
                    val enabled = rememberBooleanPreference(prefs, key, defaultVal)
                    SettingsTileSwitchRow(
                        title = stringResource(row.title),
                        icon = extraIslandIcon(row.id),
                        tone = row.tone ?: SettingsTileTone.MoreIslands,
                        summary = if (summaryRes != 0) stringResource(summaryRes) else null,
                        checked = enabled.value,
                        onCheckedChange = { checked ->
                            enabled.value = checked
                            prefs.putBoolean(key, checked)
                        },
                        onClick = { onOpenSettingsDetail(detail) },
                    )
                }
            }
        }
    }

    RestartScopeDialog(
        show = recorderRestartDialog.value,
        onDismiss = { recorderRestartDialog.value = false },
        allowedPackages = RESTART_SCOPE_SCREEN_RECORDER,
        preselectedPackages = RESTART_SCOPE_SCREEN_RECORDER,
    )
    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = { showRestartDialog = false },
        allowedPackages = setOf("com.android.systemui"),
        preselectedPackages = setOf("com.android.systemui"),
    )
}

@Composable
private fun extensionIcon(detail: ExtensionSettingsDetail): ImageVector = when (detail) {
    ExtensionSettingsDetail.Bluetooth -> MiuixIcons.Symbol.Bluetooth.imageVector
    ExtensionSettingsDetail.HeartRate -> MiuixIcons.Symbol.XiaomiWatchSquare.imageVector
    ExtensionSettingsDetail.Charge -> MiuixIcons.Symbol.Battery.imageVector
    ExtensionSettingsDetail.Hotspot -> ImageVector.vectorResource(R.drawable.ic_hotspot_island)
    ExtensionSettingsDetail.FaceUnlock -> MiuixIcons.Symbol.Smile.imageVector
    ExtensionSettingsDetail.MusicIslandSpectrum -> MiuixIcons.Symbol.Music1.imageVector
    ExtensionSettingsDetail.PrivacyIsland -> MiuixIcons.Symbol.Lock.imageVector
    ExtensionSettingsDetail.ScreenRecorder -> MiuixIcons.Symbol.AppRecording.imageVector
    ExtensionSettingsDetail.LockscreenNegativePage -> MiuixIcons.Symbol.Lock.imageVector
}

private fun extraIslandIcon(id: SettingsRowId): ImageVector = when (id) {
    SettingsRowId.KeepIsland -> MiuixIcons.Symbol.Pin.imageVector
    SettingsRowId.CatDen -> MiuixIcons.Symbol.Pet.imageVector
    SettingsRowId.HomeAssistant -> MiuixIcons.Symbol.MiHome.imageVector
    else -> MiuixIcons.Symbol.Pin.imageVector
}
