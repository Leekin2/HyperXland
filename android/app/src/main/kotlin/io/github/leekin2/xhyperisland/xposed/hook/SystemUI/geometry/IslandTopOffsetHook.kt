package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import android.util.TypedValue
import android.view.View
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Moves the island away from the top edge of the screen.
 *
 * The window stays where it is: animations are computed from the content view, so a shifted window
 * would jump when they end. The content view gets the offset instead.
 *
 * Phones place the island around cutoutY, which DynamicIslandSizeRepository hands to every content view
 * through setCutoutY(float). Tablets ignore it and centre the island in the status bar:
 * islandViewMarginTop = ((statusBarHeight + statusBarDateMarginTop) - islandViewHeight) / 2.
 * calculateBigIslandY() lays its views out before it returns, so on tablets that margin carries the
 * offset while it runs.
 */
object IslandTopOffsetHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandTopOffset]"
    private const val KEY_TOP_OFFSET = "pref_island_top_offset"
    private const val CONTENT_VIEW_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
    private const val COMMON_UTILS_CLASS = "miui.systemui.util.CommonUtils"

    @Volatile private var topOffsetDp = 0.0
    @Volatile private var hookedContentView = false
    @Volatile private var cachedIsTablet: Boolean? = null
    private val main by lazy { SafeHandler(TAG) }

    /** Content views with the cutoutY HyperOS gave them, so a new offset never adds to an old one. */
    private val activeViews = Collections.synchronizedMap(WeakHashMap<View, Float>())

    override fun getTag() = TAG

    override fun onConfigChanged() {
        val previous = topOffsetDp
        loadConfig()
        // Every setting reports here, on a binder thread; the views belong to the main thread.
        if (topOffsetDp != previous) main.post { placeActiveViews() }
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        loadConfig()
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            hookContentView(module, classLoader)
        }
    }

    private fun hookContentView(module: XposedModule, classLoader: ClassLoader) {
        if (hookedContentView) return
        try {
            val clazz = classLoader.loadClass(CONTENT_VIEW_CLASS)
            val setCutoutY = clazz.getDeclaredMethod("setCutoutY", Float::class.javaPrimitiveType)
            module.profiledHook("IslandTopOffsetHook", setCutoutY).intercept { chain ->
                val view = chain.thisObject as? View
                val cutoutY = (chain.args.getOrNull(0) as? Number)?.toFloat()
                if (view == null || cutoutY == null) return@intercept chain.proceed()
                activeViews[view] = cutoutY
                if (topOffsetDp == 0.0 || isTablet(classLoader)) chain.proceed()
                else chain.proceed(arrayOf(cutoutY + topOffsetPx(view)))
            }
            val calculateBigIslandY = clazz.declaredMethods.firstOrNull { method ->
                method.name == "calculateBigIslandY" && method.parameterTypes.isEmpty()
            }
            if (calculateBigIslandY != null) {
                module.profiledHook("IslandTopOffsetHook", calculateBigIslandY).intercept { chain ->
                    val view = chain.thisObject as? View
                    if (view == null || topOffsetDp == 0.0 || !isTablet(classLoader)) chain.proceed()
                    else withShiftedMargin(view, topOffsetPx(view).roundToInt()) { chain.proceed() }
                }
            }
            hookedContentView = true
            log(module) {
                "hooked $CONTENT_VIEW_CLASS.setCutoutY(float)" +
                    if (calculateBigIslandY != null) " + calculateBigIslandY()" else ""
            }
        } catch (_: ClassNotFoundException) {
        } catch (e: Exception) {
            logError(module, "hookContentView failed: ${e.brief()}")
        }
    }

    private fun isTablet(classLoader: ClassLoader): Boolean {
        cachedIsTablet?.let { return it }
        val resolved = runCatching {
            val utils = classLoader.loadClass(COMMON_UTILS_CLASS)
            val instance = utils.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
            val getter = utils.getMethod("getIS_TABLET")
            getter.invoke(instance) as? Boolean ?: false
        }.getOrDefault(false)
        cachedIsTablet = resolved
        return resolved
    }

    /** HyperOS's own entry point: it recalculates a shown island and waits for one that has no data yet. */
    private fun placeActiveViews() {
        val views = synchronized(activeViews) { activeViews.entries.map { it.key to it.value } }
        views.forEach { (view, cutoutY) ->
            safely(TAG) {
                view.javaClass.getMethod("setCutoutY", Float::class.javaPrimitiveType).invoke(view, cutoutY)
            }
        }
    }

    /** Runs [place] with the tablet's margin raised by twice the offset, because HyperOS halves the free space. */
    internal fun <T> withShiftedMargin(view: Any, offsetPx: Int, place: () -> T): T {
        val repository = findField(view.javaClass, "sizeRepository")?.get(view) ?: return place()
        val margin = findField(repository.javaClass, "statusBarDateMarginTop") ?: return place()
        val original = margin.getInt(repository)
        margin.setInt(repository, original + 2 * offsetPx)
        try {
            return place()
        } finally {
            margin.setInt(repository, original)
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? =
        generateSequence<Class<*>>(clazz) { it.superclass }.firstNotNullOfOrNull { owner ->
            runCatching { owner.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
        }

    private fun topOffsetPx(view: View): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        topOffsetDp.toFloat(),
        view.resources.displayMetrics,
    )

    private fun loadConfig() {
        topOffsetDp = ConfigManager.getDouble(KEY_TOP_OFFSET, 0.0)
    }
}
