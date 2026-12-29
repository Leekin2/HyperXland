package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.WarningBannerCard
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh

@Composable
internal fun HookExtensionScaffold(
    title: String,
    onBack: () -> Unit,
    snackbarHost: @Composable () -> Unit = {},
    restartPackages: Set<String>? = null,
    content: LazyListScope.() -> Unit,
) {
    var showRestartDialog by remember { mutableStateOf(false) }

    DetailPage(
        title = title,
        onBack = onBack,
        actionIcon = MiuixIcons.Symbol.Refresh.imageVector,
        actionDescription = stringResource(R.string.restart_scope),
        onAction = { showRestartDialog = true },
        snackbarHost = snackbarHost,
        content = content,
    )

    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = { showRestartDialog = false },
        allowedPackages = restartPackages,
        preselectedPackages = restartPackages.orEmpty(),
    )
}

private const val XAPPS_PACKAGE = "io.github.leekin2.xapps"

internal fun LazyListScope.xAppsConflictNoteItem() {
    item {
        val context = LocalContext.current
        val xAppsInstalled = remember(context) {
            runCatching {
                context.packageManager.getPackageInfo(XAPPS_PACKAGE, 0)
                true
            }.getOrDefault(false)
        }
        if (xAppsInstalled) {
            WarningBannerCard(text = stringResource(R.string.xapps_island_conflict_note))
        }
    }
}
