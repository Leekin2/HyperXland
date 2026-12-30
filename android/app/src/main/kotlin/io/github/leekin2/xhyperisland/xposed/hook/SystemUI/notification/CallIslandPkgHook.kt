package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import android.os.Bundle
import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap

/**
 * Sets `miui.pkg.name` on the plugin's `DynamicIslandData` bundle exclusively for our own ongoing
 * call proxy islands, so HyperOS's native `EnterApp`/`ExitApp` flow hides the call island while
 * the calling app is in the foreground and restores it when the app moves to the background.
 *
 * Modifying only the plugin bundle (instead of `miui.targetPkg` on the System UI notification)
 * avoids side effects in `HeadsUpCoordinator`, `IconManager`, `MiuiNotificationCenter`, and
 * `FocusNotifUtils.canShowFocus`. Loaded via [io.github.leekin2.xhyperisland.xposed.HookGates]
 * only when `pref_call_island` is enabled.
 */
object CallIslandPkgHook : BaseHook() {
    private const val TAG = "HyperIsland[CallPkg]"
    private const val OWNER = "CallIslandPkgHook"
    private const val CONTROLLER_CLASS =
        "miui.systemui.notification.focus.FocusNotificationController"
    private const val SYSTEM_UI_PKG = "com.android.systemui"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"
    private const val EXTRA_SOURCE_PKG = "hyperisland_source_pkg"
    private const val EXTRA_MIUI_PKG = "miui.pkg.name"

    /** Marks a proxy notification created specifically for an ongoing VoIP call island. */
    const val EXTRA_CALL_PROXY = "hyperisland_call_proxy"

    @Volatile private var enabled = false

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )

    override fun getTag(): String = TAG

    override val configChangeKey: String = CorePrefKeys.PREF_CALL_ISLAND

    override fun onConfigChanged() {
        enabled = ConfigManager.getBoolean(CorePrefKeys.PREF_CALL_ISLAND, false)
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        enabled = ConfigManager.getBoolean(CorePrefKeys.PREF_CALL_ISLAND, false)
        hookLoader(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { loader ->
            hookLoader(module, loader)
        }
    }

    private fun hookLoader(module: XposedModule, loader: ClassLoader) {
        val clazz = try {
            Class.forName(CONTROLLER_CLASS, false, loader)
        } catch (_: ClassNotFoundException) {
            return
        } catch (t: Throwable) {
            logWarn(module, "cannot inspect $CONTROLLER_CLASS: ${t.brief()}")
            return
        }
        synchronized(hookedClasses) {
            if (!hookedClasses.add(clazz)) return
        }
        try {
            val target = clazz.declaredMethods.firstOrNull { method ->
                method.name == "setUpDynamicIslandDataBundle" &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == StatusBarNotification::class.java
            }
            if (target == null) {
                logWarn(module, "$CONTROLLER_CLASS.setUpDynamicIslandDataBundle not found on this ROM")
                return
            }
            module.profiledHook(OWNER, target).intercept { chain ->
                val result = chain.proceed()
                if (!enabled) return@intercept result
                val bundle = result as? Bundle ?: return@intercept result
                val sbn = chain.args.getOrNull(0) as? StatusBarNotification ?: return@intercept result
                safely(TAG) {
                    resolveCallProxyPkg(sbn)?.let { pkg ->
                        bundle.putString(EXTRA_MIUI_PKG, pkg)
                    }
                }
                result
            }
            log(module) { "hooked $CONTROLLER_CLASS.setUpDynamicIslandDataBundle" }
        } catch (t: Throwable) {
            synchronized(hookedClasses) { hookedClasses.remove(clazz) }
            logError(module, "hook failed: ${t.brief()}")
        }
    }

    /** Returns the calling app's package name only when [sbn] is our own call proxy notification. */
    internal fun resolveCallProxyPkg(sbn: StatusBarNotification): String? {
        if (sbn.packageName != SYSTEM_UI_PKG) return null
        val extras = sbn.notification?.extras ?: return null
        return resolveCallProxyPkgFromExtras(extras)
    }

    internal fun resolveCallProxyPkgFromExtras(extras: Bundle): String? {
        if (extras.getString(EXTRA_OWNER) != OWNER_MARKER) return null
        if (!extras.getBoolean(EXTRA_CALL_PROXY, false)) return null
        return extras.getString(EXTRA_SOURCE_PKG)?.trim()?.takeIf { it.isNotEmpty() }
    }
}
