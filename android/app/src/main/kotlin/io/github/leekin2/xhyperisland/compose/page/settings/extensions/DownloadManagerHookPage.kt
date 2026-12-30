package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference

@Composable
internal fun DownloadManagerHookPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val actions = rememberHookScopeActions()
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val restartRequired = stringResource(R.string.restart_scope_app)
    val restartAction = stringResource(R.string.home_restart_action)
    val resumeNotification = rememberBooleanPreference(prefs, KEY_RESUME_NOTIFICATION, FeatureDefaults.DOWNLOAD_RESUME_NOTIFICATION)
    val downloadShowTaskIcon = rememberBooleanPreference(prefs, KEY_DOWNLOAD_SHOW_TASK_ICON, FeatureDefaults.DOWNLOAD_SHOW_TASK_ICON)

    HookExtensionScaffold(
        title = stringResource(R.string.ext_download_manager),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(actions.snackbar) },
        restartPackages = RESTART_SCOPE_DOWNLOAD_MANAGER,
        restartDialogState = actions.restartDialogVisible,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_resume_notification),
                    summary = stringResource(R.string.ext_resume_notification_summary),
                    icon = null,
                    checked = resumeNotification.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_DOWNLOAD_MANAGER), scopeFailed)) {
                        resumeNotification.value = value
                        prefs.putBoolean(KEY_RESUME_NOTIFICATION, value)
                        actions.showRestart(restartRequired, restartAction)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_download_show_task_icon),
                    summary = stringResource(R.string.ext_download_show_task_icon_summary),
                    icon = null,
                    checked = downloadShowTaskIcon.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_DOWNLOAD_MANAGER), scopeFailed)) {
                        downloadShowTaskIcon.value = value
                        prefs.putBoolean(KEY_DOWNLOAD_SHOW_TASK_ICON, value)
                        actions.showRestart(restartRequired, restartAction)
                    }
                }
            }
        }
    }
}
