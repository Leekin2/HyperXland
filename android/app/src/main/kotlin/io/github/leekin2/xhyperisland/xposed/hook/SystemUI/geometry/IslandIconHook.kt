package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.content.res.Resources
import android.view.ViewGroup
import android.widget.ImageView
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.ResourceDimenHook
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.Collections
import java.util.WeakHashMap

/** Scales icons while real and fake island module holders bind their content. */
object IslandIconHook : BaseHook() {
    private const val TAG = "HyperIsland[IslandIconSize]"
    private const val KEY_ICON_SIZE = "pref_island_icon_size"
    private const val KEY_ROUND_ICON_RADIUS = "pref_round_icon_radius"
    private const val KEY_ICON_PADDING = "pref_island_icon_padding"
    private const val ICON_RADIUS_RESOURCE = "island_icon_radius"
    private const val ICON_SIZE_RESOURCE = "island_fix_icon_size"
    private const val ICON_HOLDER_CLASS =
        "miui.systemui.dynamicisland.module.IslandIconViewHolder"
    private const val SMALL_ISLAND_ICON_MODULE = "modulePicSmallIsland"

    private data class OriginalSize(val width: Int, val height: Int)

    private val originalSizes = Collections.synchronizedMap(
        WeakHashMap<ImageView, OriginalSize>(),
    )
    private val iconHolders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>()),
    )
    private val originalHolderWidths = Collections.synchronizedMap(
        WeakHashMap<Any, Int>(),
    )
    private val originalContainerTranslations = Collections.synchronizedMap(
        WeakHashMap<ViewGroup, Float>(),
    )
    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )
    @Volatile private var shownPercent = 100

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        shownPercent = iconSizePercent()
        ResourceDimenHook.register(module, ICON_RADIUS_RESOURCE, ::iconRadiusPx)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            hookIconHolder(module, classLoader)
        }
    }

    private fun iconRadiusPx(resources: Resources): Float? {
        val radiusPercent = ConfigManager.getInt(KEY_ROUND_ICON_RADIUS, 40).coerceIn(0, 100)
        val sizePercent = iconSizePercent()
        if (radiusPercent == 40 && sizePercent == 100) return null
        val iconSizePx = findDimension(resources, ICON_SIZE_RESOURCE)
            ?: (30f * resources.displayMetrics.density)
        return iconSizePx * sizePercent * radiusPercent / 20_000f
    }

    private fun findDimension(
        resources: Resources,
        name: String,
    ): Float? = runCatching {
        val packageNames = sequenceOf(
            "miui.systemui.dynamicisland",
            "com.android.systemui",
            "miui.systemui.plugin",
        )
        val resourceId = packageNames
            .map { packageName -> resources.getIdentifier(name, "dimen", packageName) }
            .firstOrNull { it != 0 }
            ?: return@runCatching null
        resources.getDimension(resourceId)
    }.getOrNull()

    override fun onConfigChanged() {
        val snapshot = synchronized(iconHolders) { iconHolders.toList() }
        snapshot.forEach { holder ->
            iconContainer(holder)?.post { safely(TAG) { applyToHolder(holder) } }
        }
        val percent = iconSizePercent()
        if (percent != shownPercent) {
            shownPercent = percent
            IslandRemeasure.request()
        }
    }

    private fun hookIconHolder(module: XposedModule, classLoader: ClassLoader) {
        try {
            val clazz = classLoader.loadClass(ICON_HOLDER_CLASS)
            if (!hookedClasses.add(clazz)) return

            val bindMethods = clazz.declaredMethods.filter { method ->
                method.name == "bind" && method.parameterCount == 2
            }
            for (method in bindMethods) {
                module.profiledHook("IslandIconHook", method).intercept { chain ->
                    val result = chain.proceed()
                    chain.thisObject?.let { holder ->
                        val firstSeen = iconHolders.add(holder)
                        originalHolderWidths.remove(holder)
                        applyToHolder(holder)
                        if (firstSeen) IslandRemeasure.requestIfShown(iconContainer(holder))
                    }
                    result
                }
            }

            val getWidth = clazz.declaredMethods.firstOrNull { method ->
                method.name == "getWidth" && method.parameterCount == 0
            }
            if (getWidth != null) {
                module.profiledHook("IslandIconHook", getWidth).intercept { chain ->
                    val holder = chain.thisObject ?: return@intercept chain.proceed()
                    val sizePercent = iconSizePercent()
                    if (sizePercent == 100) {
                        if (synchronized(originalHolderWidths) { originalHolderWidths.remove(holder) } != null) {
                            applyToHolder(holder)
                        }
                        return@intercept chain.proceed()
                    }
                    val originalWidth = synchronized(originalHolderWidths) {
                        originalHolderWidths[holder]
                    } ?: run {
                        restoreHolder(holder)
                        val width = chain.proceed() as? Int ?: 0
                        originalHolderWidths[holder] = width
                        applyToHolder(holder)
                        width
                    }
                    (originalWidth * sizePercent / 100f).toInt().coerceAtLeast(0)
                }
            }

            log(module) { "hooked icon holder bind=${bindMethods.size}, width=${getWidth != null}" }
        } catch (_: ClassNotFoundException) {
        } catch (error: Throwable) {
            hookedClasses.remove(runCatching { classLoader.loadClass(ICON_HOLDER_CLASS) }.getOrNull())
            logError(module, "failed to hook $ICON_HOLDER_CLASS: ${error.brief()}")
        }
    }

    private fun applyToHolder(holder: Any) {
        val iconContainer = iconContainer(holder) ?: return
        val sizePercent = iconSizePercent()
        val paddingDp = ConfigManager.getDouble(KEY_ICON_PADDING, 8.0).coerceIn(0.0, 10.0)
        if (sizePercent == 100 && paddingDp == 8.0) {
            val restoredSize = restoreChildren(iconContainer)
            val restoredOffset = restoreIconOffset(iconContainer)
            if (restoredSize || restoredOffset) iconContainer.requestLayout()
            return
        }
        var changed = if (sizePercent == 100) {
            restoreChildren(iconContainer)
        } else {
            applyToChildren(iconContainer, sizePercent)
        }
        if (isSmallIslandIconHolder(holder) || paddingDp == 8.0) {
            changed = restoreIconOffset(iconContainer) || changed
        } else {
            applyIconOffset(iconContainer, paddingDp)
            changed = true
        }
        if (changed) iconContainer.requestLayout()
    }

    private fun restoreHolder(holder: Any) {
        val iconContainer = iconContainer(holder) ?: return
        val restoredSize = restoreChildren(iconContainer)
        val restoredOffset = restoreIconOffset(iconContainer)
        if (restoredSize || restoredOffset) iconContainer.requestLayout()
    }

    private fun applyIconOffset(iconContainer: ViewGroup, paddingDp: Double) {
        val originalTranslation = synchronized(originalContainerTranslations) {
            originalContainerTranslations[iconContainer] ?: iconContainer.translationX.also {
                originalContainerTranslations[iconContainer] = it
            }
        }
        val offsetDp = paddingDp - 8.0
        iconContainer.translationX = originalTranslation +
            (offsetDp * iconContainer.resources.displayMetrics.density).toFloat()
    }

    private fun restoreIconOffset(iconContainer: ViewGroup): Boolean {
        val originalTranslation = synchronized(originalContainerTranslations) {
            originalContainerTranslations.remove(iconContainer)
        } ?: return false
        if (iconContainer.translationX == originalTranslation) return false
        iconContainer.translationX = originalTranslation
        return true
    }

    private fun isSmallIslandIconHolder(holder: Any): Boolean = runCatching {
        holder.javaClass.getMethod("getModule").invoke(holder) == SMALL_ISLAND_ICON_MODULE
    }.getOrDefault(false)

    private fun iconContainer(holder: Any): ViewGroup? = runCatching {
        holder.javaClass.getDeclaredField("iconContainer").apply {
            isAccessible = true
        }.get(holder) as? ViewGroup
    }.getOrNull()

    private fun applyToChildren(parent: ViewGroup, percent: Int): Boolean {
        var changed = false
        for (index in 0 until parent.childCount) {
            when (val child = parent.getChildAt(index)) {
                is ImageView -> if (scaleImageView(child, percent)) changed = true
                is ViewGroup -> if (applyToChildren(child, percent)) changed = true
            }
        }
        return changed
    }

    private fun restoreChildren(parent: ViewGroup): Boolean {
        var changed = false
        for (index in 0 until parent.childCount) {
            when (val child = parent.getChildAt(index)) {
                is ImageView -> if (restoreImageView(child)) changed = true
                is ViewGroup -> if (restoreChildren(child)) changed = true
            }
        }
        return changed
    }

    private fun scaleImageView(imageView: ImageView, percent: Int): Boolean {
        val params = imageView.layoutParams ?: return false
        val width = params.width
        val height = params.height
        if (width <= 0 || height <= 0 || kotlin.math.abs(width - height) > 2) return false

        val original = synchronized(originalSizes) {
            originalSizes[imageView] ?: OriginalSize(width, height).also {
                originalSizes[imageView] = it
            }
        }
        val targetWidth = (original.width * percent / 100f).toInt().coerceAtLeast(1)
        val targetHeight = (original.height * percent / 100f).toInt().coerceAtLeast(1)
        if (params.width == targetWidth && params.height == targetHeight) return false
        params.width = targetWidth
        params.height = targetHeight
        imageView.layoutParams = params
        return true
    }

    private fun restoreImageView(imageView: ImageView): Boolean {
        val original = synchronized(originalSizes) { originalSizes.remove(imageView) } ?: return false
        val params = imageView.layoutParams ?: return false
        if (params.width == original.width && params.height == original.height) return false
        params.width = original.width
        params.height = original.height
        imageView.layoutParams = params
        return true
    }

    private fun iconSizePercent(): Int =
        ConfigManager.getInt(KEY_ICON_SIZE, 100).coerceIn(50, 150)
}
