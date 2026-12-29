package io.github.leekin2.xhyperisland.compose.page.settings

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.service.UpdateService
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.core.service.AppService
import io.github.leekin2.xhyperisland.data.ScopePackages

@Composable
internal fun GeneralSettingsPage(
    prefs: FlutterPrefsRepository,
    onOpenOnboarding: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val showWelcome = rememberBooleanPreference(prefs, KEY_SHOW_WELCOME, false)
    val hideDesktopIcon = rememberBooleanPreference(prefs, KEY_HIDE_DESKTOP_ICON, false)
    val checkUpdate = rememberBooleanPreference(prefs, KEY_CHECK_UPDATE, false)
    val runWithOriginal = rememberBooleanPreference(prefs, CorePrefKeys.PREF_RUN_WITH_ORIGINAL, false)
    val originalInstalled = remember { ScopePackages.isInstalled(context, ScopePackages.ORIGINAL_HYPERISLAND) }
    val debugLog = rememberBooleanPreference(prefs, KEY_DEBUG_LOG, false)

    DetailPage(title = stringResource(R.string.general_settings), onBack = onBack) {
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsActionWithArrow(
                    stringResource(R.string.open_onboarding),
                    summary = stringResource(R.string.open_onboarding_summary),
                ) { onOpenOnboarding() }
                PreferenceSwitch(
                    stringResource(R.string.show_welcome),
                    stringResource(R.string.show_welcome_summary),
                    null,
                    showWelcome.value,
                ) { showWelcome.value = it; prefs.putBoolean(KEY_SHOW_WELCOME, it) }
                PreferenceSwitch(
                    stringResource(R.string.hide_desktop_icon),
                    stringResource(R.string.hide_desktop_icon_summary),
                    null,
                    hideDesktopIcon.value,
                ) {
                    hideDesktopIcon.value = it
                    prefs.putBoolean(KEY_HIDE_DESKTOP_ICON, it)
                    context.setDesktopIconVisible(!it)
                }
                if (UpdateService.available) {
                    PreferenceSwitch(
                        stringResource(R.string.check_update),
                        stringResource(R.string.check_update_summary),
                        null,
                        checkUpdate.value,
                    ) { checkUpdate.value = it; prefs.putBoolean(KEY_CHECK_UPDATE, it) }
                }
                if (originalInstalled) {
                    PreferenceSwitch(
                        stringResource(R.string.run_with_original),
                        stringResource(R.string.run_with_original_summary),
                        null,
                        runWithOriginal.value,
                    ) { runWithOriginal.value = it; prefs.putBoolean(CorePrefKeys.PREF_RUN_WITH_ORIGINAL, it) }
                }
                PreferenceSwitch(
                    stringResource(R.string.debug_log),
                    stringResource(R.string.debug_log_summary),
                    null,
                    debugLog.value,
                ) { debugLog.value = it; prefs.putBoolean(KEY_DEBUG_LOG, it) }
            }
        }
    }
}

private fun Context.setDesktopIconVisible(visible: Boolean) {
    runCatching { AppService().setDesktopIconVisible(packageManager, packageName, visible) }
}

private const val KEY_SHOW_WELCOME = "pref_show_welcome"
private const val KEY_HIDE_DESKTOP_ICON = "pref_hide_desktop_icon"
private const val KEY_CHECK_UPDATE = "pref_check_update_on_launch"
private const val KEY_DEBUG_LOG = "pref_debug_log"
