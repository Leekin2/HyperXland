package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.describeError
import io.github.leekin2.xhyperisland.xposed.utils.logSafeErrorOnce
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap

/**
 * Guards plugin island view-holder lifecycle callbacks so a bad island payload cannot crash
 * System UI on HyperOS plugin builds that lack try/catch around small-island inflation.
 */
object IslandContentGuardHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandContentGuard]"
    private const val ADAPTER_CLASS =
        "miui.systemui.dynamicisland.module.IslandModuleViewHolderAdapter"

    private val GUARDED_METHODS = setOf(
        "initView",
        "bindData",
        "updateView",
        "showView",
        "hiddenView",
        "updateLeftWidth",
        "updateRightWidth",
        "removeView",
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookLoader(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { pluginLoader ->
            hookLoader(module, pluginLoader)
        }
    }

    private fun hookLoader(module: XposedModule, loader: ClassLoader) {
        val clazz = try {
            Class.forName(ADAPTER_CLASS, false, loader)
        } catch (_: ClassNotFoundException) {
            return
        } catch (e: Throwable) {
            logFailureOnce(module, "load") { "$ADAPTER_CLASS unavailable: ${describeError(e)}" }
            return
        }
        synchronized(hookedClasses) {
            if (!hookedClasses.add(clazz)) return
        }
        var count = 0
        runCatching {
            clazz.declaredMethods
                .filter { it.name in GUARDED_METHODS && it.returnType == Void.TYPE }
                .forEach { method ->
                    method.isAccessible = true
                    module.profiledHook("IslandContentGuardHook", method).intercept { chain ->
                        try {
                            chain.proceed()
                        } catch (t: Throwable) {
                            logSafeErrorOnce("$TAG:${method.name}", t)
                            null
                        }
                    }
                    count++
                }
        }.onFailure {
            logFailureOnce(module, "install") { "$ADAPTER_CLASS hook failed: ${describeError(it)}" }
        }
        if (count > 0) log(module) { "guarded $count methods on $ADAPTER_CLASS" }
    }
}
