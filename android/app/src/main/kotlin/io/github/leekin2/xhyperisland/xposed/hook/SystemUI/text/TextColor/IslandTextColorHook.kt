package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.graphics.Color
import android.view.View
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.SystemUiReflection
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.ShownIslandAreas
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.MainRefresh
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 超级岛默认文本颜色。颜色计算复用 [TextColorPolicy]：只反转近似灰度的文本，
 * 彩色（含模板高亮色）原样保留。
 */
object IslandTextColorHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandTextColor]"
    private const val KEY_TEXT_COLOR_MODE = "pref_island_text_color_mode"
    private val SELF_COLORED_PARTS =
        setOf("moduleImageText_4", "moduleIconFixedWidthText", "moduleTextOverIcon", "moduleSmallTextOverIcon")

    private val hookedClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val defaultTextViews = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())
    )

    private val refreshShown = MainRefresh(TAG) {
        applyTextColorToTrackedViews()
        if (currentMode() != TextColorPolicy.MODE_DEFAULT) {
            ShownIslandAreas.closedTexts().forEach { if (defaultTextViews.add(it)) applyToView(it) }
        }
    }

    @Volatile private var isRegionDark = true

    private val rawStatusBarTintListener: (Int) -> Unit = {
        if (currentMode() == TextColorPolicy.MODE_FOLLOW_STATUS_BAR) applyTextColorToTrackedViews()
    }

    private val readableStatusBarTintListener: (Int) -> Unit = {
        if (currentMode() == TextColorPolicy.MODE_INVERT_STATUS_BAR) applyTextColorToTrackedViews()
    }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        StatusBarTextColorHook.addTintListener(rawStatusBarTintListener)
        StatusBarTextColorHook.addReadableTintListener(readableStatusBarTintListener)
        hookClasses(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            hookClasses(module, classLoader)
        }
        refreshShown.schedule()
    }

    override fun onConfigChanged() = refreshShown.schedule()

    private fun hookClasses(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedClassLoaders.add(clId)) return

        var hookedAny = false

        runCatching {
            val baseHolderClass = classLoader.loadClass(
                "miui.systemui.dynamicisland.module.BaseIslandModuleViewHolder"
            )
            hookTextColorMethods(module, baseHolderClass)
            hookedAny = true
        }.onFailure { error ->
            if (error !is ClassNotFoundException) {
                logError(module, "failed to hook BaseIslandModuleViewHolder: ${error.brief()}")
            }
        }

        runCatching {
            val contentViewClass = classLoader.loadClass(
                "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
            )
            hookUpdateDarkLightMode(module, contentViewClass)
            hookedAny = true
        }.onFailure { error ->
            if (error !is ClassNotFoundException) {
                logError(module, "failed to hook DynamicIslandBaseContentView: ${error.brief()}")
            }
        }

        runCatching {
            val adapterClass = classLoader.loadClass(
                "miui.systemui.dynamicisland.module.IslandModuleViewHolderAdapter"
            )
            hookSelfColoredParts(module, adapterClass)
            hookedAny = true
        }.onFailure { error ->
            if (error !is ClassNotFoundException) {
                logError(module, "failed to hook IslandModuleViewHolderAdapter: ${error.brief()}")
            }
        }

        if (!hookedAny) hookedClassLoaders.remove(clId)
    }

    /** These parts color their text themselves instead of through the two methods of the base class. */
    private fun hookSelfColoredParts(module: XposedModule, adapterClass: Class<*>) {
        val holdersField = adapterClass.getDeclaredField("holders").apply { isAccessible = true }
        adapterClass.declaredMethods
            .filter {
                (it.name == "bindData" || it.name == "updateView") &&
                    it.parameterTypes.firstOrNull() == String::class.java
            }
            .forEach { method ->
                module.profiledHook("IslandTextColorHook", method).intercept { chain ->
                    val result = chain.proceed()
                    val part = chain.args.getOrNull(0)
                    if (part in SELF_COLORED_PARTS && currentMode() != TextColorPolicy.MODE_DEFAULT) {
                        val holder = (holdersField.get(chain.thisObject) as? Map<*, *>)?.get(part)
                        val view = holder?.let {
                            SystemUiReflection.findMethod(it.javaClass, "getView")?.invoke(it) as? View
                        }
                        if (view != null) ShownIslandAreas.textsIn(view).forEach {
                            defaultTextViews.add(it)
                            applyToView(it)
                        }
                    }
                    result
                }
                log(module) { "hooked ${method.name}" }
            }
    }

    private fun hookTextColorMethods(module: XposedModule, baseHolderClass: Class<*>) {
        baseHolderClass.declaredMethods
            .filter { method ->
                method.name == "setTitleHighlightColor" || method.name == "setContentHighlightColor"
            }
            .filter { method ->
                method.parameterTypes.size == 4 && TextView::class.java.isAssignableFrom(method.parameterTypes[2])
            }
            .forEach { method ->
                module.profiledHook("IslandTextColorHook", method).intercept { chain ->
                    val result = chain.proceed()
                    val textView = chain.args.getOrNull(2) as? TextView
                    if (usesHighlightColor(chain.args)) {
                        if (textView != null) untrack(textView)
                    } else if (textView != null) {
                        if (currentMode() != TextColorPolicy.MODE_DEFAULT) {
                            defaultTextViews.add(textView)
                            applyToView(textView)
                        } else if (defaultTextViews.remove(textView)) {
                            TextColorPolicy.originalOf(textView)?.let { TextColorPolicy.apply(textView, it) }
                        }
                    }
                    result
                }
                log(module) { "hooked ${method.name}" }
            }
    }

    private fun hookUpdateDarkLightMode(module: XposedModule, contentViewClass: Class<*>) {
        contentViewClass.declaredMethods
            .filter { method -> method.name == "updateDarkLightMode" && method.parameterTypes.size >= 3 }
            .forEach { method ->
                module.profiledHook("IslandTextColorHook", method).intercept { chain ->
                    (chain.args.getOrNull(2) as? Boolean)?.let { useDarkText ->
                        val nextIsRegionDark = !useDarkText
                        val changed = isRegionDark != nextIsRegionDark
                        isRegionDark = nextIsRegionDark
                        if (changed) applyTextColorToTrackedViews()
                    }
                    chain.proceed()
                }
                log(module) { "hooked updateDarkLightMode" }
            }
    }

    private fun usesHighlightColor(args: List<*>): Boolean {
        val template = args.getOrNull(0) ?: return false
        val showHighlight = args.getOrNull(1) as? Boolean ?: false
        if (!showHighlight) return false
        val highlightColor = runCatching {
            template.javaClass.methods.firstOrNull { it.name == "getHighlightColor" }?.invoke(template) as? String
        }.getOrNull()
        return !highlightColor.isNullOrBlank()
    }

    private fun applyToView(textView: TextView) {
        TextColorPolicy.applyForTextView(
            textView,
            currentMode(),
            regionDark = isRegionDark,
            statusBarTintBlack = statusBarTintBlack(),
        )
    }

    private fun untrack(textView: TextView) {
        defaultTextViews.remove(textView)
    }

    private fun applyTextColorToTrackedViews() {
        val mode = currentMode()
        if (mode == TextColorPolicy.MODE_DEFAULT) {
            val views = synchronized(defaultTextViews) {
                defaultTextViews.toList().also { defaultTextViews.clear() }
            }
            views.forEach { textView ->
                val original = TextColorPolicy.originalOf(textView) ?: return@forEach
                runCatching { TextColorPolicy.apply(textView, original) }
            }
            return
        }
        val sbBlack = statusBarTintBlack()
        val views = synchronized(defaultTextViews) { defaultTextViews.toList() }
        views.forEach { textView ->
            val original = TextColorPolicy.originalOf(textView) ?: return@forEach
            runCatching {
                TextColorPolicy.retarget(textView, original, mode, isRegionDark, sbBlack)
            }
        }
    }

    private fun currentMode(): String =
        when (val mode = ConfigManager.getString(KEY_TEXT_COLOR_MODE, TextColorPolicy.MODE_DEFAULT)) {
            TextColorPolicy.MODE_BLACK,
            TextColorPolicy.MODE_FOLLOW_BACKGROUND,
            TextColorPolicy.MODE_INVERT_BACKGROUND,
            TextColorPolicy.MODE_FOLLOW_STATUS_BAR,
            TextColorPolicy.MODE_INVERT_STATUS_BAR -> mode
            else -> TextColorPolicy.MODE_DEFAULT
        }

    private fun statusBarTintBlack(): Boolean =
        StatusBarTextColorHook.getReadableTint() == Color.BLACK
}