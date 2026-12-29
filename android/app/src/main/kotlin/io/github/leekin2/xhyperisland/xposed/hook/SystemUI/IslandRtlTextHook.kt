package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import android.content.res.Resources
import android.view.View
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.describeError
import io.github.leekin2.xhyperisland.xposed.utils.logSafeErrorOnce
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * Fixes HyperOS island view-holders clipping the leading characters of overflowing RTL titles.
 *
 * In both IslandRightTextViewHolder and IslandTextViewHolder, case7 shifts overflowing text to the
 * left edge using only CommonUtils.isLayoutRtl(context) instead of text directionality. Shifting
 * by `-overflow` aligns RTL-leading text to the right edge in all four side × system-RTL cases.
 */
object IslandRtlTextHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandRtlText]"

    private val TEXT_HOLDER_CLASSES = arrayOf(
        "miui.systemui.dynamicisland.module.IslandRightTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandTextViewHolder",
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )
    private val padResolvers = WeakHashMap<ClassLoader, PadResolver>()
    private val dimenIdsByResources = WeakHashMap<Resources, DimenIds>()
    private val currentUpdateWidth = ThreadLocal<Int>()

    private data class DimenIds(
        val areaPadding: Int,
        val textPadding: Int,
        val textPaddingPad: Int,
        val cutoutPadding: Int,
    )

    private class PadResolver(
        private val utilsInstance: Any?,
        private val isPadNoPropMethod: Method?,
        private val commonInstance: Any?,
        private val isTabletMethod: Method?,
    ) {
        fun isPad(dynamicIslandData: Any?): Boolean {
            val uInstance = utilsInstance
            val padMethod = isPadNoPropMethod
            if (uInstance != null && padMethod != null && dynamicIslandData != null) {
                runCatching { padMethod.invoke(uInstance, dynamicIslandData) as? Boolean }
                    .getOrNull()
                    ?.let { return it }
            }
            val cInstance = commonInstance
            val tabletMethod = isTabletMethod
            if (cInstance != null && tabletMethod != null) {
                runCatching { tabletMethod.invoke(cInstance) as? Boolean }
                    .getOrNull()
                    ?.let { return it }
            }
            return false
        }
    }

    private data class HolderBinding(
        val titleField: Field,
        val getDynamicIslandData: Method?,
        val padResolver: PadResolver,
    )

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookLoader(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { pluginLoader ->
            hookLoader(module, pluginLoader)
        }
    }

    private fun hookLoader(module: XposedModule, loader: ClassLoader) {
        TEXT_HOLDER_CLASSES.forEach { className ->
            hookHolderClass(module, loader, className)
        }
    }

    private fun hookHolderClass(module: XposedModule, loader: ClassLoader, className: String) {
        val clazz = try {
            Class.forName(className, false, loader)
        } catch (_: ClassNotFoundException) {
            return
        } catch (e: Throwable) {
            logFailureOnce(module, "load:$className") { "$className unavailable: ${describeError(e)}" }
            return
        }
        synchronized(hookedClasses) {
            if (!hookedClasses.add(clazz)) return
        }
        runCatching {
            val titleField = clazz.getDeclaredField("title").apply { isAccessible = true }
            val updateWidth = clazz.getDeclaredMethod("updateWidth", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val titleAnim = clazz.getDeclaredMethod(
                "titleAnimation",
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            val getDynamicIslandData = runCatching { clazz.getMethod("getDynamicIslandData") }.getOrNull()
            val binding = HolderBinding(
                titleField = titleField,
                getDynamicIslandData = getDynamicIslandData,
                padResolver = resolvePadResolver(loader),
            )

            module.profiledHook("IslandRtlTextHook", updateWidth).intercept { chain ->
                val prev = currentUpdateWidth.get()
                (chain.args.firstOrNull() as? Int)?.let(currentUpdateWidth::set)
                try {
                    chain.proceed()
                } finally {
                    if (prev == null) currentUpdateWidth.remove() else currentUpdateWidth.set(prev)
                }
            }

            module.profiledHook("IslandRtlTextHook", titleAnim).intercept { chain ->
                val adjusted = runCatching {
                    val scale = chain.args.getOrNull(0) as? Float ?: return@runCatching null
                    if (scale >= 1f) return@runCatching null
                    val transX = chain.args.getOrNull(1) as? Float ?: return@runCatching null
                    val holder = chain.thisObject ?: return@runCatching null
                    val title = binding.titleField.get(holder) as? TextView ?: return@runCatching null
                    val text = title.text ?: return@runCatching null
                    if (text.isEmpty() || !isRtlLeading(text)) return@runCatching null
                    val availableWidth = resolveAvailableWidth(holder, title, binding)
                    if (availableWidth <= 0) return@runCatching null
                    val measuredWidth = title.paint.measureText(text, 0, text.length).toInt()
                    computeRtlTranslationX(
                        text = text,
                        scale = scale,
                        systemTransX = transX,
                        measuredWidthPx = measuredWidth,
                        availableWidthPx = availableWidth,
                    )
                }.getOrElse { t ->
                    logSafeErrorOnce("$TAG:titleAnim:$className", t)
                    null
                }
                if (adjusted != null) {
                    val args = chain.args.toTypedArray()
                    args[1] = adjusted
                    chain.proceed(args)
                } else {
                    chain.proceed()
                }
            }
            log(module) { "hooked RTL text overflow fix on $className" }
        }.onFailure {
            logFailureOnce(module, "install:$className") { "$className RTL hook failed: ${describeError(it)}" }
        }
    }

    private fun resolvePadResolver(loader: ClassLoader): PadResolver {
        synchronized(padResolvers) {
            padResolvers[loader]?.let { return it }
        }
        val utilsClass = runCatching {
            Class.forName("miui.systemui.dynamicisland.DynamicIslandUtils", false, loader)
        }.getOrNull()
        val utilsInstance = runCatching { utilsClass?.getField("INSTANCE")?.get(null) }.getOrNull()
        val isPadNoProp = runCatching {
            utilsClass?.declaredMethods?.firstOrNull {
                it.name == "isDynamicIslandPadNoPropOnce" && it.parameterCount == 1
            }?.apply { isAccessible = true }
        }.getOrNull()

        val commonClass = runCatching {
            Class.forName("miui.systemui.util.CommonUtils", false, loader)
        }.getOrNull()
        val commonInstance = runCatching { commonClass?.getField("INSTANCE")?.get(null) }.getOrNull()
        val isTablet = runCatching {
            commonClass?.getMethod("getIS_TABLET")
        }.getOrNull()

        val resolver = PadResolver(utilsInstance, isPadNoProp, commonInstance, isTablet)
        synchronized(padResolvers) {
            padResolvers[loader] = resolver
        }
        return resolver
    }

    private fun resolveDimenIds(title: TextView): DimenIds? {
        val res = title.resources ?: return null
        synchronized(dimenIdsByResources) {
            dimenIdsByResources[res]?.let { return it }
        }
        val viewId = title.id
        if (viewId == View.NO_ID) return null
        val pkg = runCatching { res.getResourcePackageName(viewId) }.getOrNull() ?: return null
        val ids = DimenIds(
            areaPadding = res.getIdentifier("island_area_padding", "dimen", pkg),
            textPadding = res.getIdentifier("text_padding", "dimen", pkg),
            textPaddingPad = res.getIdentifier("text_padding_pad", "dimen", pkg),
            cutoutPadding = res.getIdentifier("island_area_padding_cutout", "dimen", pkg),
        )
        synchronized(dimenIdsByResources) {
            dimenIdsByResources[res] = ids
        }
        return ids
    }

    private fun resolveAvailableWidth(
        holder: Any,
        title: TextView,
        binding: HolderBinding,
    ): Int {
        val totalWidth = currentUpdateWidth.get() ?: return -1
        val res = title.resources ?: return -1
        val ids = resolveDimenIds(title) ?: return -1
        val data = runCatching { binding.getDynamicIslandData?.invoke(holder) }.getOrNull()
        val isPad = binding.padResolver.isPad(data)
        val textPadId = if (isPad) ids.textPaddingPad else ids.textPadding
        if (ids.areaPadding == 0 || textPadId == 0 || ids.cutoutPadding == 0) return -1
        return totalWidth -
            res.getDimensionPixelSize(ids.areaPadding) -
            res.getDimensionPixelSize(textPadId) -
            res.getDimensionPixelSize(ids.cutoutPadding)
    }

    internal fun isRtlLeading(text: CharSequence): Boolean {
        for (i in 0 until text.length) {
            when (Character.getDirectionality(text[i])) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            }
        }
        return false
    }

    /**
     * Pure RTL translation calculation for overflowing island titles:
     * `adjusted = systemTransX - overflow` only when text starts with an RTL character,
     * `scale < 1f`, and `overflow = measuredWidthPx * scale - availableWidthPx > 0f`.
     *
     * Returns null when the system's translation must remain unchanged.
     */
    internal fun computeRtlTranslationX(
        text: CharSequence,
        scale: Float,
        systemTransX: Float,
        measuredWidthPx: Int,
        availableWidthPx: Int,
    ): Float? {
        if (text.isEmpty() || scale >= 1f || measuredWidthPx <= 0 || availableWidthPx <= 0) return null
        if (!isRtlLeading(text)) return null
        val overflow = measuredWidthPx * scale - availableWidthPx
        if (overflow <= 0f) return null
        return systemTransX - overflow
    }
}
