package io.github.leekin2.xhyperisland.xposed

import io.github.leekin2.xhyperisland.data.FeatureDefaults
import io.github.leekin2.xhyperisland.data.ScopePackages
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.provider.Settings
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.core.CrashGuard
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.OriginalHyperIslandPolicy
import io.github.leekin2.xhyperisland.data.SystemUiEffectLevel
import io.github.leekin2.xhyperisland.xposed.diagnostics.IslandPerformanceMonitor
import io.github.leekin2.xhyperisland.xposed.hook.ActiveIslandDismissHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.OpenCardHook
import io.github.leekin2.xhyperisland.xposed.hook.DownloadHook
import io.github.leekin2.xhyperisland.xposed.hook.FocusNotifStatusBarIconHook
import io.github.leekin2.xhyperisland.xposed.hook.IslandBurnInDebugHook
import io.github.leekin2.xhyperisland.xposed.hook.IslandDispatcherHook
import io.github.leekin2.xhyperisland.xposed.hook.PermissionManager.ClipboardToastHook
import io.github.leekin2.xhyperisland.xposed.hook.ScreenRecorder.ScreenRecorderHook
import io.github.leekin2.xhyperisland.xposed.hook.Screenshot.ScreenshotSignalHook
import io.github.leekin2.xhyperisland.xposed.hook.SettingsHomeEntryHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.IslandContentGuardHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.IslandRtlTextHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.FaceUnlockStateHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.KeyguardUnlockStateHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.ScreenshotTempHideHook
import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusReceiver
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.SystemUiEffectLevelHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.UnlockAllFocusHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.lockscreen.LockscreenFaceUnlockUiHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.lockscreen.LockscreenNegativePageHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.lockscreen.LockscreenWidgetPageHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.CardButtonLayoutHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.GenericProgressHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.LabNotificationHooks
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.OwnIslandGateHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.proxy.ProxyNotificationActionHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.proxy.ProxySourceHeadsUpSuppressHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.text.TimerWatcherCompatHook
import io.github.leekin2.xhyperisland.xposed.hook.UnlockFocusAuthHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/**
 * 模块主入口，继承 XposedModule。
 * 框架在各目标进程加载时回调 [onPackageLoaded]，由此分发到各子 Hook。
 */
class HyperIslandModule : XposedModule() {

    private var configManagerInitialized = false

    @Volatile private var crashGuardChecked = false
    @Volatile private var crashGuardTrippedAt: Long? = null
    @Volatile private var crashGuardReported = false

