package io.github.leekin2.xhyperisland.compose.page.apps

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp

@Composable
internal fun ToastAppsPage(
    prefs: FlutterPrefsRepository,
    isActive: Boolean,
    onOpenToastSettings: (InstalledApp) -> Unit,
    onOpenBatchToastSettings: (Set<String>) -> Unit,
    onBack: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    AppListScreen(
        prefs = prefs,
        kind = AppListKind.Toast,
        isActive = isActive,
        onOpenApp = onOpenToastSettings,
        onOpenBatchSettings = onOpenBatchToastSettings,
        onBack = onBack,
        listState = listState,
    )
}
