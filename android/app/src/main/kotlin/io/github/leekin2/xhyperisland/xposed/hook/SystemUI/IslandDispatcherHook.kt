package io.github.leekin2.xhyperisland.xposed.hook

import android.app.KeyguardManager
import android.os.PowerManager
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.OriginalHyperIslandDetector
import io.github.leekin2.xhyperisland.xposed.diagnostics.IslandPerformanceMonitor
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.FaceUnlockFocusController
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.KeyguardUnlockStateHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModule

/**
 * 在 SystemUI 进程中注册 [IslandDispatcher] 的轻量 Hook。
 */
object IslandDispatcherHook : BaseHook() {

    private const val TAG = "HyperIsland[DispatcherHook]"
    @Volatile private var hooked = false

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (hooked) return
        synchronized(this) {
            if (hooked) return
            hooked = true
        }
        AppStart.onReady(TAG) { app ->
            if (OriginalHyperIslandDetector.isInStandby()) return@onReady
            IslandDispatcher.register(app, module)
            IslandPerformanceMonitor.registerReceiver(app)
            ConfigManager.init(module)
            if (ConfigManager.getBoolean("pref_face_unlock_island", false)) {
                KeyguardUnlockStateHook.registerScreenReceiver(app)
                val locked = app.getSystemService(KeyguardManager::class.java)
                    ?.isKeyguardLocked == true
                val interactive = app.getSystemService(PowerManager::class.java)
                    ?.isInteractive == true
                FaceUnlockFocusController.initialize(app, locked, interactive)
            }
        }
    }
}
