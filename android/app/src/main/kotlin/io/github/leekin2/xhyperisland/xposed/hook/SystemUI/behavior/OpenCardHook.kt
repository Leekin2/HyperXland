package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import android.os.SystemClock
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.ActiveIslandDismissHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * HyperOS removes an island when its time is up, even while the user is reading the card they opened from it.
 * For our islands the count waits until that card is closed. HyperOS still does the removing, and it also
 * removes the island on its own a little later should our count ever be lost.
 */
object OpenCardHook : BaseHook() {
    private const val TAG = "HyperIsland[OpenCard]"
    private const val CONTROLLER_CLASS = "miui.systemui.dynamicisland.window.DynamicIslandSafeguardsController"
    private const val LONGEST_COUNT_SECONDS = 300L
    private const val HOLD_SECONDS = 60L
    private const val SPARE_SECONDS = 5L

    /** While a card is open, look again after this time. */
    internal const val RECHECK_MS = 2_000L

    private val hookedLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val main = SafeHandler(TAG)
    private val hold = CardHold(HOLD_SECONDS * 1_000L, SystemClock::elapsedRealtime)

    // Written on the main thread only, like the HyperOS code that starts these counts.
    private val counts = ConcurrentHashMap<String, Runnable>()
    private var windowRef: WeakReference<Any>? = null
    private var removing = false

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookController(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { hookController(module, it) }
    }

    /** Main thread. True while the user is reading the card of the island [key] and it should not close yet. */
    internal fun holds(key: String): Boolean = hold.waits(key, isOpenedByUser(key))

    /** Any thread. True while the island of this notification is on its way out, but not before its time. */
    internal fun isHeld(notificationId: Int): Boolean =
        counts.keys.any { notificationIdOf(it) == notificationId } || hold.isWaiting(notificationId)

    /** Any thread. True while any island card is actively held open past its normal timeout. */
    internal fun isAnyHeld(): Boolean = hold.isAnyWaiting()

    private fun hookController(module: XposedModule, classLoader: ClassLoader) {
        val loaderId = System.identityHashCode(classLoader)
        if (!hookedLoaders.add(loaderId)) return
        val controllerClass = try {
            classLoader.loadClass(CONTROLLER_CLASS)
        } catch (_: ClassNotFoundException) {
            hookedLoaders.remove(loaderId)
            return
        }
        try {
            val window = controllerClass.getDeclaredField("windowView").apply { isAccessible = true }
            val startCount = controllerClass.getDeclaredMethod(
                "delayDeleted", String::class.java, Long::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            module.profiledHook("OpenCardHook", startCount).intercept { chain ->
                val key = chain.args[0] as? String
                val seconds = chain.args[1] as Long
                val controller = chain.thisObject
                if (key == null || removing) return@intercept chain.proceed()
                windowRef = window.get(controller)?.let(::WeakReference)
                counts.remove(key)?.let(main::removeCallbacks)
                hold.forget(key)
                if (seconds !in 1..LONGEST_COUNT_SECONDS || !ActiveIslandDismissHook.isOurs(key)) {
                    return@intercept chain.proceed()
                }
                val result = chain.proceed(arrayOf<Any?>(key, seconds + HOLD_SECONDS + SPARE_SECONDS))
                count(startCount, WeakReference(controller), key, seconds * 1_000L)
                result
            }
        } catch (e: Throwable) {
            hookedLoaders.remove(loaderId)
            logError(module, "island timer not hooked: ${e.brief()}")
        }
    }

    private fun count(startCount: Method, controller: WeakReference<Any>, key: String, delayMs: Long) {
        val done = Runnable {
            safely(TAG) {
                counts.remove(key)
                val target = controller.get()
                if (target == null) {
                    hold.forget(key)
                    return@safely
                }
                if (holds(key)) {
                    count(startCount, controller, key, RECHECK_MS)
                    return@safely
                }
                removing = true
                try {
                    startCount.invoke(target, key, 0L)
                } finally {
                    removing = false
                }
            }
        }
        counts[key] = done
        main.postDelayed(done, delayMs)
    }

    private fun isOpenedByUser(key: String): Boolean {
        val window = windowRef?.get() ?: return false
        if (call(window, "isUserExpanded") != true) return false
        val content = call(window, "getCurrentExpandedState") ?: return false
        return call(call(content, "getCurrentIslandData"), "getKey") == key
    }

    private fun call(target: Any?, name: String): Any? =
        target?.javaClass?.methods?.firstOrNull { it.name == name && it.parameterCount == 0 }?.invoke(target)
}
