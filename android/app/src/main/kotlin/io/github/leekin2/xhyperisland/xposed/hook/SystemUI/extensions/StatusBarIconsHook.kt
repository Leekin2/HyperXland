package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.graphics.Matrix
import android.view.View
import android.view.ViewGroup
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * Size and position of the clock, notification icons, system icons and battery in the status bar.
 *
 * Only the drawing changes, through [View.setAnimationMatrix]: System UI's own scale, translation
 * and layout stay as they are, so its animations and the space it reserves for the island are not
 * touched, and removing the matrix restores the stock look.
 */
object StatusBarIconsHook : BaseHook() {
    private const val TAG = "HyperIsland[StatusBarIcons]"
    internal const val PREF_SCALE = "pref_status_bar_icon_scale"
    internal const val PREF_OFFSET_Y = "pref_status_bar_icon_offset_y"
    internal const val PREF_SIDE_INSET = "pref_status_bar_icon_side_inset"

    private const val PHONE_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView"
    private const val START_FIELD = "mStatusBarLeftContainer"
    private const val END_FIELD = "mSystemIconArea"

    /** Holds the notification icons, inside [END_FIELD], where no camera cutout splits the bar. */
    private const val WIDE_NOTIFICATIONS_FIELD = "mFullscreenStatusBarNotificationIconArea"

    private val mainHandler by lazy { SafeHandler(TAG) }

    /** [anchor] is the container whose outer edge stays in place while the icons change size. */
    private class Target(bar: View, anchor: View, val atStart: Boolean) {
        val bar = WeakReference(bar)
        val anchor = WeakReference(anchor)
    }

    /** Main thread only. */
    private val targets = WeakHashMap<View, Target>()
    private val observed = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val hookedClasses = Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())

    @Volatile private var look = StatusBarIconLook()

    private val onLayout = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        safely(TAG) { if (l != ol || t != ot || r != or || b != ob) applyAll() }
    }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        look = readLook()
        val clazz = runCatching { Class.forName(PHONE_STATUS_BAR_VIEW, false, param.defaultClassLoader) }
            .getOrElse {
                logWarn(module, "status bar view not found on this ROM: ${it.brief()}")
                return
            }
        if (!hookedClasses.add(clazz)) return
        for (name in listOf("onFinishInflate", "onAttachedToWindow")) {
            val method = runCatching { clazz.getDeclaredMethod(name) }.getOrNull() ?: continue
            module.profiledHook(TAG, method).intercept { chain ->
                val result = chain.proceed()
                (chain.thisObject as? View)?.let { bar -> safely(TAG) { adopt(bar) } }
                result
            }
        }
        // The setting can be turned on while the status bar already exists.
        mainHandler.post { safely(TAG) { windowRoots().forEach(::scan) } }
        log(module) { "hooked $PHONE_STATUS_BAR_VIEW" }
    }

    override fun onConfigChanged() {
        val next = readLook()
        if (next == look) return
        look = next
        mainHandler.post { safely(TAG) { applyAll() } }
    }

    private fun readLook() = StatusBarIconLook.of(
        ConfigManager.getInt(PREF_SCALE, StatusBarIconLook.DEFAULT_SCALE),
        ConfigManager.getInt(PREF_OFFSET_Y, 0),
        ConfigManager.getInt(PREF_SIDE_INSET, 0),
    )

    private fun windowRoots(): List<View> {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null) ?: return emptyList()
        val views = global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance)
        return (views as? List<*>)?.filterIsInstance<View>().orEmpty().toList()
    }

    private fun scan(view: View) {
        if (view.javaClass.name == PHONE_STATUS_BAR_VIEW) return adopt(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i))
    }

    private fun adopt(bar: View) {
        val start = readField(bar, START_FIELD) as? View
        val end = readField(bar, END_FIELD) as? View
        val wideNotifications = readField(bar, WIDE_NOTIFICATIONS_FIELD) as? View
        start?.let { targets[it] = Target(bar, it, atStart = true) }
        end?.let { addEnd(bar, it, it, start ?: it, wideNotifications) }
        for (view in listOfNotNull(start, end, wideNotifications) + targets.keys) {
            if (observed.add(view)) view.addOnLayoutChangeListener(onLayout)
        }
        applyAll()
    }

    /** The notification icons belong to the clock's side even when they are laid out on the other one. */
    private fun addEnd(bar: View, view: View, end: View, start: View, wideNotifications: View?) {
        when {
            view === wideNotifications -> targets[view] = Target(bar, start, atStart = true)
            view is ViewGroup && wideNotifications != null && isInside(wideNotifications, view) ->
                for (i in 0 until view.childCount) addEnd(bar, view.getChildAt(i), end, start, wideNotifications)
            else -> targets[view] = Target(bar, end, atStart = false)
        }
    }

    private fun isInside(view: View, ancestor: View): Boolean =
        generateSequence(view.parent) { it.parent }.any { it === ancestor }

    /** Position by layout alone, without anyone's animations. */
    private fun leftIn(bar: View, view: View): Int =
        view.left + generateSequence(view.parent as? View) { it.parent as? View }
            .takeWhile { it !== bar }.sumOf { it.left - it.scrollX }

    private fun readField(owner: Any, name: String): Any? {
        var clazz: Class<*>? = owner.javaClass
        while (clazz != null) {
            runCatching { clazz!!.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
                ?.let { return it.get(owner) }
            clazz = clazz.superclass
        }
        return null
    }

    private fun applyAll() = targets.entries.toList().forEach { (view, target) -> apply(view, target) }

    private fun apply(view: View, target: Target) {
        val current = look
        val bar = target.bar.get()
        val anchor = target.anchor.get()
        if (current.isDefault || bar == null || anchor == null || view.width == 0 || view.height == 0) {
            view.setAnimationMatrix(null)
            return
        }
        val atLeft = target.atStart != (view.layoutDirection == View.LAYOUT_DIRECTION_RTL)
        val edge = leftIn(bar, anchor) + if (atLeft) 0 else anchor.width
        val density = view.resources.displayMetrics.density
        view.setAnimationMatrix(
            Matrix().apply {
                val scale = current.scale / 100f
                setScale(scale, scale, (edge - leftIn(bar, view)).toFloat(), view.height / 2f)
                postTranslate(
                    current.sideInset * density * if (atLeft) 1 else -1,
                    current.offsetY * density,
                )
            },
        )
    }
}

/** [scale] in percent; [offsetY] (down) and [sideInset] (away from the screen edge) in dp. */
internal data class StatusBarIconLook(
    val scale: Int = DEFAULT_SCALE,
    val offsetY: Int = 0,
    val sideInset: Int = 0,
) {
    val isDefault: Boolean get() = this == StatusBarIconLook()

    companion object {
        const val DEFAULT_SCALE = 100
        val SCALE = 80..120
        val OFFSET_Y = -6..6
        val SIDE_INSET = -8..16

        fun of(scale: Int, offsetY: Int, sideInset: Int) = StatusBarIconLook(
            scale.coerceIn(SCALE),
            offsetY.coerceIn(OFFSET_Y),
            sideInset.coerceIn(SIDE_INSET),
        )
    }
}
