package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference

@Composable
internal fun XmsfHookPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val actions = rememberHookScopeActions()
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val restartRequired = stringResource(R.string.restart_scope_app)
    val restartAction = stringResource(R.string.home_restart_action)
    val unlockAuth = rememberBooleanPreference(prefs, KEY_UNLOCK_FOCUS_AUTH, false)

    HookExtensionScaffold(
        title = stringResource(R.string.xmsf),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(actions.snackbar) },
        restartPackages = RESTART_SCOPE_XMSF,
        restartDialogState = actions.restartDialogVisible,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_unlock_auth),
                    summary = stringResource(R.string.ext_unlock_auth_summary),
                    icon = null,
                    checked = unlockAuth.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_XMSF), scopeFailed)) {
                        unlockAuth.value = value
                        prefs.putBoolean(KEY_UNLOCK_FOCUS_AUTH, value)
                        actions.showRestart(restartRequired, restartAction)
                    }
                }
            }
        }
    }
}
