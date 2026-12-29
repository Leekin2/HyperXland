package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.view.View
import android.widget.ImageView
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap

/** Hides the native status-bar privacy dot and its control center transition. */
object PrivacyDotDisableHook : BaseHook() {

    private const val TAG = "HyperIsland[PrivacyDotDisable]"
    internal const val PREF_ENABLED = "pref_disable_status_bar_privacy_dot"
    private const val SYSTEM_UI = "com.android.systemui"
    private const val CONTROL_CENTER = "$SYSTEM_UI.controlcenter.shade"

    @Volatile
    private var dotViewIds: IntArray? = null

    // Switching the feature off must bring the dot back at once, so everything it changed is remembered.
    /** Dots with a transparent picture. */
    private val dots = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ImageView, Boolean>()))

    /** Views that System UI wanted to show. */
    private val hidden = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    override fun getTag() = TAG

    override val configChangeKey = PREF_ENABLED

    override fun onConfigChanged() {
        synchronized(dots) { dots.toList() }.forEach { dot -> dot.post { safely(TAG) { paint(dot) } } }
        if (enabled()) return
        synchronized(hidden) { hidden.toList() }.forEach { view ->
            view.post { safely(TAG) { if (view in hidden) view.visibility = View.VISIBLE } }
        }
    }

    private fun enabled() = ConfigManager.getBoolean(PREF_ENABLED, false)

    private fun track(dot: ImageView?) {
        if (dot == null) return
        dots.add(dot)
        paint(dot)
    }

    // Folme animates View alpha. The ImageView's drawable alpha is independent of it.
    private fun paint(dot: ImageView) {
        dot.imageAlpha = if (enabled()) 0 else 255
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        val loader = param.defaultClassLoader
        runCatching { hookStatusBarDotBinding(module, loader) }
            .onFailure { logWarn(module, "Unable to hook status-bar dot binding: ${it.brief()}") }
        runCatching { hookControlCenterDotBinding(module, loader) }
            .onFailure { logWarn(module, "Unable to hook control center dot binding: ${it.brief()}") }
        runCatching { hookControlCenterDotAnchor(module, loader) }
            .onFailure { logWarn(module, "Unable to hook control center dot anchor: ${it.brief()}") }
        hookDotVisibility(module)
    }

    private fun hookStatusBarDotBinding(module: XposedModule, loader: ClassLoader) {
        val controller = loader.loadClass("$SYSTEM_UI.statusbar.phone.MiuiHomePrivacyController")
        val dotField = controller.getDeclaredField("mDotView").apply { isAccessible = true }
        val bindDot = controller.getDeclaredMethod("initFolme\$2")
        module.profiledHook(TAG, bindDot).intercept { chain ->
            val result = chain.proceed()
            track(dotField.get(chain.thisObject) as? ImageView)
            result
        }
        log(module) { "Installed native status-bar dot binding hook" }
    }

    private fun hookControlCenterDotBinding(module: XposedModule, loader: ClassLoader) {
        val container = loader.loadClass("$CONTROL_CENTER.MiuiFakePrivacyContainerView")
        val dotField = container.getDeclaredField("mIconDot").apply { isAccessible = true }
        // The layout include assigns the container's ID after onFinishInflate.
        val attach = container.getDeclaredMethod("onAttachedToWindow")
        module.profiledHook(TAG, attach).intercept { chain ->
            val result = chain.proceed()
            val view = chain.thisObject as View
            val transitionContainerId = view.resources.getIdentifier("normal_fake_privacy_container", "id", SYSTEM_UI)
            if (transitionContainerId != 0 && view.id == transitionContainerId) {
                track(dotField.get(view) as? ImageView)
            }
            result
        }
    }

    private fun hookControlCenterDotAnchor(module: XposedModule, loader: ClassLoader) {
        val controller = loader.loadClass("$CONTROL_CENTER.ControlCenterHeaderExpandController")
        // HyperOS 3 keeps the dot's place in plain fields and has no object to clear.
        val anchor = runCatching { controller.getDeclaredField("privacyDotAnchor").apply { isAccessible = true } }.getOrNull()
        val translationX = controller.getDeclaredField("normalControlPrivacyTranslationX").apply { isAccessible = true }
        val translationY = controller.getDeclaredField("normalControlPrivacyTranslationY").apply { isAccessible = true }
        module.profiledHook(TAG, controller.getDeclaredMethod("updateLocation")).intercept { chain ->
            val result = chain.proceed()
            if (!enabled()) return@intercept result
            val instance = chain.thisObject
            // The stock calculation uses the dot's bounds even when its image is transparent.
            anchor?.set(instance, null)
            translationX.setInt(instance, 0)
            translationY.setInt(instance, 0)
            result
        }
    }

    private fun hookDotVisibility(module: XposedModule) {
        val setVisibility = View::class.java.getDeclaredMethod("setVisibility", Int::class.javaPrimitiveType)
        module.profiledHook(TAG, setVisibility).intercept { chain ->
            val view = chain.thisObject as View
            if (view.id == View.NO_ID || view.id !in resolveDotViewIds(module, view)) return@intercept chain.proceed()
            if (chain.args[0] == View.VISIBLE && enabled()) {
                hidden.add(view)
                chain.proceed(arrayOf(View.INVISIBLE))
            } else {
                hidden.remove(view)
                chain.proceed()
            }
        }
    }

    private fun resolveDotViewIds(module: XposedModule, view: View): IntArray {
        dotViewIds?.let { return it }
        if (view.context.packageName != SYSTEM_UI) return EMPTY_IDS
        return synchronized(this) {
            dotViewIds ?: listOf(
                "privacy_dot_image",
                "fullscreen_dot_hot_area",
                "privacy_dot_top_left_container",
                "privacy_dot_top_right_container",
                "privacy_dot_bottom_left_container",
                "privacy_dot_bottom_right_container",
            ).map { view.resources.getIdentifier(it, "id", SYSTEM_UI) }
                .filter { it != 0 }
                .toIntArray()
                .also {
                    dotViewIds = it
                    log(module) { "Resolved ${it.size} SystemUI privacy dot view IDs" }
                }
        }
    }

    private val EMPTY_IDS = IntArray(0)
}
