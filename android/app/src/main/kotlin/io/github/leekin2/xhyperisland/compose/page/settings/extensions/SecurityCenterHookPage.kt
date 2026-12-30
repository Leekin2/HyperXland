package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.data.ScopePackages
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun SecurityCenterHookPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val actions = rememberHookScopeActions()
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val restartRequired = stringResource(R.string.restart_scope_app)
    val restartAction = stringResource(R.string.home_restart_action)
    val clipboardToastConversion = rememberBooleanPreference(
        prefs,
        KEY_CLIPBOARD_TOAST_CONVERSION,
        false,
    )
    val clipboardOptimizeIslandStyle = rememberBooleanPreference(
        prefs,
        KEY_CLIPBOARD_OPTIMIZE_ISLAND_STYLE,
        true,
    )
    val showClipboardPermissionDialog = remember { mutableStateOf(false) }
    val targetPackage = remember { ScopePackages.clipboardToastPackage() }

    HookExtensionScaffold(
        title = stringResource(R.string.ext_permission_manager),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(actions.snackbar) },
        restartPackages = setOf(targetPackage),
        restartDialogState = actions.restartDialogVisible,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_clipboard_toast_conversion),
                    summary = stringResource(R.string.ext_clipboard_toast_conversion_summary),
                    icon = null,
                    checked = clipboardToastConversion.value,
                ) { value ->
                    if (value) {
                        showClipboardPermissionDialog.value = true
                    } else {
                        clipboardToastConversion.value = false
                        prefs.putBoolean(KEY_CLIPBOARD_TOAST_CONVERSION, false)
                        prefs.setToastEnabled(targetPackage, false)
                        actions.showRestart(restartRequired, restartAction)
                    }
                }
                AnimatedVisibility(clipboardToastConversion.value) {
                    PreferenceSwitch(
                        title = stringResource(R.string.ext_clipboard_optimize_island_style),
                        summary = null,
                        icon = null,
                        checked = clipboardOptimizeIslandStyle.value,
                    ) { value ->
                        clipboardOptimizeIslandStyle.value = value
                        prefs.putBoolean(KEY_CLIPBOARD_OPTIMIZE_ISLAND_STYLE, value)
                    }
                }
            }
        }
    }

    AppDialog(
        show = showClipboardPermissionDialog.value,
        title = stringResource(R.string.ext_clipboard_permission_dialog_title),
        onDismissRequest = { showClipboardPermissionDialog.value = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.ext_clipboard_permission_dialog_summary))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = { showClipboardPermissionDialog.value = false },
                    modifier = Modifier.weight(1f),
                )
                AppActionButton(
                    onClick = {
                        if (actions.request(true, listOf(targetPackage), scopeFailed)) {
                            clipboardToastConversion.value = true
                            prefs.putBoolean(KEY_CLIPBOARD_TOAST_CONVERSION, true)
                            prefs.setToastEnabled(targetPackage, true)
                            showClipboardPermissionDialog.value = false
                            actions.showRestart(restartRequired, restartAction)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(stringResource(R.string.confirm)) }
            }
        }
    }
}
