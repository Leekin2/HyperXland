package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.os.Bundle
import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.xposed.islanddispatch.ClosedIsland
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

object ActiveIslandDismissHook : BaseHook() {
    private const val TAG = "HyperIsland[IslandDismiss]"
    private const val FOCUS_NOTIFICATION_CONTROLLER_CLASS =
        "miui.systemui.notification.focus.FocusNotificationController"
    private const val ISLAND_WINDOW_CONTROLLER_CLASS =
        "miui.systemui.dynamicisland.window.DynamicIslandWindowViewController"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val EXTRA_SOURCE = "hyperisland_source_pkg"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"

    private val mainHandler = SafeHandler(TAG)
    private val hookedClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val pendingDismissals = ConcurrentHashMap<String, PendingDismissal>()

    private class PendingDismissal {
        @Volatile var cancelled = false
        var expectedSbn: StatusBarNotification? = null
        lateinit var runnable: Runnable
    }

    @Volatile
    private var focusControllerRef: WeakReference<Any>? = null

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookFocusNotificationController(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            hookFocusNotificationController(module, classLoader)
        }
    }

    fun dismiss(notificationKey: String, expectedSbn: StatusBarNotification? = null) {
        if (notificationKey.isBlank()) return
        val request = PendingDismissal()
        request.expectedSbn = expectedSbn ?: focusControllerRef?.get()?.let {
            resolveSbn(it, notificationKey)
        }
        request.runnable = Runnable {
            if (request.cancelled || pendingDismissals[notificationKey] !== request) {
                diag { "stale dismiss ignored key=$notificationKey" }
                return@Runnable
            }
            pendingDismissals.remove(notificationKey, request)
            val controller = focusControllerRef?.get()
            if (controller == null) {
                diag { "focus controller unavailable key=$notificationKey" }
                return@Runnable
            }
            val currentSbn = resolveSbn(controller, notificationKey)
            if (request.expectedSbn != null && !sameNotification(currentSbn, request.expectedSbn)) {
                diag { "stale dismiss ignored after notification replacement key=$notificationKey" }
                return@Runnable
            }
            try {
                // OS4 的 removeByKey 会同时删除通知中心使用的 FocusNotificationContent
                // 和岛数据，通知本体仍存在时会留下空白通知。OS3/OS4 均优先探测并调用
                // “只移除岛”的内部入口；没有该入口的旧版再回退到原有 removeByKey。
                val updateNoFloat = resolveIslandUpdateNoFloat(controller, notificationKey)
                val islandOnly = controller.javaClass.declaredMethods.firstOrNull {
                    it.name == "removeIslandDataByKey" && it.parameterCount == 2 &&
                        it.parameterTypes[0] == String::class.java &&
                        it.parameterTypes[1] == Boolean::class.javaPrimitiveType
                }
                if (islandOnly != null) {
                    islandOnly.isAccessible = true
                    islandOnly.invoke(controller, notificationKey, updateNoFloat)
                    diag { "focus island-only remove invoked key=$notificationKey" }
                    return@Runnable
                }
                if (removeShownIsland(controller, notificationKey, updateNoFloat)) {
                    diag { "island taken off the window key=$notificationKey" }
                    return@Runnable
                }

                val direct = controller.javaClass.declaredMethods.firstOrNull {
                    it.name == "removeByKey" && it.parameterCount == 1 &&
                        it.parameterTypes[0] == String::class.java
                }
                if (direct != null) {
                    direct.isAccessible = true
                    direct.invoke(controller, notificationKey)
                } else {
                    val synthetic = controller.javaClass.declaredMethods.firstOrNull {
                        it.name == "access\$removeByKey" && it.parameterCount == 2 &&
                            it.parameterTypes[1] == String::class.java
                    } ?: error("removeByKey method unavailable")
                    synthetic.isAccessible = true
                    synthetic.invoke(null, controller, notificationKey)
                }
                diag { "focus removeByKey invoked key=$notificationKey" }
            } catch (e: Throwable) {
                diag { "focus removeByKey failed key=$notificationKey " +
                        "error=${e.brief()}" }
            }
        }
        pendingDismissals.put(notificationKey, request)?.let { previous ->
            previous.cancelled = true
            mainHandler.removeCallbacks(previous.runnable)
        }
        mainHandler.post(request.runnable)
    }

    /** Main thread. False also while HyperOS does not know the notification yet. */
    internal fun isOurs(notificationKey: String): Boolean {
        val controller = focusControllerRef?.get() ?: return false
        return resolveSbn(controller, notificationKey)?.let(::isOwnIslandNotification) == true
    }

    /**
     * Whether HyperOS has an island of this notification on screen. Its list also holds the islands whose time was
     * up and the cards that came without one.
     */
    internal fun isShown(notificationKey: String): Boolean = safelyOr(TAG, false) {
        val controller = focusControllerRef?.get() ?: return@safelyOr false
        (readField(controller, "islandShowingMap") as? Map<*, *>)?.containsKey(notificationKey) == true &&
            (readField(controller, "islandTimeoutRemovedList") as? Collection<*>)?.contains(notificationKey) != true &&
            !ClosedIsland.isMarkedIn(
                resolveSbn(controller, notificationKey)?.notification?.extras?.getString("miui.focus.param"),
            )
    }

    fun invalidate(notificationKey: String) {
        invalidateDismissals(notificationKey)
    }

    /**
     * A notification update can reuse the same key. Invalidate dismiss work that
     * was queued for the previous contents before it can remove the new island.
     */
    private fun invalidateDismissals(notificationKey: String) {
        if (notificationKey.isBlank()) return
        pendingDismissals.remove(notificationKey)?.let { request ->
            request.cancelled = true
            mainHandler.removeCallbacks(request.runnable)
        }
    }

    private fun resolveIslandUpdateNoFloat(controller: Any, notificationKey: String): Boolean {
        val sbn = resolveSbn(controller, notificationKey)
        return sbn?.notification?.extras
            ?.getBoolean("miui.island.updateNoFloat", false) == true
    }

    /**
     * HyperOS 3 has no step of its own for this: its removeByKey also takes the card out of the panel, although
     * the notification is still there. These are the calls it makes for the island alone.
     */
    private fun removeShownIsland(controller: Any, notificationKey: String, updateNoFloat: Boolean): Boolean {
        val shown = readField(controller, "islandShowingMap") as? MutableMap<*, *> ?: return false
        if (!shown.containsKey(notificationKey)) return true
        val creator = call(readField(controller, "windowViewCreator"), "get")
        val window = call(call(creator, "getWindowView"), "getWindowViewController") ?: return false
        val remove = window.javaClass.methods.firstOrNull {
            it.name == "removeDynamicIslandView" && it.parameterCount == 2 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == Boolean::class.javaPrimitiveType
        } ?: return false
        shown.remove(notificationKey)
        remove.invoke(window, notificationKey, updateNoFloat)
        return true
    }

    private fun call(target: Any?, name: String): Any? =
        target?.javaClass?.methods?.firstOrNull { it.name == name && it.parameterCount == 0 }
            ?.apply { isAccessible = true }
            ?.invoke(target)

    private fun resolveSbn(controller: Any, notificationKey: String): StatusBarNotification? =
        (readField(controller, "sbnMap") as? Map<*, *>)?.get(notificationKey) as? StatusBarNotification

    private fun readField(target: Any, name: String): Any? {
        var current: Class<*>? = target.javaClass
        while (current != null) {
            val clazz = current
            val field = runCatching { clazz.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(target)
                }.getOrNull()
            }
            current = clazz.superclass
        }
        return null
    }

    private fun sameNotification(
        current: StatusBarNotification?,
        expected: StatusBarNotification?,
    ): Boolean {
        if (current === expected) return true
        if (current == null || expected == null) return false
        return current.key == expected.key &&
            current.postTime == expected.postTime &&
            current.uid == expected.uid &&
            current.id == expected.id &&
            current.tag == expected.tag
    }

    private fun hookFocusNotificationController(module: XposedModule, classLoader: ClassLoader) {
        val classLoaderId = System.identityHashCode(classLoader)
        if (!hookedClassLoaders.add(classLoaderId)) return
        try {
            val clazz = try {
                classLoader.loadClass(FOCUS_NOTIFICATION_CONTROLLER_CLASS)
            } catch (_: ClassNotFoundException) {
                hookedClassLoaders.remove(classLoaderId)
                return
            }
            clazz.declaredConstructors.forEach { constructor ->
                module.profiledHook("ActiveIslandDismissHook", constructor).intercept { chain ->
                    val result = chain.proceed()
                    focusControllerRef = WeakReference(chain.thisObject)
                    result
                }
            }
            clazz.declaredMethods
                .filter { it.name == "onNotificationPosted" && it.parameterCount >= 1 }
                .forEach { method ->
                    module.profiledHook("ActiveIslandDismissHook", method).intercept { chain ->
                        val sbn = chain.args.getOrNull(0) as? StatusBarNotification
                        if (sbn != null) {
                            focusControllerRef = WeakReference(chain.thisObject)
                            invalidateDismissals(sbn.key)
                            if (isOwnIslandNotification(sbn)) {
                                clearTimeoutRemovedKey(chain.thisObject, sbn.key)
                            }
                            //diag("focus controller captured key=${sbn.key}")
                        }
                        chain.proceed()
                    }
                }
        } catch (_: Throwable) {
            hookedClassLoaders.remove(classLoaderId)
            return
        }
        safely(TAG) { hookAddOfClosedIslands(module, classLoader) }
    }

    /**
     * HyperOS 3 looks at the mark of [ClosedIsland] only when it updates an island. A marked card it does not know
     * yet, such as the first one after an island was closed, would open the island again.
     */
    private fun hookAddOfClosedIslands(module: XposedModule, classLoader: ClassLoader) {
        val window = classLoader.loadClass(ISLAND_WINDOW_CONTROLLER_CLASS)
        if (window.declaredMethods.any { it.name == "handleDismissIsland" }) return
        window.declaredMethods
            .filter {
                it.name == "addDynamicIslandView" && it.parameterCount == 2 && it.returnType == Void.TYPE &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                module.profiledHook("ActiveIslandDismissHook", method).intercept { chain ->
                    if (safelyOr(TAG, false) { isOwnClosedIsland(chain.args[0]) }) null else chain.proceed()
                }
            }
    }

    private fun isOwnClosedIsland(islandData: Any?): Boolean {
        if (!ClosedIsland.isMarked(call(islandData, "getTickerData") as? String)) return false
        val sbn = (call(islandData, "getExtras") as? Bundle)
            ?.getParcelable("miui.sbn", StatusBarNotification::class.java) ?: return false
        // The card of a counted message is ours, too, but only the counter has an island.
        return isOwnIslandNotification(sbn) || sbn.notification?.extras?.containsKey(EXTRA_SOURCE) == true
    }

    private fun isOwnIslandNotification(sbn: StatusBarNotification): Boolean =
        sbn.notification?.extras?.getString(EXTRA_OWNER) == OWNER_MARKER

    private fun clearTimeoutRemovedKey(controller: Any, notificationKey: String) {
        var current: Class<*>? = controller.javaClass
        while (current != null) {
            val clazz = current
            val field = runCatching {
                clazz.getDeclaredField("islandTimeoutRemovedList")
            }.getOrNull()
            if (field != null) {
                runCatching {
                    field.isAccessible = true
                    (field.get(controller) as? MutableCollection<*>)?.remove(notificationKey)
                }.onFailure {
                    diag { "timeout-removed cleanup failed key=$notificationKey error=${it.brief()}" }
                }
                return
            }
            current = clazz.superclass
        }
    }

    private inline fun diag(message: () -> String) {
        log { "HyperIsland[IslandDismissDiag] ${message()}" }
    }
}
