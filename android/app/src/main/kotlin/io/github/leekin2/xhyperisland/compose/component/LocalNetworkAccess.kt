package io.github.leekin2.xhyperisland.compose.component

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.leekin2.xhyperisland.core.net.LocalNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** From Android 17 on an app reaches servers in the home network only after the user has agreed. */
@Stable
internal class LocalNetworkAccess(private val context: Context, private val scope: CoroutineScope) {

    var granted by mutableStateOf(check())
        private set

    internal var ask: () -> Unit = {}
    private var askedAt = 0L
    private var waiting: ((Boolean) -> Unit)? = null

    /**
     * Asks for access when the server at [url] is at home and access is missing. [action] runs afterwards and is
     * told whether the server can be reached now.
     */
    fun whenAsked(url: String, action: (allowed: Boolean) -> Unit = {}) {
        if (granted) return action(true)
        scope.launch {
            if (withContext(Dispatchers.IO) { LocalNetwork.isNearbyServer(url) }) {
                waiting = action
                askedAt = SystemClock.elapsedRealtime()
                ask()
            } else {
                action(true)
            }
        }
    }

    internal fun onAnswer() {
        refresh()
        val action = waiting
        waiting = null
        if (!granted && SystemClock.elapsedRealtime() - askedAt < NO_DIALOG_MS) openAppSettings()
        action?.invoke(granted)
    }

    internal fun refresh() {
        granted = check()
    }

    private fun check(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** After two refusals Android answers by itself, without a dialog; only its settings can change that. */
    private fun openAppSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private companion object {
        const val NO_DIALOG_MS = 400L
    }
}

@Composable
internal fun rememberLocalNetworkAccess(): LocalNetworkAccess {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val access = remember(context) { LocalNetworkAccess(context, scope) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { access.onAnswer() }
    SideEffect { access.ask = { launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) } }
    LifecycleResumeEffect(access) {
        access.refresh()
        onPauseOrDispose { }
    }
    return access
}
