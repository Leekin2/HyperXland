package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.showAction
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHostState

@Composable
internal fun FaceUnlockIslandPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showRestartDialog by remember { mutableStateOf(false) }
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val restartMessage = stringResource(R.string.restart_needed_short)
    val restartAction = stringResource(R.string.home_restart_action)
    val enabled = rememberBooleanPreference(prefs, KEY_FACE_UNLOCK_ISLAND, false)
    val firstFloat = rememberBooleanPreference(prefs, KEY_FACE_UNLOCK_FIRST_FLOAT, true)
    val animation = rememberStringPreference(prefs, KEY_FACE_UNLOCK_ANIMATION, MODE_DEFAULT)
    val keep = rememberBooleanPreference(prefs, KEY_FACE_UNLOCK_KEEP, false)
    val animationValues = listOf(MODE_DEFAULT, ANIMATION_LOCK, ANIMATION_LOCK_2)

    fun show(message: String) { scope.launch { snackbar.showText(message) } }

    HookExtensionScaffold(
        title = stringResource(R.string.face_unlock_island),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbar) },
        restartPackages = RESTART_SCOPE_ISLAND,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_face_enable),
                    summary = null,
                    icon = null,
                    checked = enabled.value,
                ) { value ->
                    val granted = !value || XposedScopeService.requestScope(
                        context,
                        listOf("com.android.systemui"),
                    ).onFailure { show(it.message ?: scopeFailed) }.isSuccess
                    if (granted) {
                        enabled.value = value
                        prefs.putBoolean(KEY_FACE_UNLOCK_ISLAND, value)
                        scope.launch {
                            snackbar.showAction(restartMessage, restartAction) {
                                showRestartDialog = true
                            }
                        }
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_face_first_float),
                    summary = stringResource(R.string.ext_face_first_float_summary),
                    icon = null,
                    checked = firstFloat.value,
                    enabled = enabled.value,
                ) { value -> firstFloat.value = value; prefs.putBoolean(KEY_FACE_UNLOCK_FIRST_FLOAT, value) }
                PreferenceDropdown(
                    title = stringResource(R.string.ext_animation_style),
                    summary = if (animation.value == MODE_DEFAULT) {
                        stringResource(R.string.ext_animation_style_summary)
                    } else {
                        stringResource(R.string.ext_lock_summary)
                    },
                    icon = null,
                    items = listOf(
                        stringResource(R.string.ext_animation_face),
                        stringResource(R.string.ext_lock),
                        stringResource(R.string.ext_lock_2),
                    ),
                    selectedIndex = animationValues.indexOf(animation.value).coerceAtLeast(0),
                    enabled = enabled.value,
                ) { index ->
                    animation.value = animationValues[index]
                    prefs.putString(KEY_FACE_UNLOCK_ANIMATION, animationValues[index])
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_face_keep),
                    summary = null,
                    icon = null,
                    checked = keep.value,
                    enabled = enabled.value,
                ) { value -> keep.value = value; prefs.putBoolean(KEY_FACE_UNLOCK_KEEP, value) }
            }
        }
    }

    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = { showRestartDialog = false },
        allowedPackages = setOf("com.android.systemui"),
        preselectedPackages = setOf("com.android.systemui"),
    )
}
