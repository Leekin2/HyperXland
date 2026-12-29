package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.SettingsTileActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.SettingsTileTone
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.page.SettingsCatalog
import io.github.leekin2.xhyperisland.compose.page.SettingsDetail
import io.github.leekin2.xhyperisland.compose.page.SettingsRowId
import io.github.leekin2.xhyperisland.utils.PrivacyIslandOptions
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Battery
import top.yukonga.miuix.kmp.icon.symbol.Bluetooth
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
        ExtensionSettingsDetail.FaceUnlock, R.string.face_unlock_island, KEY_FACE_UNLOCK_ISLAND,
        R.string.ext_face_summary, SettingsTileTone.Language,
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
    DetailPage(
        title = stringResource(R.string.more_islands),
        onBack = onBack,
        listState = listState,
    ) {
        item(key = "more_islands_extensions") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                islandEntries.forEach { island ->
                    val enabled = rememberBooleanPreference(prefs, island.enabledKey, false).value
                    val status = stringResource(if (enabled) R.string.enabled_option else R.string.disabled_option)
                    SettingsTileActionWithArrow(
                        title = stringResource(island.title),
                        icon = extensionIcon(island.detail),
                        tone = island.tone,
                        summary = stringResource(island.summary),
                        singleLineSummary = true,
                        endValue = status,
                        onClick = { onOpenDetail(island.detail) },
                    )
                }
            }
        }
        item(key = "more_islands_extras") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsCatalog.moreIslandsDetailRows.forEach { row ->
                    val detail = row.detail ?: return@forEach
                    SettingsTileActionWithArrow(
                        title = stringResource(row.title),
                        icon = extraIslandIcon(row.id),
                        tone = row.tone ?: SettingsTileTone.MoreIslands,
                        onClick = { onOpenSettingsDetail(detail) },
                    )
                }
            }
        }
    }
}

private fun extensionIcon(detail: ExtensionSettingsDetail): ImageVector = when (detail) {
    ExtensionSettingsDetail.Bluetooth -> MiuixIcons.Symbol.Bluetooth.imageVector
    ExtensionSettingsDetail.HeartRate -> MiuixIcons.Symbol.XiaomiWatchSquare.imageVector
    ExtensionSettingsDetail.Charge -> MiuixIcons.Symbol.Battery.imageVector
    ExtensionSettingsDetail.FaceUnlock -> MiuixIcons.Symbol.Smile.imageVector
    ExtensionSettingsDetail.MusicIslandSpectrum -> MiuixIcons.Symbol.Music1.imageVector
    ExtensionSettingsDetail.PrivacyIsland -> MiuixIcons.Symbol.Lock.imageVector
    ExtensionSettingsDetail.LockscreenNegativePage -> MiuixIcons.Symbol.Lock.imageVector
}

private fun extraIslandIcon(id: SettingsRowId): ImageVector = when (id) {
    SettingsRowId.KeepIsland -> MiuixIcons.Symbol.Pin.imageVector
    SettingsRowId.CatDen -> MiuixIcons.Symbol.Pet.imageVector
    SettingsRowId.HomeAssistant -> MiuixIcons.Symbol.MiHome.imageVector
    else -> MiuixIcons.Symbol.Pin.imageVector
}
