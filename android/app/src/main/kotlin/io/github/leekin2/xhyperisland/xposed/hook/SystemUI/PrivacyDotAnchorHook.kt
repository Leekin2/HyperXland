package io.github.leekin2.xhyperisland.xposed.hook

import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.leekin2.xhyperisland.utils.PrivacyIslandOptions
import io.github.leekin2.xhyperisland.utils.PrivacyIslandSide
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.DynamicIslandVisibilityHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * Anchors the privacy dot overlay to the left and right island areas.
 */
object PrivacyDotAnchorHook : BaseHook() {

    private const val TAG = "HyperIsland[PrivacyDot]"

    private val HOLDER_CLASSES = arrayOf(
        "miui.systemui.dynamicisland.module.BaseIslandModuleViewHolder",
        "miui.systemui.dynamicisland.module.IslandIconViewHolder",
        "miui.systemui.dynamicisland.module.IslandImageTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandImageTextView2Holder",
        "miui.systemui.dynamicisland.module.IslandImageTextView3Holder",
        "miui.systemui.dynamicisland.module.IslandImageTextView4Holder",
        "miui.systemui.dynamicisland.module.IslandProgressTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandRightTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandFixedWidthDigitViewHolder",
        "miui.systemui.dynamicisland.module.IslandSameWidthDigitViewHolder",
        "miui.systemui.dynamicisland.module.IslandCombineImageViewHolder",
        "miui.systemui.dynamicisland.module.IslandIconFixedWidthTextHolder",
        "miui.systemui.dynamicisland.module.IslandTextOverIconHolder",
        "miui.systemui.dynamicisland.module.IslandTextViewHolder",
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )

    override fun getTag() = TAG

    internal fun attachAvoidanceSlots(side: PrivacyIslandSide) {
        DynamicIslandVisibilityHook.visitSmallAndExpandedSlots { key, area, expanded ->
            val host = KeepIslandHook.privacyDotHost(key)
            if (host != PrivacyDotHost.INDEPENDENT_ISLAND) {
                PrivacyDotOverlay.attach(area, side, host, slotRoot = true, expanded = expanded)
            }
        }
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        HOLDER_CLASSES.forEach { className ->
            hookClass(module, param.defaultClassLoader, className)
        }
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { loader ->
            HOLDER_CLASSES.forEach { className -> hookClass(module, loader, className) }
        }
    }

    private fun hookClass(module: XposedModule, loader: ClassLoader, className: String) {
        runCatching {
            val clazz = loader.loadClass(className)
            if (!hookedClasses.add(clazz)) return
            hookMethods(module, clazz)
        }.onFailure { error ->
            if (error !is ClassNotFoundException) {
                logFailureOnce(module, "dot-hook-$className") {
                    "failed to hook $className: ${error.brief()}"
                }
            }
        }
    }

    private fun hookMethods(module: XposedModule, clazz: Class<*>) {
        val getView = clazz.getMethod("getView")
        clazz.declaredMethods
            .filter { method ->
                when (method.name) {
                    "bind", "updatePartial" -> method.parameterTypes.size == 2
                    "updateWidth" -> method.parameterTypes.size == 1 &&
                        method.parameterTypes[0] == Int::class.javaPrimitiveType
                    else -> false
                }
            }
            .forEach { method ->
                val dataClass = method.parameterTypes.getOrNull(1)
                val getKey = dataClass?.let { runCatching { it.getMethod("getKey") }.getOrNull() }
                val getExtras = dataClass?.let { runCatching { it.getMethod("getExtras") }.getOrNull() }
                method.isAccessible = true
                module.profiledHook("PrivacyDotAnchorHook", method).intercept { chain ->
                    val result = chain.proceed()
                    if (ConfigManager.getBoolean(PrivacyIslandOptions.ENABLED_KEY, false)) {
                        runCatching {
                            val root = getView.invoke(chain.thisObject) as? View
                            val host = chain.args.getOrNull(1)?.let { data ->
                                resolveDotHost(data, getKey, getExtras)
                            }
                            attachToIslandAreas(root, host)
                        }.onFailure { logWarn(module, "privacy dot attach failed: ${it.brief()}") }
                    }
                    result
                }
            }
    }

    private fun attachToIslandAreas(root: View?, host: PrivacyDotHost?) {
        val area = root?.parent as? FrameLayout ?: return
        val container = area.parent as? LinearLayout ?: return
        if (container.childCount != 3) return
        val cutout = container.getChildAt(1)
        if (cutout !is FrameLayout || cutout.childCount != 0) return
        val left = container.getChildAt(0) as? FrameLayout ?: return
        val right = container.getChildAt(2) as? FrameLayout ?: return
        if (area !== left && area !== right) return
        PrivacyDotOverlay.attach(left, PrivacyIslandSide.LEFT, host)
        PrivacyDotOverlay.attach(right, PrivacyIslandSide.RIGHT, host)
    }

    private fun resolveDotHost(data: Any, getKey: Method?, getExtras: Method?): PrivacyDotHost {
        val key = runCatching { getKey?.invoke(data) as? String }.getOrNull()
        if (key != null && '|' in key) return KeepIslandHook.privacyDotHost(key)
        val sbn = runCatching {
            (getExtras?.invoke(data) as? Bundle)?.getParcelable("miui.sbn", StatusBarNotification::class.java)
        }.getOrNull()
        return sbn?.key?.let(KeepIslandHook::privacyDotHost) ?: PrivacyDotHost.OTHER
    }
}
