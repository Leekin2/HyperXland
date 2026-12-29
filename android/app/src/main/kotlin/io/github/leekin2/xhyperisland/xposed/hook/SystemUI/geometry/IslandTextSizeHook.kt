package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
import kotlin.math.abs

/** Applies the configured size after SystemUI binds its island text views. */
object IslandTextSizeHook : BaseHook() {
    private const val TAG = "HyperIsland[IslandTextSize]"
    private const val KEY_TEXT_SCALE = "pref_island_text_scale"
    private const val KEY_TEXT_AREA_HEIGHT = "pref_island_text_area_height"
    private const val DEFAULT_TEXT_SCALE = 100
    private const val FOLLOW_SYSTEM_HEIGHT_DP = 0
    private val TEXT_AREA_HEIGHT_RANGE = 1..100
    private val textAreaHeightResources = arrayOf(
        "island_title_height",
        "island_title_height_pad",
    )

    private class TextViewRecord(
        var systemTextSizePx: Float,
        var lastWrittenTextSizePx: Float? = null,
        var systemHeight: Int? = null,
        var lastWrittenHeight: Int? = null,
    )

    private val holderClassNames = arrayOf(
        "miui.systemui.dynamicisland.module.IslandTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandRightTextViewHolder",
    )
    private val textFieldNames = arrayOf("title", "frontTitle", "content")
    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )
    private val trackedHolders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>()),
    )
    private val textViewRecords = Collections.synchronizedMap(
        WeakHashMap<TextView, TextViewRecord>(),
    )

    @Volatile private var sizes = configuredSizes()

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        sizes = configuredSizes()
        textAreaHeightResources.forEach { resourceName ->
            ResourceDimenHook.registerDpOrSystem(
                module = module,
                resourceName = resourceName,
                preferenceKey = KEY_TEXT_AREA_HEIGHT,
                followSystemValue = FOLLOW_SYSTEM_HEIGHT_DP,
                range = TEXT_AREA_HEIGHT_RANGE,
            )
        }
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            hookHolderClasses(module, classLoader)
        }
    }

    override fun onConfigChanged() {
        val next = configuredSizes()
        val changed = next != sizes
        sizes = next
        val holders = synchronized(trackedHolders) { trackedHolders.toList() }
        holders.forEach(::applyTextSize)
        if (changed) IslandRemeasure.request()
    }

    private fun configuredSizes(): Pair<Int, Int> =
        ConfigManager.getInt(KEY_TEXT_SCALE, DEFAULT_TEXT_SCALE) to
            ConfigManager.getInt(KEY_TEXT_AREA_HEIGHT, FOLLOW_SYSTEM_HEIGHT_DP)

    private fun hookHolderClasses(module: XposedModule, classLoader: ClassLoader) {
        for (className in holderClassNames) {
            try {
                val clazz = classLoader.loadClass(className)
                if (!hookedClasses.add(clazz)) continue
                clazz.declaredMethods
                    .filter { it.name in setOf("bind", "updatePartial") }
                    .forEach { method ->
                        module.profiledHook("IslandTextSizeHook", method).intercept { chain ->
                            val result = chain.proceed()
                            chain.thisObject?.let { holder ->
                                val firstSeen = trackedHolders.add(holder)
                                applyTextSize(holder)
                                if (firstSeen) IslandRemeasure.requestIfShown(titleOf(holder))
                            }
                            result
                        }
                    }
                log(module) { "hooked island text size on $className" }
            } catch (_: ClassNotFoundException) {
            } catch (e: Throwable) {
                logError(module, "failed to hook $className: ${e.brief()}")
            }
        }
    }

    private fun applyTextSize(holder: Any) {
        val scalePercent = ConfigManager.getInt(KEY_TEXT_SCALE, DEFAULT_TEXT_SCALE).coerceIn(10, 200)
        val configuredHeightDp = ConfigManager.getInt(KEY_TEXT_AREA_HEIGHT, FOLLOW_SYSTEM_HEIGHT_DP)
        val isDefault = scalePercent == DEFAULT_TEXT_SCALE && configuredHeightDp == FOLLOW_SYSTEM_HEIGHT_DP

        textFieldNames.forEach { fieldName ->
            val textView = textOf(holder, fieldName) ?: return@forEach

            if (isDefault && synchronized(textViewRecords) { textViewRecords[textView] } == null) {
                return@forEach
            }

            // SystemUI measures the island right after binding, so a later change would cut the text.
            if (Looper.myLooper() == Looper.getMainLooper()) {
                applyToView(textView, fieldName)
            } else {
                textView.post { safely(TAG) { applyToView(textView, fieldName) } }
            }
        }
    }

    private fun titleOf(holder: Any): TextView? = textOf(holder, "title")

    private fun textOf(holder: Any, fieldName: String): TextView? = runCatching {
        holder.javaClass.getDeclaredField(fieldName).apply { isAccessible = true }.get(holder) as? TextView
    }.getOrNull()

    private fun applyToView(textView: TextView, fieldName: String) {
        val scalePercent = ConfigManager.getInt(KEY_TEXT_SCALE, DEFAULT_TEXT_SCALE).coerceIn(10, 200)
        val configuredHeightDp = ConfigManager.getInt(KEY_TEXT_AREA_HEIGHT, FOLLOW_SYSTEM_HEIGHT_DP)
        val currentSizePx = textView.textSize
        val record = synchronized(textViewRecords) {
            val existing = textViewRecords[textView]
            if (existing == null) {
                if (scalePercent == DEFAULT_TEXT_SCALE && configuredHeightDp == FOLLOW_SYSTEM_HEIGHT_DP) {
                    return
                }
                TextViewRecord(systemTextSizePx = currentSizePx).also { textViewRecords[textView] = it }
            } else {
                val lastWritten = existing.lastWrittenTextSizePx
                if (lastWritten == null || abs(currentSizePx - lastWritten) >= 0.5f) {
                    // System updated the text size after bind; treat it as the new baseline.
                    existing.systemTextSizePx = currentSizePx
                    existing.lastWrittenTextSizePx = null
                }
                existing
            }
        }

        var layoutChanged = false

        if (fieldName == "title") {
            textView.layoutParams?.let { params ->
                if (record.lastWrittenHeight == null || params.height != record.lastWrittenHeight) {
                    record.systemHeight = params.height
                }
                val systemHeight = record.systemHeight ?: params.height
                val targetHeight = when {
                    configuredHeightDp != FOLLOW_SYSTEM_HEIGHT_DP -> resolveTextAreaHeight(textView, configuredHeightDp)
                    // Larger letters do not fit the system's fixed height and would sit too low.
                    scalePercent > DEFAULT_TEXT_SCALE && systemHeight > 0 ->
                        (systemHeight * scalePercent / 100).coerceAtMost(
                            pluginDimen(textView, "island_height")?.coerceAtLeast(systemHeight) ?: systemHeight,
                        )
                    else -> systemHeight
                }
                if (params.height != targetHeight) {
                    params.height = targetHeight
                    textView.layoutParams = params
                    layoutChanged = true
                }
                record.lastWrittenHeight = targetHeight.takeIf { it != systemHeight }
            }
        }

        if (scalePercent == DEFAULT_TEXT_SCALE) {
            val lastWritten = record.lastWrittenTextSizePx
            if (lastWritten != null) {
                if (abs(textView.textSize - record.systemTextSizePx) >= 0.5f) {
                    textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, record.systemTextSizePx)
                    layoutChanged = true
                }
                record.lastWrittenTextSizePx = null
            }
        } else {
            val targetPx = record.systemTextSizePx * (scalePercent / 100f)
            if (abs(textView.textSize - targetPx) >= 0.5f) {
                textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, targetPx)
                layoutChanged = true
            }
            record.lastWrittenTextSizePx = textView.textSize
        }

        if (record.lastWrittenTextSizePx == null && record.lastWrittenHeight == null &&
            scalePercent == DEFAULT_TEXT_SCALE && configuredHeightDp == FOLLOW_SYSTEM_HEIGHT_DP
        ) {
            synchronized(textViewRecords) { textViewRecords.remove(textView) }
        }

        if (layoutChanged) textView.requestLayout()
    }

    private fun pluginDimen(view: View, name: String): Int? {
        val resources = view.resources
        val id = resources.getIdentifier(name, "dimen", "miui.systemui.plugin").takeIf { it != 0 }
            ?: resources.getIdentifier(name, "dimen", "com.android.systemui")
        return if (id == 0) null else resources.getDimensionPixelSize(id)
    }

    private fun resolveTextAreaHeight(textView: TextView, configuredDp: Int): Int {
        val resources = textView.resources
        val resourceName = if (resources.configuration.smallestScreenWidthDp >= 600) {
            "island_title_height_pad"
        } else {
            "island_title_height"
        }
        pluginDimen(textView, resourceName)?.let { return it }

        val fallbackDp = configuredDp.takeIf { it != FOLLOW_SYSTEM_HEIGHT_DP }
            ?.coerceIn(TEXT_AREA_HEIGHT_RANGE)
            ?: return textView.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            fallbackDp.toFloat(),
            resources.displayMetrics,
        ).toInt()
    }
}
