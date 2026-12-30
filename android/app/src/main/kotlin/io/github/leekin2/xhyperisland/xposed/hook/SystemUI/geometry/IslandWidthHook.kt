package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import android.view.View
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.ResourceDimenHook
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModule
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

object BigIslandMinWidthHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandWidthHook]"
    private const val KEY_MAX_WIDTH = "pref_big_island_max_width"
    private const val KEY_MIN_WIDTH = "pref_big_island_min_width"
    private const val KEY_SMALL_WIDTH = "pref_small_island_width"
    private const val KEY_SMALL_OFFSET = "pref_small_island_horizontal_offset"
    private const val STOCK_SMALL_WIDTH_DP = 34
    private const val ISLAND_SPACE_RESOURCE = "island_space"
    private const val BASE_CONTENT_VIEW_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
    private const val HELPER_PREFIX =
        "miui.systemui.dynamicisland.window.content.helpers.DynamicIslandContentView"
    private const val PHONE_HELPER_CLASS = "${HELPER_PREFIX}PhoneHelper"
    private const val SIZE_REPOSITORY_CLASS =
        "miui.systemui.dynamicisland.data.repository.DynamicIslandSizeRepository"

    /** Fields of HyperOS's cached sizes and the dimensions that fill them. */
    private val cachedWidths = mapOf(
        "Phone" to mapOf("bigIslandMinWidth" to "big_island_min_width"),
        "Pad" to mapOf(
            "bigIslandMinWidth" to "big_island_min_width_pad",
            "bigIslandMaxWidth" to "big_island_max_width_pad",
        ),
    )

    override fun getTag() = TAG

    internal data class WidthSnapshot(
        val minWidthDp: Int,
        val maxWidthDp: Int,
        val smallWidthDp: Int,
        val smallOffsetDp: Int,
    )

    private var hookedLegacyCalculateMaxWidthWithSmall = false
    private var hookedModernCalculateMaxWidthWithSmall = false
    private var hookedSetMaxWidth = false
    private val hookedContentShift = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )
    private val hookedHelpers = WeakHashMap<Class<*>, Unit>()
    private val registrationLock = Any()
    private var dynamicClassLoaderCallbackRegistered = false
    @Volatile private var widthSnapshot = WidthSnapshot(0, 0, 34, 0)

    internal fun readWidthSnapshot(getInt: (String, Int) -> Int): WidthSnapshot = WidthSnapshot(
        minWidthDp = getInt(KEY_MIN_WIDTH, 0),
        maxWidthDp = getInt(KEY_MAX_WIDTH, 0),
        smallWidthDp = getInt(KEY_SMALL_WIDTH, 34),
        smallOffsetDp = getInt(KEY_SMALL_OFFSET, 0),
    )

    private fun dpToPx(dp: Int): Float {
        val density = Resources.getSystem().displayMetrics.density
        return dp * density
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        widthSnapshot = readWidthSnapshot(ConfigManager::getInt)
        registerDimensionResources(module)
        hookDynamicClassLoaders(module)
    }

    override fun onConfigChanged() {
        val next = readWidthSnapshot(ConfigManager::getInt)
        if (next == widthSnapshot) return
        widthSnapshot = next
        IslandRemeasure.request()
    }

    /** Tablet PadHelper does not cap min width against big_island_max_width_pad; clamp it here. */
    internal fun clampPadMinWidthPx(configuredPx: Float, maxPadWidthPx: Float?): Float =
        if (maxPadWidthPx != null && maxPadWidthPx > 0f) {
            configuredPx.coerceAtMost(maxPadWidthPx)
        } else {
            configuredPx
        }

    /** Caps tablet max width to the screen width and keeps it at or above the configured min width. */
    internal fun clampPadMaxWidthPx(
        configuredPx: Float,
        minWidthPx: Float?,
        screenWidthPx: Float,
    ): Float {
        val upper = if (screenWidthPx > 0f) screenWidthPx else configuredPx
        val lower = if (minWidthPx != null && minWidthPx > 0f) {
            minWidthPx.coerceAtMost(upper)
        } else {
            0f
        }
        return configuredPx.coerceIn(lower, upper)
    }

    /**
     * How far the island's middle moves when a small island joins it. HyperOS shifts the content by a
     * constant that only fits its own small island width; null keeps that constant where the island is
     * not centred on the screen, as on tablets.
     */
    internal fun contentShiftWithSmall(
        x: Int,
        width: Int,
        xWithSmall: Int,
        widthWithSmall: Int,
        screenWidth: Int,
    ): Float? {
        val middle = x + width / 2f
        if (width <= 0 || widthWithSmall <= 0 || abs(middle - screenWidth / 2f) > 2f) return null
        return xWithSmall + widthWithSmall / 2f - middle
    }

    private fun hookContentShift(module: XposedModule, clazz: Class<*>) {
        val int = Int::class.javaPrimitiveType
        val method = clazz.declaredMethods.firstOrNull {
            it.name == "computeBigIslandTx" && it.returnType == Float::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(int, int, int, int))
        } ?: return
        if (!hookedContentShift.add(clazz)) return
        module.profiledHook("BigIslandMinWidthHook", method).intercept { chain ->
            val stock = chain.proceed()
            val shift = runCatching {
                if (widthSnapshot.smallWidthDp == STOCK_SMALL_WIDTH_DP) return@runCatching null
                val screenWidth = (chain.thisObject as View).resources.displayMetrics.widthPixels
                contentShiftWithSmall(
                    chain.args[0] as Int, chain.args[1] as Int,
                    chain.args[2] as Int, chain.args[3] as Int, screenWidth,
                )
            }.getOrNull()
            shift ?: stock
        }
        log(module) { "hooked computeBigIslandTx" }
    }

    private fun resolveConfiguredMaxPadWidthPx(resources: Resources): Float? {
        val configuredMaxDp = ConfigManager.getInt(KEY_MAX_WIDTH, 0)
        if (configuredMaxDp <= 0) return null
        val maxPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            configuredMaxDp.coerceIn(1..1000).toFloat(),
            resources.displayMetrics,
        )
        val configuredMinDp = ConfigManager.getInt(KEY_MIN_WIDTH, 0)
        val minPx = if (configuredMinDp > 0) {
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                configuredMinDp.coerceIn(1..500).toFloat(),
                resources.displayMetrics,
            )
        } else {
            null
        }
        return clampPadMaxWidthPx(maxPx, minPx, resources.displayMetrics.widthPixels.toFloat())
    }

    private fun resolveMaxPadWidthPx(resources: Resources): Float? {
        resolveConfiguredMaxPadWidthPx(resources)?.let { return it }
        val id = dimenId(resources, "big_island_max_width_pad")
        if (id == 0) return null
        return runCatching { resources.getDimension(id) }.getOrNull()?.takeIf { it > 0f }
    }

    private fun dimenId(resources: Resources, name: String): Int =
        listOf("miui.systemui.plugin", "com.android.systemui")
            .firstNotNullOfOrNull { pkg -> resources.getIdentifier(name, "dimen", pkg).takeIf { it != 0 } }
            ?: 0

    private fun registerDimensionResources(module: XposedModule) {
        ResourceDimenHook.registerDpOrSystem(
            module,
            "big_island_min_width",
            KEY_MIN_WIDTH,
            0,
            1..500,
        )
        ResourceDimenHook.register(module, "big_island_max_width_pad") { resources ->
            resolveConfiguredMaxPadWidthPx(resources)
        }
        ResourceDimenHook.register(module, "big_island_min_width_pad") { resources ->
            val configuredDp = ConfigManager.getInt(KEY_MIN_WIDTH, 0)
            if (configuredDp == 0) {
                null
            } else {
                val configuredPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    configuredDp.coerceIn(1..500).toFloat(),
                    resources.displayMetrics,
                )
                clampPadMinWidthPx(configuredPx, resolveMaxPadWidthPx(resources))
            }
        }
        ResourceDimenHook.registerDpOrSystem(
            module,
            "small_island_width",
            KEY_SMALL_WIDTH,
            34,
            1..100,
        )
        ResourceDimenHook.registerDpOffset(
            module,
            ISLAND_SPACE_RESOURCE,
            KEY_SMALL_OFFSET,
            0,
            -10..50,
        )
    }

    private fun hookContentViewClasses(module: XposedModule, classLoader: ClassLoader) {
        synchronized(registrationLock) {
            hookBaseContentView(module, classLoader)
            hookModernMaxWidthWithSmall(module, classLoader)
            cachedWidths.forEach { (device, widths) -> hookCachedWidths(module, classLoader, device, widths) }
        }
    }

    /**
     * HyperOS reads these widths at start and after a configuration change, then keeps them. Updating its
     * copy before each measurement lets a changed setting reach the next island.
     */
    private fun hookCachedWidths(
        module: XposedModule,
        classLoader: ClassLoader,
        device: String,
        widths: Map<String, String>,
    ) {
        try {
            val helper = classLoader.loadClass("$HELPER_PREFIX${device}Helper")
            if (helper in hookedHelpers) return
            val measure = helper.declaredMethods.firstOrNull {
                it.name == "calculateBigIslandWidth" && it.parameterTypes.size == 1 && !it.isBridge
            } ?: return
            val context = helper.getDeclaredField("context").apply { isAccessible = true }
            val repository = helper.getDeclaredField("sizeRepository").apply { isAccessible = true }
            val sizes = repository.type.getMethod("get${device}ContentViewDimensions")
            val current = sizes.returnType.getMethod("getValue")
            val sizesClass = classLoader.loadClass(SIZE_REPOSITORY_CLASS + "$" + device + "ContentViewDimensions")
            val fields = widths.map { (field, resource) ->
                sizesClass.getDeclaredField(field).apply { isAccessible = true } to resource
            }
            val ids = IntArray(fields.size)
            hookedHelpers[helper] = Unit
            module.profiledHook("BigIslandMinWidthHook", measure).intercept { chain ->
                runCatching {
                    val owner = chain.thisObject
                    val resources = (context.get(owner) as Context).resources
                    val cached = current.invoke(sizes.invoke(repository.get(owner)))
                    fields.forEachIndexed { index, (field, resource) ->
                        if (ids[index] == 0) ids[index] = dimenId(resources, resource)
                        if (ids[index] == 0) return@forEachIndexed
                        val width = resources.getDimensionPixelSize(ids[index])
                        if (field.getInt(cached) != width) field.setInt(cached, width)
                    }
                }.onFailure { failure ->
                    logFailureOnce(module, "cached-widths-$device") { "cached widths unavailable: $failure" }
                }
                chain.proceed()
            }
            log(module) { "hooked calculateBigIslandWidth on ${helper.simpleName}" }
        } catch (_: ClassNotFoundException) {
        } catch (e: Exception) {
            logError(module, "failed to hook cached widths ($device): ${e.brief()}")
        }
    }

    private fun hookBaseContentView(module: XposedModule, classLoader: ClassLoader) {
        try {
            val clazz = classLoader.loadClass(BASE_CONTENT_VIEW_CLASS)
            hookContentShift(module, clazz)

            // 旧版 SystemUI 将双岛宽度计算放在 BaseContentView 中。
            if (!hookedLegacyCalculateMaxWidthWithSmall) {
                val calculateMaxWidthWithSmallMethod = clazz.declaredMethods.firstOrNull {
                    it.name == "calculateMaxWidthWithSmall" &&
                        it.returnType == Float::class.javaPrimitiveType
                }
                if (calculateMaxWidthWithSmallMethod != null) {
                    module.profiledHook("BigIslandMinWidthHook", calculateMaxWidthWithSmallMethod).intercept { chain ->
                        val maxWidthDp = ConfigManager.getInt(KEY_MAX_WIDTH, 0)
                        if (maxWidthDp <= 0) {
                            return@intercept chain.proceed()
                        }

                        val maxWidthPx = dpToPx(maxWidthDp.coerceIn(1, 1000))

                        return@intercept maxWidthPx
                    }
                    hookedLegacyCalculateMaxWidthWithSmall = true
                    log(module) { "hooked legacy calculateMaxWidthWithSmall on $BASE_CONTENT_VIEW_CLASS" }
                }
            }

            // Hook setMaxWidth - 控制无小岛时的大岛最大宽度
            if (!hookedSetMaxWidth) {
                val setMaxWidthMethod = clazz.declaredMethods.firstOrNull {
                    it.name == "setMaxWidth" && it.parameterTypes.size == 3 &&
                        it.parameterTypes.all { type -> type == Float::class.javaPrimitiveType }
                } ?: clazz.declaredMethods.firstOrNull {
                    it.name == "setMaxWidth" &&
                        it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == Float::class.javaPrimitiveType
                }
                if (setMaxWidthMethod != null) {
                    val maxWidthField = clazz.getDeclaredField("maxWidth").apply { isAccessible = true }
                    val clockWidthField = if (setMaxWidthMethod.parameterTypes.size == 3) {
                        clazz.getDeclaredField("clockWidth").apply { isAccessible = true }
                    } else {
                        null
                    }
                    val batteryWidthField = if (setMaxWidthMethod.parameterTypes.size == 3) {
                        clazz.getDeclaredField("batteryWidth").apply { isAccessible = true }
                    } else {
                        null
                    }
                    module.profiledHook("BigIslandMinWidthHook", setMaxWidthMethod).intercept { chain ->
                        val maxWidthDp = ConfigManager.getInt(KEY_MAX_WIDTH, 0)
                        if (maxWidthDp <= 0) {
                            return@intercept chain.proceed()
                        }

                        val maxWidthDpClamped = maxWidthDp.coerceIn(1, 1000)
                        val target = chain.thisObject ?: return@intercept chain.proceed()
                        val maxWidthPx = dpToPx(maxWidthDpClamped)
                        maxWidthField.setFloat(target, maxWidthPx)

                        if (clockWidthField != null && batteryWidthField != null) {
                            val clockWidth = (chain.args.getOrNull(1) as? Number)?.toFloat() ?: -1f
                            val batteryWidth = (chain.args.getOrNull(2) as? Number)?.toFloat() ?: -1f
                            clockWidthField.setFloat(target, clockWidth)
                            batteryWidthField.setFloat(target, batteryWidth)
                        }
                        return@intercept null
                    }
                    hookedSetMaxWidth = true
                    log(module) { "hooked setMaxWidth(${setMaxWidthMethod.parameterTypes.size} args) on $BASE_CONTENT_VIEW_CLASS" }
                }
            }
        } catch (_: ClassNotFoundException) {
        } catch (e: Exception) {
            logError(module, "failed to hook $BASE_CONTENT_VIEW_CLASS: ${e.brief()}")
        }
    }

    private fun hookModernMaxWidthWithSmall(module: XposedModule, classLoader: ClassLoader) {
        if (hookedModernCalculateMaxWidthWithSmall) return
        try {
            val clazz = classLoader.loadClass(PHONE_HELPER_CLASS)
            val method = clazz.declaredMethods.firstOrNull {
                it.name == "calculateMaxWidthWithSmall" &&
                    it.returnType == Float::class.javaPrimitiveType &&
                    it.parameterTypes.size == 2 &&
                    it.parameterTypes[0].name ==
                        "miui.systemui.dynamicisland.model.IslandContentViewCalculationParams"
            } ?: return
            val paramsClass = method.parameterTypes[0]
            val getSmallIslandViewWidth = paramsClass.getMethod("getSmallIslandViewWidth")
            val getSpace = paramsClass.getMethod("getSpace")

            module.profiledHook("BigIslandMinWidthHook", method).intercept { chain ->
                val maxWidthDp = ConfigManager.getInt(KEY_MAX_WIDTH, 0)
                if (maxWidthDp <= 0) {
                    return@intercept chain.proceed()
                }

                val params = chain.args.getOrNull(0) ?: return@intercept chain.proceed()
                val smallWidth = (getSmallIslandViewWidth.invoke(params) as Number).toInt()
                val space = (getSpace.invoke(params) as Number).toInt()
                // 新版方法限制的是大岛、小岛和间距的组合宽度。
                val combinedMaxWidth =
                    dpToPx(maxWidthDp.coerceIn(1, 1000)) + smallWidth + space

                combinedMaxWidth
            }
            hookedModernCalculateMaxWidthWithSmall = true
            log(module) { "hooked modern calculateMaxWidthWithSmall on $PHONE_HELPER_CLASS" }
        } catch (_: ClassNotFoundException) {
        } catch (e: Exception) {
            logError(module, "failed to hook calculateMaxWidthWithSmall on $PHONE_HELPER_CLASS: ${e.brief()}")
        }
    }

    private fun hookDynamicClassLoaders(module: XposedModule) {
        synchronized(registrationLock) {
            if (dynamicClassLoaderCallbackRegistered) return
            dynamicClassLoaderCallbackRegistered = true
        }
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { cl ->
            hookContentViewClasses(module, cl)
        }
    }
}
