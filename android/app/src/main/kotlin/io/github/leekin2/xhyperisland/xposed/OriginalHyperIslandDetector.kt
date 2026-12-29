package io.github.leekin2.xhyperisland.xposed

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContextWrapper
import android.content.IntentFilter
import io.github.leekin2.xhyperisland.data.OriginalHyperIslandPolicy
import io.github.leekin2.xhyperisland.xposed.utils.HookGuardState
import io.github.leekin2.xhyperisland.xposed.utils.safeHook
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Load-order-independent in-process detector for the original HyperIsland module inside System UI.
 *
 * Installed only when `io.github.hyperisland` is installed and package-enabled (and `runWithOriginal`
 * is off). It watches three signals that do not depend on module load order:
 * 1. `ContextImpl.registerReceiverInternal` (fallback: `registerReceiver`) for any `io.github.hyperisland.*`
 *    broadcast action (unobfuscatable by R8), receiver class, or permission.
 * 2. `Application.onCreate` at lower-than-default priority so an already-hooked original module appears on
 *    the call stack regardless of which module loaded first.
 * 3. `LoadedApk.mReceivers` after `Application.onCreate` finishes, in case a receiver registered earlier.
 *
 * If the original module is detected while our hooks are running, [HookGuardState.disarmAll] immediately
 * unhooks and bypasses every xHyperIsland hook so duplicate islands cannot appear.
 */
internal object OriginalHyperIslandDetector {
    private const val TAG = "HyperIsland[OriginalDetector]"

    private val armed = AtomicBoolean(false)

    @Volatile private var detected = false
    @Volatile private var disarmedOnDetect = false
    @Volatile private var standby = false
    @Volatile private var allowCoexist = false

    fun isDetected(): Boolean = detected

    fun isDisarmed(): Boolean = disarmedOnDetect

    fun isInStandby(): Boolean = standby || disarmedOnDetect

    fun markStandby(isStandby: Boolean) {
        standby = isStandby
    }

    fun arm(
        module: XposedModule,
        param: PackageLoadedParam,
        runWithOriginal: Boolean,
        alreadyStandby: Boolean,
    ) {
        allowCoexist = runWithOriginal
        if (alreadyStandby) standby = true
        if (!armed.compareAndSet(false, true)) return

        hookRegisterReceiver(module, param.defaultClassLoader)
        hookApplicationOnCreate(module, param.defaultClassLoader)
    }

    private fun hookRegisterReceiver(module: XposedModule, classLoader: ClassLoader) {
        val contextImpl = runCatching { classLoader.loadClass("android.app.ContextImpl") }.getOrNull() ?: return
        val targets = contextImpl.declaredMethods
            .filter { it.name == "registerReceiverInternal" }
            .ifEmpty { contextImpl.declaredMethods.filter { it.name == "registerReceiver" } }
        for (method in targets) {
            runCatching {
                module.safeHook(TAG, method).intercept { chain ->
                    if (!detected) {
                        inspectRegisterArgs(module, chain.args)
                    }
                    chain.proceed()
                }
            }
        }
    }

    private fun hookApplicationOnCreate(module: XposedModule, classLoader: ClassLoader) {
        val method = runCatching {
            classLoader.loadClass("android.app.Application").getDeclaredMethod("onCreate")
        }.getOrNull() ?: return
        runCatching {
            module.safeHook(TAG, method)
                .setPriority(XposedInterface.PRIORITY_DEFAULT - 10)
                .intercept { chain ->
                    if (!detected && OriginalHyperIslandPolicy.hasOriginalStackFrame(Thread.currentThread().stackTrace)) {
                        onDetected(module, "appOnCreateStack")
                    }
                    val result = chain.proceed()
                    if (!detected) {
                        val app = chain.thisObject as? Application
                        if (app != null && hasOriginalReceiverInLoadedApk(app)) {
                            onDetected(module, "loadedApkReceivers")
                        }
                    }
                    result
                }
        }
    }

    private fun inspectRegisterArgs(module: XposedModule, args: List<Any?>) {
        var receiverClass: String? = null
        var permission: String? = null
        val actions = ArrayList<String>(2)
        for (arg in args) {
            when (arg) {
                is BroadcastReceiver -> receiverClass = arg.javaClass.name
                is IntentFilter -> {
                    val count = arg.countActions()
                    for (index in 0 until count) {
                        arg.getAction(index)?.let { actions.add(it) }
                    }
                }
                is String -> if (arg == OriginalHyperIslandPolicy.ORIGINAL_SEND_PERMISSION) permission = arg
            }
        }
        if (OriginalHyperIslandPolicy.matchesOriginalSignal(actions, receiverClass, permission)) {
            onDetected(module, "registerReceiver")
        }
    }

    private fun hasOriginalReceiverInLoadedApk(app: Application): Boolean = runCatching {
        var ctx: Any? = app
        while (ctx is ContextWrapper) {
            ctx = ctx.baseContext
        }
        if (ctx == null) return@runCatching false
        val pkgInfoField = ctx.javaClass.getDeclaredField("mPackageInfo").apply { isAccessible = true }
        val loadedApk = pkgInfoField.get(ctx) ?: return@runCatching false
        val receiversField = loadedApk.javaClass.getDeclaredField("mReceivers").apply { isAccessible = true }
        val byContext = receiversField.get(loadedApk) as? Map<*, *> ?: return@runCatching false
        for (inner in byContext.values) {
            val receiverMap = inner as? Map<*, *> ?: continue
            for (receiver in receiverMap.keys) {
                if (receiver != null &&
                    OriginalHyperIslandPolicy.matchesOriginalSignal(receiverClassName = receiver.javaClass.name)
                ) {
                    return@runCatching true
                }
            }
        }
        false
    }.getOrDefault(false)

    private fun onDetected(module: XposedModule, source: String) {
        if (detected) return
        detected = true
        module.logWarn(TAG, "original HyperIsland detected in process via $source")
        if (!allowCoexist) {
            disarmedOnDetect = true
            standby = true
            HookGuardState.disarmAll()
            module.logWarn(TAG, "disarmed xHyperIsland hooks to avoid duplicate islands")
        }
    }
}
