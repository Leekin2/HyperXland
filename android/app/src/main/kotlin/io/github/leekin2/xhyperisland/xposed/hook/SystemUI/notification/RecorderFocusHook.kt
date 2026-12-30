package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import io.github.leekin2.xhyperisland.screenrecorder.ScreenRecorderContract
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets the recording island through on Chinese ROMs. There an app that is not signed like System UI
 * needs Xiaomi's online approval before it may use the island, and the screen recorder can miss it;
 * global ROMs skip that check. Answers "allowed" for the recorder package only, all other apps keep
 * Xiaomi's answer. Loaded via [io.github.leekin2.xhyperisland.xposed.HookGates] only when
 * `pref_screen_recorder_island` is enabled.
 */
object RecorderFocusHook : BaseHook() {
    private const val TAG = "HyperIsland[RecorderFocus]"
    private const val OWNER = "RecorderFocusHook"
    internal const val PREF_ENABLED = "pref_screen_recorder_island"

    /** Class to the methods in it that decide by package name. */
    private val TARGETS = mapOf(
        "miui.systemui.notification.focus.FocusNotifUtils" to "canShowFocus",
        "miui.systemui.notification.focus.SignatureChecker" to "checkSignatures",
    )

    @Volatile private var enabled = false

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )

    private val lastAnswers = ConcurrentHashMap<String, String>()

    override fun getTag(): String = TAG

    override val configChangeKey: String = PREF_ENABLED

    override fun onConfigChanged() {
        enabled = ConfigManager.getBoolean(PREF_ENABLED, false)
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        enabled = ConfigManager.getBoolean(PREF_ENABLED, false)
        hookLoader(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { loader ->
            hookLoader(module, loader)
        }
    }

    private fun hookLoader(module: XposedModule, loader: ClassLoader) {
        for ((className, methodName) in TARGETS) {
            val clazz = try {
                Class.forName(className, false, loader)
            } catch (_: ClassNotFoundException) {
                continue
            } catch (t: Throwable) {
                logWarn(module, "cannot inspect $className: ${t.brief()}")
                continue
            }
            if (!hookedClasses.add(clazz)) continue
            try {
                val methods = clazz.declaredMethods.filter {
                    it.name == methodName && it.returnType == Boolean::class.javaPrimitiveType
                }
                if (methods.isEmpty()) logWarn(module, "$className.$methodName not found on this ROM")
                methods.forEach { method ->
                    module.profiledHook(OWNER, method).intercept { chain ->
                        val result = chain.proceed()
                        if (!isForRecorder(chain.args)) return@intercept result
                        logAnswer(module, methodName, result)
                        if (enabled && result != true) true else result
                    }
                    log(module) { "hooked $className.$methodName" }
                }
            } catch (t: Throwable) {
                hookedClasses.remove(clazz)
                logError(module, "hook failed: ${t.brief()}")
            }
        }
    }

    /** One line per change, so a log from a phone without the island shows what Xiaomi answered. */
    private fun logAnswer(module: XposedModule, methodName: String, result: Any?) {
        if (!ConfigManager.isDebugLogEnabled()) return
        if (lastAnswers.put(methodName, result.toString()) == result.toString()) return
        log(module) { "recorder $methodName: system answered $result, enabled=$enabled" }
    }

    internal fun isForRecorder(args: List<Any?>): Boolean =
        args.firstOrNull { it is String } == ScreenRecorderContract.TARGET_PACKAGE
}
