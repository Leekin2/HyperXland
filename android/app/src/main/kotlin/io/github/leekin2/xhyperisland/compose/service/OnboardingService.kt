package io.github.leekin2.xhyperisland.compose.service

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.data.ModuleRun
import io.github.leekin2.xhyperisland.utils.DevelopmentEnvironmentInfoProvider
import io.github.leekin2.xhyperisland.utils.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class OnboardingStatus(
    val lsposedActive: Boolean,
    /** False after the first switch-on in LSPosed until System UI or the phone has been restarted. */
    val moduleStarted: Boolean,
    val rootGranted: Boolean,
    val appListGranted: Boolean,
    val protocolVersion: Int,
    val androidSdkVersion: Int,
)

internal class OnboardingService(private val context: Context, private val prefs: FlutterPrefsRepository) {
    suspend fun checkStatus(): OnboardingStatus = withContext(Dispatchers.IO) {
        val lsposedActive = DevelopmentEnvironmentInfoProvider.isModuleActive(context)
        OnboardingStatus(
            lsposedActive = lsposedActive,
            moduleStarted = lsposedActive && isModuleStarted(),
            rootGranted = runCatching { RootShell.run("id").exitCode == 0 }.getOrDefault(false),
            appListGranted = hasAppListPermission(),
            protocolVersion = Settings.System.getInt(
                context.contentResolver,
                "notification_focus_protocol",
                0,
            ),
            androidSdkVersion = Build.VERSION.SDK_INT,
        )
    }

    /** Only the module, without asking for root again. */
    suspend fun recheckModule(known: OnboardingStatus): OnboardingStatus = withContext(Dispatchers.IO) {
        val lsposedActive = DevelopmentEnvironmentInfoProvider.isModuleActive(context)
        known.copy(lsposedActive = lsposedActive, moduleStarted = lsposedActive && isModuleStarted())
    }

    private suspend fun isModuleStarted(): Boolean =
        StatusReportService.moduleRun(context, prefs) != ModuleRun.NOT_STARTED

    fun hasAppListPermission(): Boolean {
        if (!supportsMiuiAppListPermission()) return true
        return ContextCompat.checkSelfPermission(context, APP_LIST_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun supportsMiuiAppListPermission(): Boolean = runCatching {
        context.packageManager.getPermissionInfo(APP_LIST_PERMISSION, 0).packageName == MIUI_PERMISSION_MANAGER
    }.getOrDefault(false)

    companion object {
        const val APP_LIST_PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
        private const val MIUI_PERMISSION_MANAGER = "com.lbe.security.miui"
    }
}
