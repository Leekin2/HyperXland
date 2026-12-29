package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.animation.Animator
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.data.IslandDataManager
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.MainRefresh
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.concurrent.atomic.AtomicBoolean

object ChargeIslandHook : BaseHook() {

    private const val TAG = "HyperIsland[ChargeIsland]"
    private const val PREF_ENABLED = "pref_charge_island"
    private const val PREF_BLOCKED = "pref_charge_island_blocked"
    private const val PREF_LEFT_MODE = "pref_charge_island_left_mode"
    private const val PREF_RIGHT_MODE = "pref_charge_island_right_mode"
    private const val PREF_DURATION_MODE = "pref_charge_island_duration_mode"
    private const val PREF_DURATION_SECONDS = "pref_charge_island_duration_seconds"
    private const val PREF_OUTER_GLOW = "pref_charge_island_outer_glow"

    private const val MODE_DEFAULT = "default"
    private const val MODE_POWER = IslandDataManager.MODE_POWER
    private const val MODE_VOLTAGE = IslandDataManager.MODE_VOLTAGE
    private const val MODE_CURRENT = IslandDataManager.MODE_CURRENT
    private const val MODE_LEVEL = IslandDataManager.MODE_LEVEL
    private const val MODE_TEMPERATURE = IslandDataManager.MODE_TEMPERATURE
    private const val DURATION_DEFAULT = "default"
    private const val DURATION_CUSTOM = "custom"
    private const val DURATION_PERSISTENT = "persistent"

    private val DEVICE_NOTIFICATION_CLASS_NAMES = listOf(
        // HyperOS 新版本实际包名；保留旧包名用于兼容不同 SystemUI 版本。
        "com.android.systemui.devicenotification.listener.DeviceNotificationListenerImpl",
        // HyperOS 3 for Android 15
        "com.android.systemui.statusbar.notification.devicenotification.listener.DeviceNotificationListenerImpl",
        "com.android.systemui.statusbar.notification.DeviceNotificationListenerImpl",
    )

    private val hookedClassLoaders = ConcurrentHashMap.newKeySet<ClassLoader>()
    private val hookedMethods = Collections.newSetFromMap(WeakHashMap<Method, Boolean>())
    private val watchedAttachViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val modelAccessorsByClass: ConcurrentMap<Class<*>, ChargeModelAccessors> = ConcurrentHashMap()
    private val mainHandler = io.github.leekin2.xhyperisland.xposed.utils.SafeHandler(TAG)
    private val screenReceiverRegistered = AtomicBoolean(false)

