package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.StatusBarTextColorHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry.ShownIslandAreas
import io.github.leekin2.xhyperisland.xposed.hook.TextColorPolicy
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.MainRefresh
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Makes near-white icons in the left/right small-island slots readable on a light island.
 *
 * This deliberately hooks the common SystemUI IslandIconViewHolder instead of looking at
 * HyperIsland notification data, so icons supplied by other applications are covered too.
 * The holder's module name is used to exclude focus/expanded content and the center/small
 * island icon slot.
 */
object IslandIconColorHook : BaseHook() {
    private const val TAG = "HyperIsland[IslandIconColor]"
    private const val HOLDER_CLASS =
        "miui.systemui.dynamicisland.module.IslandIconViewHolder"
    private const val ICON_CONTAINER_FIELD = "iconContainer"
    private const val KEY_ICON_COLOR_MODE = "pref_island_icon_color_mode"
    private const val MODE_DEFAULT = "default"
    private const val MODE_BLACK = "black"
    private const val MODE_FOLLOW_STATUS_BAR = "follow_status_bar"
    private const val MODE_INVERT_STATUS_BAR = "invert_status_bar"
    private val SIDE_MODULES = setOf(
        "modulepicleftisland",
        "modulepicrightisland",
        // Official small-island icon slot.
        "modulepicsmallisland",
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )
    private val trackedIcons = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ImageView, Boolean>()),
    )
    private val pendingContainers = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<View, Boolean>()),
    )
    private val adoptShownIcons = MainRefresh(TAG) {
        if (currentMode() != MODE_DEFAULT) ShownIslandAreas.closed().forEach(::trackAndApply)
    }
    private val diagnosticCount = AtomicInteger(0)
    @Volatile private var lastStatusBarFilterState: Boolean? = null
    private val statusBarTintListener: (Int) -> Unit = listener@{
        if (currentMode() == MODE_BLACK || currentMode() == MODE_DEFAULT) return@listener
        val shouldUseFilter = TextColorPolicy.wantsDark(currentMode(), statusBarTintIsBlack())
        if (lastStatusBarFilterState != shouldUseFilter) {
            lastStatusBarFilterState = shouldUseFilter
            reapplyTrackedIcons()
        }
    }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        StatusBarTextColorHook.addReadableTintListener(statusBarTintListener)
        hookHolder(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { loader ->
            hookHolder(module, loader)
        }
        adoptShownIcons.schedule()
    }

    override fun onConfigChanged() {
        lastStatusBarFilterState = null
        reapplyTrackedIcons()
        adoptShownIcons.schedule()
    }

    private fun hookHolder(module: XposedModule, classLoader: ClassLoader) {
        runCatching {
            val holderClass = classLoader.loadClass(HOLDER_CLASS)
            if (!hookedClasses.add(holderClass)) return

            val containerField = holderClass.getDeclaredField(ICON_CONTAINER_FIELD).apply {
                isAccessible = true
            }
            val getModule = holderClass.getMethod("getModule")
            val bindMethods = holderClass.declaredMethods.filter {
                it.name == "bind" && it.parameterCount == 2
            }
            bindMethods.forEach { method ->
                module.profiledHook("IslandIconColorHook", method).intercept { chain ->
                    val result = chain.proceed()
                    val holder = chain.thisObject
                    if (holder != null) {
                        val container = containerField.get(holder) as? View
                        val moduleValue = runCatching { getModule.invoke(holder) }.getOrNull()
                        logDiagnostic(module, moduleValue, container)
                        if (isSideModule(moduleValue)) {
                            if (currentMode() == MODE_DEFAULT) {
                                if (container is ViewGroup && synchronized(trackedIcons) { trackedIcons.isNotEmpty() }) {
                                    visit(container) { WhiteIconTint.restore(it) }
                                }
                            } else {
                                // SystemUI may replace/reset the ImageView drawable a moment after
                                // bind() returns. Recheck on the next frame and once after the
                                // notification update settles, without polling continuously.
                                scheduleApply(container)
                                container?.let { target ->
                                    target.postDelayed({ safely(TAG) { if (currentMode() != MODE_DEFAULT) trackAndApply(target) } }, 16L)
                                    target.postDelayed({ safely(TAG) { if (currentMode() != MODE_DEFAULT) trackAndApply(target) } }, 64L)
                                    target.postDelayed({ safely(TAG) { if (currentMode() != MODE_DEFAULT) trackAndApply(target) } }, 160L)
                                }
                            }
                        }
                    }
                    result
                }
            }
            log(module) { "hooked global island side-icon color bind=${bindMethods.size}" }
        }.onFailure { error ->
            hookedClasses.removeIf { it.name == HOLDER_CLASS }
            if (error !is ClassNotFoundException) {
                logError(module, "failed to hook $HOLDER_CLASS: ${error.brief()}")
            }
        }
    }

    private fun scheduleApply(container: View?) {
        if (container == null) return
        synchronized(pendingContainers) {
            if (!pendingContainers.add(container)) return
        }
        container.post {
            safely(TAG) {
                pendingContainers.remove(container)
                if (currentMode() != MODE_DEFAULT) trackAndApply(container)
            }
        }
    }

    private fun trackAndApply(container: View) {
        if (container !is ViewGroup) return
        visit(container) { imageView ->
            trackedIcons.add(imageView)
            applyToIcon(imageView)
        }
    }

    private fun reapplyTrackedIcons() {
        val isDefault = currentMode() == MODE_DEFAULT
        val icons = synchronized(trackedIcons) {
            trackedIcons.toList().also { if (isDefault) trackedIcons.clear() }
        }
        icons.forEach { imageView -> imageView.post { safely(TAG) { applyToIcon(imageView) } } }
    }

    private fun visit(view: View, action: (ImageView) -> Unit) {
        when (view) {
            is ImageView -> action(view)
            is ViewGroup -> for (index in 0 until view.childCount) {
                visit(view.getChildAt(index), action)
            }
        }
    }

    private fun applyToIcon(imageView: ImageView) =
        WhiteIconTint.apply(imageView, TextColorPolicy.wantsDark(currentMode(), statusBarTintIsBlack()))

    private fun currentMode(): String = when (val mode =
        ConfigManager.getString(KEY_ICON_COLOR_MODE, MODE_DEFAULT)
    ) {
        MODE_BLACK, MODE_FOLLOW_STATUS_BAR, MODE_INVERT_STATUS_BAR ->
            mode
        else -> MODE_DEFAULT
    }

    private fun statusBarTintIsBlack(): Boolean =
        StatusBarTextColorHook.getReadableTint() == Color.BLACK

    private fun isSideModule(module: Any?): Boolean {
        val name = module?.toString()?.lowercase() ?: return false
        if (name in SIDE_MODULES) return true
        // Image/text templates use numbered module names for the same small-island
        // picture slot, for example moduleImageText_1.
        if (name.startsWith("moduleimagetext_")) return true
        return (name.contains("left") || name.contains("right")) &&
            !name.contains("small") &&
            !name.contains("center") &&
            !name.contains("expand") &&
            !name.contains("focus")
    }

    private fun logDiagnostic(module: XposedModule, moduleValue: Any?, container: View?) {
        if (!io.github.leekin2.xhyperisland.xposed.ConfigManager.isDebugLogEnabled()) return
        val index = diagnosticCount.incrementAndGet()
        if (index > 24) return
        val children = buildString {
            describeViews(container, this, 0)
        }
        log(module) {
            "bind#$index module=${moduleValue?.javaClass?.name}:${moduleValue} " +
                "container=${container?.javaClass?.name} children=$children"
        }
    }

    private fun describeViews(view: View?, output: StringBuilder, depth: Int) {
        if (view == null || depth > 3) return
        repeat(depth) { output.append("  ") }
        if (view is ImageView) {
            val drawable = view.drawable
            output.append("ImageView(drawable=${drawable?.javaClass?.name},")
            output.append("bounds=${drawable?.bounds},alpha=${drawable?.alpha}")
            if (drawable != null) {
                output.append(",sample=${sampleDescription(drawable)}")
            }
            output.append(")")
        } else {
            output.append(view.javaClass.name)
        }
        output.append(';')
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                describeViews(view.getChildAt(index), output, depth + 1)
            }
        }
    }

    private fun sampleDescription(source: Drawable): String = WhiteIconTint.describe(source)
}
