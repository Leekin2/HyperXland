package io.github.leekin2.xhyperisland.compose.page

import androidx.compose.runtime.Composable
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.page.apps.AppListKind
import io.github.leekin2.xhyperisland.compose.page.apps.AppListScreen

@Composable
internal fun AppsPage(
    prefs: FlutterPrefsRepository,
    isActive: Boolean,
    onOpenChannels: (InstalledApp) -> Unit,
    onOpenBatchChannelSettings: (Set<String>) -> Unit,
) {
    AppListScreen(
        prefs = prefs,
        kind = AppListKind.Island,
        isActive = isActive,
        onOpenApp = onOpenChannels,
        onOpenBatchSettings = onOpenBatchChannelSettings,
    )
}