    override fun onPackageLoaded(param: PackageLoadedParam) {
        initializeConfigManager()
        val runWithOriginal = ConfigManager.getBoolean(CorePrefKeys.PREF_RUN_WITH_ORIGINAL, false)
        val confirmedOff = ConfigManager.getBoolean(CorePrefKeys.PREF_ORIGINAL_CONFIRMED_OFF, false)
        val originalState = resolveOriginalHyperIslandState()
        if (OriginalHyperIslandPolicy.shouldStandby(originalState, runWithOriginal, confirmedOff)) {
            logWarn(
                "HyperIsland",
                "standby for ${param.packageName}: originalState=$originalState",
            )
            if (param.packageName == SYSTEM_UI_PACKAGE) {
                OriginalHyperIslandDetector.markStandby(true)
                StatusReceiver.start()
                if (OriginalHyperIslandPolicy.shouldArmRuntimeDetector(originalState, runWithOriginal)) {
                    OriginalHyperIslandDetector.arm(
                        module = this,
                        param = param,
                        runWithOriginal = false,
                        alreadyStandby = true,
                    )
                }
            }
            return
        }
        val trippedAt = evaluateCrashGuardOnce()
        if (trippedAt != null) {
            logWarn(
                "HyperIsland",
                "crash guard tripped for ${param.packageName} at $trippedAt; skipping all hooks",
            )
            if (param.packageName == SYSTEM_UI_PACKAGE) {
                scheduleCrashGuardReport(trippedAt)
            }
            return
        }
        log { "onPackageLoaded: pkg=${param.packageName}" }
        StatusReceiver.start()

        when (param.packageName) {
            SYSTEM_UI_PACKAGE -> {
                if (OriginalHyperIslandPolicy.shouldArmRuntimeDetector(originalState, runWithOriginal)) {
                    OriginalHyperIslandDetector.arm(
                        module = this,
                        param = param,
                        runWithOriginal = runWithOriginal,
                        alreadyStandby = false,
                    )
                }
                whenApplicationIsReady(::withdrawCrashGuardNotice)
                IslandPerformanceMonitor.init(this, param)
                if (SystemUiEffectLevel.fromStoredValue(
                        ConfigManager.getInt(SystemUiEffectLevel.KEY, SystemUiEffectLevel.SYSTEM).toLong(),
                    ) in SystemUiEffectLevel.levels
                ) {
                    SystemUiEffectLevelHook.init(this, param)
                }
                HookUtils.initializeLoaderDiagnostics(this, param.defaultClassLoader)
                if (ConfigManager.getBoolean("pref_face_unlock_island", false)) {
                    FaceUnlockStateHook.init(this, param)
                    KeyguardUnlockStateHook.init(this, param)
                }
                if (ConfigManager.getBoolean("pref_hide_lockscreen_face_unlock_icon", false)) {
                    LockscreenFaceUnlockUiHook.init(this, param)
                }
                if (LockscreenWidgetPageHook.isNegativePageEnabled()) {
                    LockscreenNegativePageHook.init(this, param)
                }
                IslandDispatcherHook.init(this, param)
                OwnIslandGateHook.init(this, param)
                IslandContentGuardHook.init(this, param)
                IslandRtlTextHook.init(this, param)
                GenericProgressHook.init(this, param)
                CardButtonLayoutHook.init(this, param)
                ProxyNotificationActionHook.init(this, param)
                ProxySourceHeadsUpSuppressHook.init(this, param)
                if (BuildConfig.LAB) {
                    LabNotificationHooks.init(this, param)
                }
                ActiveIslandDismissHook.init(this, param)
                OpenCardHook.init(this, param)
                TimerWatcherCompatHook.init(this, param)
                UnlockAllFocusHook.init(this, param)
                FocusNotifStatusBarIconHook.init(this, param)
                IslandBurnInDebugHook.init(this, param)
                ScreenshotTempHideHook.init(this, param)
                HookGates.start(this, param)
            }

            "miui.systemui.plugin" ->
                HookUtils.discoverPluginLoader(this, param.defaultClassLoader)

            "com.android.providers.downloads" ->
                DownloadHook.init(this, param)

            "com.xiaomi.xmsf" ->
                UnlockFocusAuthHook.init(this, param)

            "com.android.settings" ->
                if (ConfigManager.getBoolean("pref_settings_home_entry", FeatureDefaults.SETTINGS_HOME_ENTRY)) {
                    SettingsHomeEntryHook.init(this, param)
                }

            "com.miui.screenrecorder" -> {
                val enabled = ConfigManager.getBoolean("pref_screen_recorder_island", false)
                // Always logged: tells a tester's log apart from "module not loaded here".
                logWarn("HyperIsland", "screen recorder loaded, island enabled=$enabled")
                if (enabled) ScreenRecorderHook.init(this, param)
            }

            "com.miui.screenshot" ->
                ScreenshotSignalHook.init(this, param)

            "com.miui.securitycenter", "com.lbe.security.miui" -> {
                if (param.packageName == ScopePackages.clipboardToastPackage() &&
                    ConfigManager.getBoolean(ClipboardToastHook.KEY_ENABLED, false)
                ) {
                    ClipboardToastHook.init(this, param)
                }
            }

            "com.milink.service" ->
                if (LockscreenWidgetPageHook.isDeviceCenterMode()) {
                    LockscreenNegativePageHook.init(this, param)
                }

        }
    }

    private fun evaluateCrashGuardOnce(): Long? {
        if (crashGuardChecked) return crashGuardTrippedAt
        synchronized(this) {
            if (crashGuardChecked) return crashGuardTrippedAt
            crashGuardTrippedAt = checkCrashGuard()
            crashGuardChecked = true
            return crashGuardTrippedAt
        }
    }

    private fun checkCrashGuard(): Long? = runCatching {
        val systemContext = getSystemContext() ?: return@runCatching null
        val processName = Application.getProcessName()
        if (processName.isNullOrBlank()) return@runCatching null
        val am = systemContext.getSystemService(ActivityManager::class.java) ?: return@runCatching null
        if (processName == SYSTEM_UI_PACKAGE) {
            runCatching { am.setProcessStateSummary(CrashGuard.startNote(System.currentTimeMillis())) }
        }
        val crashes = am.getHistoricalProcessExitReasons(null, 0, 0)
            .filter { it.processName == processName && it.reason in CRASH_REASONS }
            .map { CrashGuard.Crash(it.timestamp, CrashGuard.livedMs(it.processStateSummary, it.timestamp)) }
        val resetAt = ConfigManager.getLong(CorePrefKeys.PREF_GUARD_RESET_AT, 0L)
        val installedAt = runCatching {
            systemContext.packageManager.getPackageInfo(MODULE_PACKAGE, 0).lastUpdateTime
        }.getOrDefault(0L)
        CrashGuard.trippedAt(crashes, maxOf(resetAt, installedAt))
    }.getOrNull()