    @Volatile private var appContext: Context? = null
    @Volatile private var screenInteractive: Boolean = true
    @Volatile private var chargeListenerRef: WeakReference<Any>? = null
    @Volatile private var chargeLeftHolderRef: WeakReference<Any>? = null
    @Volatile private var chargeRightHolderRef: WeakReference<Any>? = null
    @Volatile private var lastLeftViewText: String? = null
    @Volatile private var lastRightViewText: String? = null
    @Volatile private var stockLeftLabel: String? = null
    @Volatile private var chargeShownAtMs: Long = 0L
    @Volatile private var lastAnimDurationMs: Long = 5_000L
    @Volatile private var chargeDurationExtended: Boolean = false
    private val liveTicker = ChargeLiveTicker(
        scheduleTick = { delayMs, task -> mainHandler.postDelayed(task, delayMs) },
        cancelTick = { task -> mainHandler.removeCallbacks(task) },
        isEligible = ::canRunLiveRefresh,
        onTick = ::requestLiveTickSample,
        intervalMsProvider = ::currentRefreshIntervalMs,
    )
    private val configRefresh = MainRefresh(TAG) {
        val enabled = ConfigManager.getBoolean(PREF_ENABLED, false)
        val blocked = ConfigManager.getBoolean(PREF_BLOCKED, false)
        val durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)
        if (ChargePowerPolicy.shouldDismissExtendedChargeIsland(
                extended = chargeDurationExtended,
                enabled = enabled,
                blocked = blocked,
                durationMode = durationMode,
            )
        ) {
            dismissExtendedChargeIsland()
        }
        liveTicker.sync()
    }
    private val dataChangedListener = {
        // Showing a value asks for the next sample; with the screen off that would never end.
        if (screenInteractive && isChargeIslandVisible()) {
            updateChargeViews()
        } else {
            liveTicker.stop()
        }
    }

    override fun getTag() = TAG

    override fun onConfigChanged() = configRefresh.schedule()

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        IslandDataManager.addListener(dataChangedListener)
        AppStart.onReady(TAG) { app ->
            appContext = app
            runCatching { IslandDataManager.register(app) }
            registerScreenStateReceiver(app)
        }
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            if (isEmptyDexPathClassLoader(classLoader)) return@hookDynamicClassLoaders
            hookChargeModel(module, classLoader)
            hookIslandTextHolder(module, classLoader)
        }
        hookChargeModel(module, param.defaultClassLoader)
        hookIslandTextHolder(module, param.defaultClassLoader)
    }

    private fun registerScreenStateReceiver(app: Context) {
        if (!screenReceiverRegistered.compareAndSet(false, true)) return
        runCatching {
            val pm = app.getSystemService(PowerManager::class.java)
            if (pm != null) screenInteractive = pm.isInteractive
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    safely(TAG) {
                        when (intent?.action) {
                            Intent.ACTION_SCREEN_OFF -> {
                                screenInteractive = false
                                liveTicker.stop()
                            }
                            Intent.ACTION_SCREEN_ON -> {
                                screenInteractive = true
                                liveTicker.sync()
                            }
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                app.registerReceiver(receiver, filter)
            }
        }
    }

    private fun hookChargeModel(module: XposedModule, classLoader: ClassLoader) {
        if (!hookedClassLoaders.add(classLoader)) return
        // Initialize before hooking so ART <clinit>/FixupStaticTrampolines completes first.
        val clazz = DEVICE_NOTIFICATION_CLASS_NAMES.firstNotNullOfOrNull { className ->
            runCatching { Class.forName(className, true, classLoader) }.getOrNull()
        } ?: return
        hookHandleDeviceNotification(module, clazz)
        hookChargeNumberAnimation(module, clazz)
        hookReleaseValueAnimation(module, clazz)
        hookRemoveChargeIslandRunnable(module, clazz, classLoader)
        hookClearChargeStatusCache(module, clazz)

        val chargeMethods = clazz.declaredMethods.filter { it.name == "structModelForCharge" }
        if (chargeMethods.isEmpty()) {
            val candidateMethods = clazz.declaredMethods
                .filter { it.name.contains("charge", ignoreCase = true) || it.name.contains("battery", ignoreCase = true) }
                .joinToString { "${it.name}(${it.parameterTypes.joinToString { type -> type.simpleName }})" }
            logWarn(module, "structModelForCharge not found in ${clazz.name}; candidates=$candidateMethods")
            return
        }
        chargeMethods
            .forEach { method ->
                synchronized(hookedMethods) {
                    if (!hookedMethods.add(method)) return@forEach
                }
                method.isAccessible = true
                module.profiledHook("ChargeIslandHook", method).intercept { chain ->
                    val model = chain.proceed()
                    if (ConfigManager.getBoolean(PREF_ENABLED, false)) {
                        val modes = setOf(
                            ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT),
                            ConfigManager.getString(PREF_RIGHT_MODE, MODE_DEFAULT),
                        )
                        IslandDataManager.cacheBatteryStatus(chain.args.getOrNull(2), modes)
                        replaceChargeModel(model, module) ?: model
                    } else {
                        model
                    }
                }
            }
        deoptimizeChargeCallers(module, clazz, classLoader)
    }

    private fun deoptimizeChargeCallers(module: XposedModule, clazz: Class<*>, classLoader: ClassLoader) {
        for (m in clazz.declaredMethods) {
            if (m.name == "startAnimationForChargeNumber" ||
                m.name == "setStatus" ||
                m.name == "onIslandStateChanged"
            ) {
                runCatching { module.deoptimize(m) }
            }
        }
        var foundAnim = false
        var foundAnimEnd = false
        var foundBattery = false
        runCatching {
            for (inner in clazz.declaredClasses) {
                if (ValueAnimator.AnimatorUpdateListener::class.java.isAssignableFrom(inner)) {
                    runCatching {
                        module.deoptimize(inner.getDeclaredMethod("onAnimationUpdate", ValueAnimator::class.java))
                        foundAnim = true
                    }
                }
                if (Animator.AnimatorListener::class.java.isAssignableFrom(inner)) {
                    for (m in inner.declaredMethods) {
                        if (m.name == "onAnimationEnd" || m.name == "onAnimationCancel") {
                            runCatching {
                                module.deoptimize(m)
                                foundAnimEnd = true
                            }
                        }
                    }
                }
                if (inner.name.contains("BatteryListener")) {
                    for (m in inner.declaredMethods) {
                        if (m.name == "onRefreshBatteryInfo") {
                            runCatching {
                                module.deoptimize(m)
                                foundBattery = true
                            }
                        }
                    }
                }
            }
        }
        if (!foundAnim) {
            runCatching {
                val animListener = Class.forName("${clazz.name}\$startAnimationForChargeNumber\$1", false, classLoader)
                module.deoptimize(animListener.getDeclaredMethod("onAnimationUpdate", ValueAnimator::class.java))
            }
        }
        if (!foundAnimEnd) {
            runCatching {
                val endListener = Class.forName("${clazz.name}\$startAnimationForChargeNumber\$2", false, classLoader)
                for (m in endListener.declaredMethods) {
                    if (m.name == "onAnimationEnd" || m.name == "onAnimationCancel") {
                        runCatching { module.deoptimize(m) }
                    }
                }
            }
        }
        if (!foundBattery) {
            runCatching {
                val batteryListener = Class.forName("${clazz.name}\$initBatteryListener\$1", false, classLoader)
                for (m in batteryListener.declaredMethods) {
                    if (m.name == "onRefreshBatteryInfo") {
                        runCatching { module.deoptimize(m) }
                    }
                }
            }
        }
    }

    private fun isEmptyDexPathClassLoader(classLoader: ClassLoader): Boolean {
        val description = classLoader.toString()
        return description.contains("DexPathList[[directory \".\"],nativeLibraryDirectories=") ||
            description.contains("DexPathList[[],nativeLibraryDirectories=")
    }

    private fun hookIslandTextHolder(module: XposedModule, classLoader: ClassLoader) {
        listOf(
            "miui.systemui.dynamicisland.module.IslandImageTextViewHolder",
            "miui.systemui.dynamicisland.module.IslandIconFixedWidthTextHolder",
            "miui.systemui.dynamicisland.module.IslandImageTextView4Holder",
        ).forEach { className ->
            val clazz = runCatching { classLoader.loadClass(className) }.getOrNull() ?: return@forEach
            clazz.declaredMethods
                .filter { it.name == "bind" && it.parameterTypes.size == 2 }
                .forEach { method ->
                    var shouldHook = false
                    synchronized(hookedMethods) {
                        shouldHook = hookedMethods.add(method)
                    }
                    if (!shouldHook) return@forEach
                    method.isAccessible = true
                    module.profiledHook("ChargeIslandHook", method).intercept { chain ->
                        val result = chain.proceed()
                        val key = callString(chain.args.getOrNull(1), "getKey")
                        if (key == "charge") {
                            if (className.endsWith("IslandImageTextView4Holder")) {
                                chargeRightHolderRef = WeakReference(chain.thisObject)
                                lastRightViewText = null
                            } else {
                                chargeLeftHolderRef = WeakReference(chain.thisObject)
                                lastLeftViewText = null
                                if (ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT) == MODE_DEFAULT) {
                                    captureStockLeftLabelFromHolder(chain.thisObject)
                                }
                            }
                            watchHolderAttachState(chain.thisObject)
                            updateChargeViews(module)
                            liveTicker.sync()
                        } else if (className.endsWith("IslandImageTextView4Holder")) {
                            if (chargeRightHolderRef?.get() === chain.thisObject) {
                                chargeRightHolderRef = null
                                lastRightViewText = null
                                liveTicker.sync()
                            }
                        } else if (chargeLeftHolderRef?.get() === chain.thisObject) {
                            chargeLeftHolderRef = null
                            lastLeftViewText = null
                            liveTicker.sync()
                        }
                        result
                    }
                }
        }
    }

    private fun hookChargeNumberAnimation(module: XposedModule, clazz: Class<*>) {
        val methods = clazz.declaredMethods.filter { it.name == "startAnimationForChargeNumber" }
        if (methods.isEmpty()) {
            logWarn(module, "startAnimationForChargeNumber not found in ${clazz.name}")
            return
        }
        methods.forEach { method ->
            synchronized(hookedMethods) {
                if (!hookedMethods.add(method)) return@forEach
            }
            method.isAccessible = true
            module.profiledHook("ChargeIslandHook", method).intercept { chain ->
                val result = chain.proceed()
                chargeListenerRef = WeakReference(chain.thisObject)
                val animator = readField(chain.thisObject, "valueAnimator") as? ValueAnimator
                val stockDuration = animator?.duration ?: 0L
                if (stockDuration > 0L) lastAnimDurationMs = stockDuration
                if (ConfigManager.getBoolean(PREF_ENABLED, false)) {
                    val duration = resolveChargeAnimationDurationMillis() ?: return@intercept result
                    // Only shorten the decimal animation; stretching it would slow down model updates.
                    if (animator != null && duration < animator.duration) {
                        animator.duration = duration
                    }
                }
                result
            }
        }
    }

    private fun hookReleaseValueAnimation(module: XposedModule, clazz: Class<*>) {
        val methods = clazz.declaredMethods.filter { method ->
            (method.name == "access\$releaseValueAnimation" && method.parameterCount <= 1) ||
                (method.name == "releaseValueAnimation" && method.parameterCount == 0)
        }
        if (methods.isEmpty()) {
            logWarn(module, "access\$releaseValueAnimation not found in ${clazz.name}")
            return
        }
        methods.forEach { method ->
            synchronized(hookedMethods) {
                if (!hookedMethods.add(method)) return@forEach
            }
            method.isAccessible = true
            val isStatic = Modifier.isStatic(method.modifiers)
            module.profiledHook("ChargeIslandHook", method).intercept { chain ->
                val listener = if (isStatic) chain.args.getOrNull(0) else chain.thisObject
                if (listener != null && ConfigManager.getBoolean(PREF_ENABLED, false)) {
                    chargeListenerRef = WeakReference(listener)
                    val durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)
                    val customMs = ConfigManager.getInt(PREF_DURATION_SECONDS, 10)
                        .coerceIn(1, 86400)
                        .toLong() * 1000L
                    val animator = readField(listener, "valueAnimator") as? ValueAnimator
                    val animDurationMs = animator?.duration?.takeIf { it > 0L } ?: lastAnimDurationMs
                    val showing = readField(listener, "chargeIslandShowing") == true
                    if (showing && ChargePowerPolicy.shouldKeepIslandAfterChargeAnim(durationMode, customMs, animDurationMs)) {
                        val released = runCatching {
                            animator?.removeAllUpdateListeners()
                            animator?.removeAllListeners()
                            writeFieldStrict(listener, "valueAnimator", null)
                            writeFieldStrict(listener, "decimalAnimStarted", false)
                        }.onFailure { error ->
                            logWarn(module, "releaseValueAnimation keep failed: ${error.brief()}")
                        }.isSuccess
                        if (released) {
                            chargeDurationExtended = true
                            updateChargeRightView(module)
                            liveTicker.sync()
                            return@intercept null
                        }
                    }
                }
                chain.proceed()
            }
        }
    }

    private fun hookRemoveChargeIslandRunnable(module: XposedModule, clazz: Class<*>, classLoader: ClassLoader) {
        val runnableClass = runCatching {
            Class.forName("${clazz.name}\$removeChargeIslandRunnable\$1", false, classLoader)
        }.getOrNull() ?: clazz.declaredFields.firstOrNull { it.name == "removeChargeIslandRunnable" }
            ?.type?.takeIf { !it.isInterface }
        val runMethod = runnableClass?.declaredMethods?.firstOrNull {
            it.name == "run" && it.parameterCount == 0
        }
        if (runMethod == null) {
            logWarn(module, "removeChargeIslandRunnable\$1.run not found for ${clazz.name}")
            return
        }
        synchronized(hookedMethods) {
            if (!hookedMethods.add(runMethod)) return
        }
        runMethod.isAccessible = true
        module.profiledHook("ChargeIslandHook", runMethod).intercept { chain ->
            if (ConfigManager.getBoolean(PREF_ENABLED, false) &&
                ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT) != DURATION_DEFAULT
            ) {
                return@intercept null
            }
            chain.proceed()
        }
    }

    private fun hookClearChargeStatusCache(module: XposedModule, clazz: Class<*>) {
        val method = clazz.declaredMethods.firstOrNull {
            it.name == "clearChargeStatusCache" && it.parameterCount == 0
        } ?: return
        synchronized(hookedMethods) {
            if (!hookedMethods.add(method)) return
        }
        method.isAccessible = true
        module.profiledHook("ChargeIslandHook", method).intercept { chain ->
            // Unplug cleanup must always proceed.
            chargeShownAtMs = 0L
            chargeDurationExtended = false
            lastLeftViewText = null
            lastRightViewText = null
            liveTicker.stop()
            chain.proceed()
        }
    }

    private fun hookHandleDeviceNotification(module: XposedModule, clazz: Class<*>) {
        val methods = clazz.declaredMethods.filter { method ->
            method.name == "handleDeviceNotification" &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Bundle::class.java
        }
        if (methods.isEmpty()) {
            logWarn(module, "handleDeviceNotification(Bundle, ...) not found in ${clazz.name}")
            return
        }
        methods.forEach { method ->
            synchronized(hookedMethods) {
                if (!hookedMethods.add(method)) return@forEach
            }
            method.isAccessible = true
            module.profiledHook("ChargeIslandHook", method).intercept { chain ->
                val bundle = chain.args.getOrNull(0) as? Bundle
                if (ConfigManager.getBoolean(PREF_ENABLED, false) && bundle?.getString("notifyId") == "charge") {
                    chargeListenerRef = WeakReference(chain.thisObject)
                    if (ConfigManager.getBoolean(PREF_BLOCKED, false)) {
                        return@intercept null
                    }
                    val wasShowing = readField(chain.thisObject, "chargeIslandShowing") == true
                    val nowMs = SystemClock.elapsedRealtime()
                    if (!wasShowing || chargeShownAtMs == 0L) {
                        chargeShownAtMs = nowMs
                    }
                    applyChargeDuration(bundle, nowMs)
                }
                chain.proceed()
            }
        }
    }

    private fun applyChargeDuration(bundle: Bundle?, nowMs: Long) {
        if (bundle == null) return
        val duration = ChargePowerPolicy.resolveBundleDurationMillis(
            durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT),
            customDurationSecs = ConfigManager.getInt(PREF_DURATION_SECONDS, 10),
            shownAtMs = chargeShownAtMs,
            nowMs = nowMs,
        )
        if (duration == null) {
            chargeDurationExtended = false
            return
        }
        chargeDurationExtended = true
        bundle.putLong("duration", duration)
    }

    /** Removes a charge island we kept open when the setting turns off, blocks, or returns to default. */
    private fun dismissExtendedChargeIsland() {
        chargeDurationExtended = false
        val listener = chargeListenerRef?.get() ?: return
        if (readField(listener, "chargeIslandShowing") != true) return
        runCatching {
            val handler = readField(listener, "deviceNotificationHandler") ?: return@runCatching
            val controller = readField(handler, "controller") ?: return@runCatching
            val direct = controller.javaClass.methods.firstOrNull {
                it.name == "removeDynamicIslandView" && it.parameterCount == 2 &&
                    it.parameterTypes[0] == String::class.java &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            if (direct != null) {
                direct.invoke(controller, "charge", false)
            } else {
                val getContent = controller.javaClass.methods.firstOrNull {
                    it.parameterCount == 0 && (it.name == "getContent" || it.name.startsWith("getContent\$"))
                }
                val content = getContent?.invoke(controller) ?: return@runCatching
                val remove = content.javaClass.methods.firstOrNull {
                    it.name == "removeDynamicIslandView" && it.parameterCount == 1 &&
                        it.parameterTypes[0] == String::class.java
                }
                remove?.invoke(content, "charge")
            }
            chargeShownAtMs = 0L
            liveTicker.stop()
        }
    }

    private fun resolveChargeAnimationDurationMillis(): Long? {
        return when (ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)) {
            DURATION_CUSTOM -> ConfigManager.getInt(PREF_DURATION_SECONDS, 10)
                .coerceIn(1, 86400)
                .toLong() * 1000L
            // 常驻不能拉长电量动画，否则 SystemUI 的模型刷新会被拖慢，真实功率也不再更新。
            else -> null
        }
    }

    private fun replaceChargeModel(model: Any?, module: XposedModule): Any? {
        if (model == null) return model
        captureStockLeftLabelFromModel(model)
        val leftMode = ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT)
        val rightMode = ConfigManager.getString(PREF_RIGHT_MODE, MODE_DEFAULT)
        val outerGlow = ConfigManager.getBoolean(PREF_OUTER_GLOW, false)
        if (leftMode == MODE_DEFAULT && rightMode == MODE_DEFAULT && !outerGlow) return model

        var nextModel: Any = model
        if (leftMode != MODE_DEFAULT) {
            formatMode(leftMode)?.let { replacement ->
                val currentModel = nextModel
                val copied = runCatching {
                    copySideText(currentModel, left = true, pattern = null, replacement = replacement)
                }.onFailure { error ->
                    logError(module, "left replacement failed: ${error.brief()}")
                }.getOrDefault(currentModel)
                nextModel = copied
            }
        }
        if (rightMode != MODE_DEFAULT) {
            formatMode(rightMode)?.let { replacement ->
                val currentModel = nextModel
                val copied = runCatching {
                    copySideText(currentModel, left = false, pattern = LEVEL_PATTERN, replacement = replacement)
                }.onFailure { error ->
                    logError(module, "right replacement failed: ${error.brief()}")
                }.getOrDefault(currentModel)
                nextModel = copied
            }
        }
        nextModel = copyGlowEffect(nextModel, outerGlow)
        return nextModel
    }

    private fun copyGlowEffect(model: Any, outerGlow: Boolean): Any {
        val accessors = modelAccessorsByClass.getOrPut(model.javaClass) { ChargeModelAccessors.from(model.javaClass) }
        if (accessors.getGlowEffect == null) return model
        val glowEffect = accessors.getGlowEffect.invoke(model)
        val newGlowEffect = when {
            glowEffect != null -> accessors.glowAccessors(glowEffect.javaClass).copy.invoke(glowEffect, outerGlow)
            outerGlow -> accessors.createGlowEffect(true)
            else -> null
        }
        if (newGlowEffect == glowEffect) return model
        return accessors.copy(model, accessors.getLeft.invoke(model), accessors.getRight.invoke(model), newGlowEffect)
    }

    private fun copySideText(model: Any, left: Boolean, pattern: Regex?, replacement: String): Any {
        // DeviceNotificationModel 是 Kotlin data class，字段为 private final；用 copy 链生成新模型更稳。
        val accessors = modelAccessorsByClass.getOrPut(model.javaClass) { ChargeModelAccessors.from(model.javaClass) }
        val side = if (left) accessors.getLeft.invoke(model) else accessors.getRight.invoke(model)
        if (side == null) return model
        val sideAccessors = accessors.sideAccessors(side.javaClass)
        val textParams = sideAccessors.getTextParams.invoke(side) ?: return model
        val textAccessors = accessors.textAccessors(textParams.javaClass)
        val originalText = textAccessors.getText.invoke(textParams) as? String ?: return model
        val newText = if (left) {
            ChargePowerPolicy.replaceLeftText(originalText, replacement)
        } else {
            if (pattern == null || !pattern.containsMatchIn(originalText)) return model
            pattern.replaceFirst(originalText, replacement)
        }
        if (newText == originalText) return model
        val textColor = textAccessors.getTextColor.invoke(textParams) as? Int
        // Disable flip animation on our live-replaced value so numbers do not blink on updates.
        val newTextParams = textAccessors.copy.invoke(textParams, newText, textColor, java.lang.Boolean.FALSE)

        val iconParams = sideAccessors.getIconParams.invoke(side)
        val newSide = sideAccessors.copy.invoke(side, newTextParams, iconParams)

        return accessors.copy(
            model,
            left = if (left) newSide else accessors.getLeft.invoke(model),
            right = if (left) accessors.getRight.invoke(model) else newSide,
            glowEffect = accessors.getGlowEffect?.invoke(model),
        )
    }

    private fun watchHolderAttachState(holder: Any?) {
        val anchor = chargeHolderViews(holder).firstOrNull() ?: return
        val shouldWatch = synchronized(watchedAttachViews) { watchedAttachViews.add(anchor) }
        if (!shouldWatch) return
        anchor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                safely(TAG) { liveTicker.sync() }
            }

            override fun onViewDetachedFromWindow(v: View) {
                safely(TAG) { liveTicker.sync() }
            }
        })
    }

    private fun captureStockLeftLabelFromModel(model: Any) {
        runCatching {
            val accessors = modelAccessorsByClass.getOrPut(model.javaClass) { ChargeModelAccessors.from(model.javaClass) }
            val side = accessors.getLeft.invoke(model) ?: return
            val sideAccessors = accessors.sideAccessors(side.javaClass)
            val textParams = sideAccessors.getTextParams.invoke(side) ?: return
            val originalText = accessors.textAccessors(textParams.javaClass).getText.invoke(textParams) as? String
            rememberStockLeftLabel(originalText)
        }
    }

    private fun captureStockLeftLabelFromHolder(holder: Any?) {
        val textHolder = readField(holder, "textViewHolder") ?: holder ?: return
        val title = readField(textHolder, "title") ?: return
        rememberStockLeftLabel(callString(title, "getText"))
    }

    private fun rememberStockLeftLabel(text: String?) {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isNotEmpty() && !ChargePowerPolicy.containsWattage(trimmed)) {
            stockLeftLabel = trimmed
        }
    }

    private fun isChargeAnimRunning(): Boolean {
        val listener = chargeListenerRef?.get() ?: return false
        val animator = readField(listener, "valueAnimator") as? ValueAnimator ?: return false
        return animator.isRunning
    }

    private fun currentRefreshIntervalMs(): Long {
        val leftMode = ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT)
        val rightMode = ConfigManager.getString(PREF_RIGHT_MODE, MODE_DEFAULT)
        val durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)
        return ChargePowerPolicy.refreshIntervalMs(leftMode, rightMode, durationMode)
            ?: ChargePowerPolicy.LIVE_REFRESH_INTERVAL_MS
    }

    private fun canRunLiveRefresh(): Boolean {
        if (!ConfigManager.getBoolean(PREF_ENABLED, false)) return false
        if (ConfigManager.getBoolean(PREF_BLOCKED, false)) return false
        val leftMode = ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT)
        val rightMode = ConfigManager.getString(PREF_RIGHT_MODE, MODE_DEFAULT)
        val durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)
        if (ChargePowerPolicy.refreshIntervalMs(leftMode, rightMode, durationMode) == null) return false
        if (!isScreenInteractiveNow()) return false
        return isChargeIslandVisible()
    }

    private fun isScreenInteractiveNow(): Boolean {
        if (!screenInteractive) return false
        val ctx = appContext ?: chargeHolderViews(chargeLeftHolderRef?.get()).firstOrNull()?.context
            ?: chargeHolderViews(chargeRightHolderRef?.get()).firstOrNull()?.context
        val pm = ctx?.getSystemService(PowerManager::class.java)
        return pm == null || pm.isInteractive
    }

    private fun requestLiveTickSample() {
        val leftMode = ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT)
        val rightMode = ConfigManager.getString(PREF_RIGHT_MODE, MODE_DEFAULT)
        val durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)
        val modes = buildSet {
            if (ChargePowerPolicy.isLiveMode(leftMode) || leftMode == MODE_LEVEL) add(leftMode)
            if (ChargePowerPolicy.isLiveMode(rightMode) || rightMode == MODE_LEVEL) add(rightMode)
            if (ChargePowerPolicy.needsDefaultRightLevelRefresh(rightMode, durationMode)) add(MODE_LEVEL)
        }
        if (modes.isEmpty()) return
        IslandDataManager.requestLiveChargeSample(modes) {
            if (isChargeIslandVisible()) {
                updateChargeViews()
            } else {
                liveTicker.stop()
            }
        }
    }

    private fun updateChargeViews(module: XposedModule? = null) {
        if (!ConfigManager.getBoolean(PREF_ENABLED, false)) return
        updateChargeLeftView(module)
        updateChargeRightView(module)
    }

    private fun isChargeIslandVisible(): Boolean {
        if (!ConfigManager.getBoolean(PREF_ENABLED, false)) return false
        return chargeHolderViews(chargeLeftHolderRef?.get()).any(::isVisibleView) ||
            chargeHolderViews(chargeRightHolderRef?.get()).any(::isVisibleView)
    }

    private fun chargeHolderViews(holder: Any?): List<View> {
        if (holder == null) return emptyList()
        val textHolder = readField(holder, "textViewHolder") ?: holder
        val chargeView = readField(holder, "chargeView")
        val chargeTextView = runCatching {
            chargeView?.javaClass?.getMethod("getTextView")?.invoke(chargeView)
        }.getOrNull()
        return listOfNotNull(
            holder as? View,
            readField(textHolder, "title") as? View,
            readField(textHolder, "content") as? View,
            chargeTextView as? View,
            readField(holder, "powerSaveView") as? View,
        )
    }

    private fun isVisibleView(view: View): Boolean =
        view.isAttachedToWindow && view.isShown && view.alpha > 0.01f

    private fun updateChargeLeftView(module: XposedModule? = null) {
        val leftMode = ConfigManager.getString(PREF_LEFT_MODE, MODE_DEFAULT)
        if (leftMode == MODE_DEFAULT) return
        val text = formatMode(leftMode)
            ?: (if (leftMode == MODE_POWER) stockLeftLabel else null)
            ?: return
        if (text == lastLeftViewText) return
        val holder = chargeLeftHolderRef?.get() ?: return
        mainHandler.post {
            runCatching {
                if (setHolderText(holder, text)) {
                    lastLeftViewText = text
                }
            }.onFailure { error ->
                module?.let { logWarn(it, "charge left view refresh failed: ${error.brief()}") }
            }
        }
    }

    private fun updateChargeRightView(module: XposedModule? = null) {
        val rightMode = ConfigManager.getString(PREF_RIGHT_MODE, MODE_DEFAULT)
        val durationMode = ConfigManager.getString(PREF_DURATION_MODE, DURATION_DEFAULT)
        val text = when {
            rightMode != MODE_DEFAULT -> formatMode(rightMode)
            ChargePowerPolicy.needsDefaultRightLevelRefresh(rightMode, durationMode) && !isChargeAnimRunning() ->
                IslandDataManager.formatChargeBatteryLevel()
            else -> null
        } ?: return
        if (text == lastRightViewText) return
        val holder = chargeRightHolderRef?.get() ?: return
        mainHandler.post {
            runCatching {
                if (setRightHolderText(holder, text)) {
                    lastRightViewText = text
                }
            }.onFailure { error ->
                module?.let { logWarn(it, "charge right view refresh failed: ${error.brief()}") }
            }
        }
    }

    private fun setHolderText(holder: Any, text: String): Boolean {
        val textHolder = readField(holder, "textViewHolder") ?: holder
        val title = readField(textHolder, "title") ?: return false
        val content = readField(textHolder, "content") as? View
        val isFixedWidth = readField(textHolder, "fadeLayout") != null ||
            holder.javaClass.simpleName == "IslandIconFixedWidthTextHolder"
        if (isFixedWidth && content != null && content.visibility == View.VISIBLE) {
            val parts = splitValueAndUnit(text)
            val titleUpdated = setTextIfChanged(title, parts.first)
            val contentUpdated = setTextIfChanged(content, parts.second)
            return titleUpdated || contentUpdated
        }
        return setTextIfChanged(title, text)
    }

    private fun setRightHolderText(holder: Any, text: String): Boolean {
        val chargeView = readField(holder, "chargeView")
        val chargeTextView = runCatching {
            chargeView?.javaClass?.getMethod("getTextView")?.invoke(chargeView)
        }.getOrNull()
        val powerSaveView = readField(holder, "powerSaveView")
        return listOfNotNull(chargeTextView, powerSaveView)
            .map { setTextIfChanged(it, text) }
            .any { it }
    }

    private fun setTextIfChanged(view: Any, text: String): Boolean {
        val current = callString(view, "getText")
        return if (current != null && current != text) {
            callSetText(view, text)
            true
        } else {
            false
        }
    }

    private fun splitValueAndUnit(text: String): Pair<String, String> {
        val match = Regex("^(-?\\d+(?:[.,]\\d+)?)(.*)$").matchEntire(text)
        return if (match == null) {
            text to ""
        } else {
            match.groupValues[1] to match.groupValues[2]
        }
    }

    private fun formatMode(mode: String): String? {
        return if (mode == MODE_POWER) {
            IslandDataManager.formatChargePower()
        } else {
            IslandDataManager.format(mode)
        }
    }

    private fun callString(obj: Any?, methodName: String): String? = runCatching {
        obj?.javaClass?.getMethod(methodName)?.invoke(obj)?.toString()
    }.getOrNull()

    private fun callSetText(obj: Any, text: String) {
        val method = obj.javaClass.methods.firstOrNull { method ->
            method.name == "setText" && method.parameterTypes.size == 1 &&
                CharSequence::class.java.isAssignableFrom(method.parameterTypes[0])
        } ?: return
        method.invoke(obj, text)
    }

    private fun writeFieldStrict(obj: Any, fieldName: String, value: Any?) {
        var clazz: Class<*>? = obj.javaClass
        while (clazz != null) {
            val field = runCatching { clazz.getDeclaredField(fieldName) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                field.set(obj, value)
                return
            }
            clazz = clazz.superclass
        }
        throw NoSuchFieldException("${obj.javaClass.name}.$fieldName")
    }

    private fun readField(obj: Any?, fieldName: String): Any? {
        if (obj == null) return null
        var clazz: Class<*>? = obj.javaClass
        while (clazz != null) {
            runCatching {
                val field = clazz.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(obj)
            }
            clazz = clazz.superclass
        }
        return null
    }

    private val LEVEL_PATTERN = Regex("\\d+(?:\\.\\d+)?\\s*%")
}
