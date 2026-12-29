package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.content.Context
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.leekin2.xhyperisland.xposed.utils.SceneBehavior
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object TempHiddenBehaviorHook : BaseHook() {

    internal const val PREF_ENABLED = "pref_temp_hide_behavior_enabled"
    private const val TAG = "HyperIsland[TempHiddenBehavior]"
    private const val WINDOW_VIEW_CONTROLLER_CLASS =
        "miui.systemui.dynamicisland.window.DynamicIslandWindowViewController"
    private const val PREF_LANDSCAPE_DISABLE_FULLSCREEN =
        "pref_temp_hide_fullscreen_landscape_disable"

    private val hookedClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val invokingWithFilteredArgs = ThreadLocal.withInitial { false }

    private val started = AtomicBoolean()
    private val controllers = ArrayList<Controller>()
    private var withRules = false
    @Volatile private var appContext: Context? = null

    private class Controller(val type: Class<*>, val scenes: TempHideSceneHook?)

    override fun getTag() = TAG

    fun rulesOn(): Boolean = ConfigManager.getBoolean(PREF_ENABLED, false)

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (!started.compareAndSet(false, true)) return
        runCatching { LockscreenNotificationShade.install(module, param.defaultClassLoader) }
            .onFailure { logFailureOnce(module, "lockscreen-notification-shade") {
                "host lockscreen shade state unavailable: ${it.brief()}"
            } }
        hookClasses(module, param.defaultClassLoader)
        io.github.leekin2.xhyperisland.xposed.utils.HookUtils.hookDynamicClassLoaders(
            module,
            ClassLoader.getSystemClassLoader()
        ) { classLoader -> hookClasses(module, classLoader) }
    }

    /** Adds the user's hiding rules, to the windows that already exist as well. */
    fun applyRules(module: XposedModule) {
        AppStart.onReady(TAG) { app -> appContext = app.applicationContext }
        val known = synchronized(controllers) {
            if (withRules) return
            withRules = true
            controllers.toList()
        }
        known.forEach { applyRules(module, it) }
    }

    private fun hookClasses(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedClassLoaders.add(clId)) return
        var hookedAny = false
        hookedAny = hookWindowViewController(module, classLoader) || hookedAny
        if (!hookedAny) hookedClassLoaders.remove(clId)
    }

    private fun hookWindowViewController(module: XposedModule, classLoader: ClassLoader): Boolean {
        val clazz = runCatching { classLoader.loadClass(WINDOW_VIEW_CONTROLLER_CLASS) }.getOrNull()
            ?: return false
        val scenes = runCatching { TempHideSceneHook(clazz).also { it.followEvents(module) } }
            .onFailure { logError(module, "scene hooks unavailable: ${it.brief()}") }
            .getOrNull()
        runCatching { scenes?.allowLockscreenExpand(module) }
            .onFailure { logError(module, "lock screen expansion unavailable: ${it.brief()}") }
        val controller = Controller(clazz, scenes)
        val rulesWanted = synchronized(controllers) {
            controllers += controller
            withRules
        }
        if (rulesWanted) applyRules(module, controller)
        return true
    }

    private fun applyRules(module: XposedModule, controller: Controller) {
        val clazz = controller.type
        var count = 0
        hookStatusBarAppearance(module, clazz) { count++ }
        hookCanEnterAppState(module, clazz) { count++ }
        if (HyperOsVersionUtil.getMajorVersion() == 3) {
            // OS3 consumes the raw panel state for both island visibility and the touch region.
            hookBooleanMethod(module, clazz, "lockScreen", { !HideBehavior.SCREEN_LOCKED.enabled() }) { count++ }
            hookBooleanMethod(module, clazz, "notificationAppearance", { !HideBehavior.NOTIFICATION_CENTER.enabled() }) {
                count++
            }
            // This signal keeps the island up while an app is pinned; without it the island leaves with the status bar.
            hookBooleanMethod(module, clazz, "screenPinningActive", { HideBehavior.SCREEN_PINNING.enabled() }) { count++ }
            hookLegacyNotificationPanelHeight(module, clazz) { count++ }
        } else {
            runCatching { count += controller.scenes?.applyRules(module) ?: 0 }
                .onFailure { logError(module, "scene rules unavailable: ${it.brief()}") }
        }
        log(module) { "hiding rules in place, hooks=$count" }
    }

    private fun hookCanEnterAppState(
        module: XposedModule,
        clazz: Class<*>,
        onHooked: () -> Unit,
    ) {
        clazz.declaredMethods
            .filter {
                it.name == "canEnterAppState" &&
                    it.returnType == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                module.profiledHook("TempHiddenBehaviorHook", method).intercept { chain ->
                    val enabled = HideBehavior.FOREGROUND_APP.enabled()
                    log(module) { "${clazz.simpleName}.canEnterAppState enabled=$enabled blocked=${!enabled}" }
                    if (enabled) chain.proceed() else false
                }
                onHooked()
            }
    }

    private fun hookBooleanMethod(
        module: XposedModule,
        clazz: Class<*>,
        methodName: String,
        dropped: () -> Boolean,
        onHooked: () -> Unit,
    ) {
        clazz.declaredMethods
            .filter { it.name == methodName && it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                module.profiledHook("TempHiddenBehaviorHook", method).intercept { chain ->
                    if (invokingWithFilteredArgs.get() == true) return@intercept chain.proceed()
                    // 模块自己发起的临时隐藏（例如截屏时隐藏超级岛）不受场景开关约束，直接放行。
                    if (TempHideOverride.isActive()) return@intercept chain.proceed()
                    val original = chain.args.getOrNull(0)
                    val blocked = original == true && dropped()
                    log(module) { "${clazz.simpleName}.$methodName original=$original blocked=$blocked" }
                    if (blocked) {
                        invokeWithFilteredArgs(method, chain.thisObject, false)
                    } else {
                        chain.proceed()
                    }
                }
                onHooked()
        }
    }

    private fun hookLegacyNotificationPanelHeight(
        module: XposedModule,
        clazz: Class<*>,
        onHooked: () -> Unit,
    ) {
        val method = clazz.declaredMethods.firstOrNull {
            it.name == "notificationPanelExpandHeightChanged" &&
                it.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType, Float::class.javaPrimitiveType))
        } ?: return
        module.profiledHook("TempHiddenBehaviorHook", method).intercept { chain ->
            val height = chain.args.getOrNull(0) as? Float
            val threshold = chain.args.getOrNull(1) as? Float
            if (invokingWithFilteredArgs.get() == true || TempHideOverride.isActive() ||
                height == null || height <= 0f || threshold == null || HideBehavior.NOTIFICATION_CENTER.enabled()
            ) {
                chain.proceed()
            } else {
                invokeWithFilteredArgs(method, chain.thisObject, 0f, threshold)
            }
        }
        onHooked()
    }

    private fun hookStatusBarAppearance(
        module: XposedModule,
        clazz: Class<*>,
        onHooked: () -> Unit,
    ) {
        clazz.declaredMethods
            .filter { it.name == "statusBarAppearance" && it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                module.profiledHook("TempHiddenBehaviorHook", method).intercept { chain ->
                    if (invokingWithFilteredArgs.get() == true) return@intercept chain.proceed()
                    // 模块自己发起的临时隐藏（例如截屏时隐藏超级岛）不受场景开关约束，直接放行。
                    if (TempHideOverride.isActive()) return@intercept chain.proceed()
                    val original = chain.args.getOrNull(0) as? Boolean
                    val fullscreenEnabled = HideBehavior.FULLSCREEN.enabled()
                    val landscapeDisable = ConfigManager.getBoolean(
                        PREF_LANDSCAPE_DISABLE_FULLSCREEN,
                        false
                    )
                    val interceptionCandidate = original == true && !fullscreenEnabled
                    val isLandscape = interceptionCandidate && landscapeDisable &&
                        appContext?.let(SceneBehavior::isLandscape) == true
                    val blocked = interceptionCandidate && !isLandscape
                    if (blocked) {
                        invokeWithFilteredArgs(method, chain.thisObject, false)
                    } else {
                        chain.proceed()
                    }
                }
                onHooked()
            }
    }

    private fun invokeWithFilteredArgs(method: Method, target: Any?, vararg args: Any?): Any? {
        invokingWithFilteredArgs.set(true)
        return try {
            method.isAccessible = true
            method.invoke(target, *args)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        } finally {
            invokingWithFilteredArgs.set(false)
        }
    }

    private enum class HideBehavior(private val prefKey: String, private val hiddenBySystem: Boolean = true) {
        SCREEN_PINNING("pref_temp_hide_screen_pinning", hiddenBySystem = false),
        SCREEN_LOCKED("pref_temp_hide_screen_locked"),
        NOTIFICATION_CENTER("pref_temp_hide_notification_center"),
        FULLSCREEN("pref_temp_hide_fullscreen"),
        FOREGROUND_APP("pref_temp_hide_foreground_app");

        fun enabled(): Boolean = if (rulesOn()) ConfigManager.getBoolean(prefKey, hiddenBySystem) else hiddenBySystem
    }
}
