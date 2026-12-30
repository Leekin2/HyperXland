package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import io.github.leekin2.xhyperisland.compose.service.RestartScopeService
import io.github.leekin2.xhyperisland.compose.component.showAction
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHostState

/** Shared snackbar + LSPosed scope request + restart-prompt helpers for hook extension pages. */
internal class HookScopeActions(
    private val context: android.content.Context,
    private val scope: CoroutineScope,
    val snackbar: SnackbarHostState,
    val restartDialogVisible: MutableState<Boolean>,
) {
    fun show(message: String) {
        scope.launch { snackbar.showText(message) }
    }

    fun showRestart(message: String, actionLabel: String) {
        scope.launch {
            snackbar.showAction(message, actionLabel) {
                restartDialogVisible.value = true
            }
        }
    }

    /**
     * Restarts [packageName] so a changed switch works at once; an app holding a foreground service
     * (a running recording) is left alone. Falls back to the manual hint, e.g. without root.
     */
    fun restartOrHint(packageName: String, message: String, actionLabel: String) {
        scope.launch {
            val restarted = RestartScopeService.restart(
                listOf(
                    "dumpsys activity services $packageName | grep -q isForeground=true && exit 3",
                    "am force-stop $packageName",
                ),
            )
            if (restarted.isFailure) showRestart(message, actionLabel)
        }
    }

    fun request(enabled: Boolean, packages: List<String>, failureMessage: String): Boolean {
        if (!enabled) return true
        val result = XposedScopeService.requestScope(context, packages)
        if (result.isFailure) show(result.exceptionOrNull()?.message ?: failureMessage)
        return result.isSuccess
    }
}

@Composable
internal fun rememberHookScopeActions(): HookScopeActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val restartDialogVisible = remember { mutableStateOf(false) }
    return remember(context, scope, snackbar, restartDialogVisible) {
        HookScopeActions(context, scope, snackbar, restartDialogVisible)
    }
}