    private fun scheduleCrashGuardReport(trippedAt: Long) {
        synchronized(this) {
            if (crashGuardReported) return
            crashGuardReported = true
        }
        whenApplicationIsReady { reportCrashGuard(it, trippedAt) }
    }

    /** The application object is created a little after the package was loaded. */
    private fun whenApplicationIsReady(action: (Context) -> Unit) {
        val handler = SafeHandler(CRASH_GUARD_TAG)
        var attempts = 0
        val task = object : Runnable {
            override fun run() {
                val app = getCurrentApplication()
                if (app != null) {
                    action(app)
                } else if (++attempts < 12) {
                    handler.postDelayed(this, 500L)
                }
            }
        }
        handler.post(task)
    }

    /** The hooks run again, so the notice of the last pause is out of date. */
    private fun withdrawCrashGuardNotice(context: Context) {
        if (Settings.Global.getString(context.contentResolver, CrashGuard.GLOBAL_KEY) == null) return
        context.getSystemService(NotificationManager::class.java)?.cancel(CRASH_GUARD_NOTIF_ID)
    }

    private fun reportCrashGuard(context: Context, trippedAt: Long) {
        val resolver = context.contentResolver
        val value = trippedAt.toString()
        val previous = runCatching { Settings.Global.getString(resolver, CrashGuard.GLOBAL_KEY) }.getOrNull()
        runCatching { Settings.Global.putString(resolver, CrashGuard.GLOBAL_KEY, value) }
        if (previous == value) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val mc = context.moduleContext()
        val title = mc.getString(R.string.crash_guard_title)
        val summary = mc.getString(R.string.crash_guard_summary)
        val channel = NotificationChannel(
            CRASH_GUARD_CHANNEL_ID,
            title,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(MODULE_PACKAGE)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                CRASH_GUARD_NOTIF_ID,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val icon = runCatching {
            Icon.createWithResource(mc, R.drawable.ic_launcher_monochrome)
        }.getOrElse {
            Icon.createWithResource(context, android.R.drawable.stat_sys_warning)
        }
        val notification = Notification.Builder(context, CRASH_GUARD_CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(Notification.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .apply { if (contentIntent != null) setContentIntent(contentIntent) }
            .build()
        nm.notify(CRASH_GUARD_NOTIF_ID, notification)
    }

    private fun getSystemContext(): Context? = runCatching {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val thread = activityThreadClass.getMethod("currentActivityThread").invoke(null)
            ?: return@runCatching null
        activityThreadClass.getMethod("getSystemContext").invoke(thread) as? Context
    }.getOrNull()

    private fun getCurrentApplication(): Application? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Application
    }.getOrNull()

    private fun resolveOriginalHyperIslandState() = runCatching {
        val context = getSystemContext()
        val appInfo = context?.let {
            runCatching { it.packageManager.getApplicationInfo(ORIGINAL_HYPERISLAND_PACKAGE, 0) }.getOrNull()
        }
        val storedLsposed = OriginalHyperIslandPolicy.parseStoredLsposedState(
            ConfigManager.getString(CorePrefKeys.PREF_ORIGINAL_LSPOSED_STATE, ""),
        )
        OriginalHyperIslandPolicy.resolveState(
            installed = appInfo != null,
            packageEnabled = appInfo?.enabled == true,
            detectedInProcess = OriginalHyperIslandDetector.isDetected(),
            lsposedDbEnabled = storedLsposed,
        )
    }.getOrDefault(io.github.leekin2.xhyperisland.data.OriginalModuleState.NOT_INSTALLED)

    private fun initializeConfigManager() {
        if (!configManagerInitialized) {
            ConfigManager.init(this)
            configManagerInitialized = true
        }
    }

    companion object {
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val MODULE_PACKAGE = "io.github.leekin2.xhyperisland"
        private const val ORIGINAL_HYPERISLAND_PACKAGE = "io.github.hyperisland"
        private const val CRASH_GUARD_TAG = "HyperIsland[CrashGuard]"
        private const val CRASH_GUARD_CHANNEL_ID = "xhyperisland_crash_guard"
        private const val CRASH_GUARD_NOTIF_ID = 0x58484347
        private val CRASH_REASONS = setOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        )
    }
}
