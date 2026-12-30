package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.WarningBannerCard
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import kotlinx.coroutines.launch

/** Asks LSPosed for the recorder before switching on, then restarts it so the switch works at once. */
internal class ScreenRecorderSwitch(
    val enabled: State<Boolean>,
    val pending: State<Boolean>,
    private val change: (Boolean) -> Unit,
) {
    fun set(value: Boolean) = change(value)
}

@Composable
internal fun rememberScreenRecorderSwitch(prefs: FlutterPrefsRepository, actions: HookScopeActions): ScreenRecorderSwitch {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val restartRequired = stringResource(R.string.restart_scope_app)
    val restartAction = stringResource(R.string.home_restart_action)
    val enabled = rememberBooleanPreference(prefs, KEY_SCREEN_RECORDER_ISLAND, false)
    val pending = remember { mutableStateOf(false) }

    fun save(value: Boolean) {
        enabled.value = value
        prefs.putBoolean(KEY_SCREEN_RECORDER_ISLAND, value)
        actions.restartOrHint(PKG_SCREEN_RECORDER, restartRequired, restartAction)
    }

    return ScreenRecorderSwitch(enabled, pending) { value ->
        when {
            pending.value -> Unit
            !value -> save(false)
            else -> {
                pending.value = true
                XposedScopeService.requestScope(context = context, packages = listOf(PKG_SCREEN_RECORDER)) { result ->
                    scope.launch {
                        pending.value = false
                        result.onSuccess { save(true) }
                            .onFailure { actions.show(it.message ?: scopeFailed) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScreenRecorderHookPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val actions = rememberHookScopeActions()

    val recorderSwitch = rememberScreenRecorderSwitch(prefs, actions)
    val screenRecorderIsland = recorderSwitch.enabled
    val screenRecorderImmediateStart = rememberBooleanPreference(
        prefs,
        KEY_SCREEN_RECORDER_IMMEDIATE_START,
        false,
    )
    val screenRecorderIconStyle = rememberStringPreference(
        prefs,
        KEY_SCREEN_RECORDER_ICON_STYLE,
        SCREEN_RECORDER_ICON_SCREEN_RECORDER,
    )

    HookExtensionScaffold(
        title = stringResource(R.string.screen_recording),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(actions.snackbar) },
        restartPackages = RESTART_SCOPE_SCREEN_RECORDER,
        restartDialogState = actions.restartDialogVisible,
    ) {
        xAppsConflictNoteItem()
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_screen_recorder_island),
                    summary = stringResource(R.string.ext_screen_recorder_island_summary),
                    icon = null,
                    checked = screenRecorderIsland.value,
                    enabled = !recorderSwitch.pending.value,
                    onCheckedChange = recorderSwitch::set,
                )
                AnimatedVisibility(screenRecorderIsland.value) {
                    val values = listOf(
                        SCREEN_RECORDER_ICON_VOICE_RECORDER,
                        SCREEN_RECORDER_ICON_SCREEN_RECORDER,
                    )
                    PreferenceDropdown(
                        title = stringResource(R.string.icon_style),
                        summary = stringResource(R.string.ext_screen_recorder_icon_style_summary),
                        icon = null,
                        items = listOf(
                            stringResource(R.string.ext_screen_recorder_icon_voice_recorder),
                            stringResource(R.string.screen_recording),
                        ),
                        selectedIndex = values.indexOf(screenRecorderIconStyle.value).coerceAtLeast(0),
                    ) { index ->
                        screenRecorderIconStyle.value = values[index]
                        prefs.putString(KEY_SCREEN_RECORDER_ICON_STYLE, values[index])
                    }
                }
                AnimatedVisibility(screenRecorderIsland.value) {
                    PreferenceSwitch(
                        title = stringResource(R.string.ext_screen_recorder_immediate_start),
                        summary = stringResource(R.string.ext_screen_recorder_immediate_start_summary),
                        icon = null,
                        checked = screenRecorderImmediateStart.value,
                    ) { value ->
                        screenRecorderImmediateStart.value = value
                        prefs.putBoolean(KEY_SCREEN_RECORDER_IMMEDIATE_START, value)
                    }
                }
            }
        }
        item {
            AnimatedVisibility(screenRecorderIsland.value) {
                WarningBannerCard(
                    title = stringResource(R.string.ext_screen_recorder_compatibility_title),
                    text = stringResource(R.string.ext_screen_recorder_compatibility_summary),
                )
            }
        }
    }
}
