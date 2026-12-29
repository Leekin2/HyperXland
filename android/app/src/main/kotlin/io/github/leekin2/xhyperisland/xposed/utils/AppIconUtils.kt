package io.github.leekin2.xhyperisland.xposed.utils

import io.github.leekin2.xhyperisland.data.AppLanguages
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * 在 Xposed 进程（如 SystemUI）中，[Context] 属于宿主进程，不包含本模块的资源。
 * 此函数通过 [Context.createPackageContext] 创建一个包含模块资源的上下文，
 * 使 [Context.getString] 能正确按设备语言加载模块的字符串资源。
 * 在普通 App 进程中 context 已经是模块自身，无需特殊处理，异常时直接返回 this。
 */
internal fun Context.moduleContext(): Context = try {
    if (packageName == MODULE_PACKAGE) {
        this
    } else {
        createPackageContext(MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY).inChosenLanguage()
    }
} catch (_: Exception) {
    this
}

/**
 * Only our own texts change language; the host app keeps its own. Without a choice Android picks the
 * first of the phone's languages we have, and English when there is none.
 */
private fun Context.inChosenLanguage(): Context {
    val language = chosenLanguage() ?: return this
    return createConfigurationContext(Configuration().apply { setLocale(language) })
}

private fun chosenLanguage(): Locale? =
    AppLanguages.match(ConfigManager.getString(AppLanguages.PREF_KEY))?.let { Locale.forLanguageTag(it.tag) }

/** The language of our own texts, for words Android itself supplies, such as units of time. */
internal fun textLocale(): Locale = chosenLanguage() ?: Locale.getDefault()

private const val MODULE_PACKAGE = "io.github.leekin2.xhyperisland"
internal const val MAX_ISLAND_ICON_PX = 192

private data class RoundedIconCacheEntry(
    val radiusPercent: Int,
    val icon: WeakReference<Icon>,
)

private val roundedIconCache = WeakHashMap<Icon, RoundedIconCacheEntry>()
private val roundedIconOutputs = WeakHashMap<Icon, Boolean>()
private val boundedIconCache = WeakHashMap<Icon, WeakReference<Icon>>()
private val boundedIconOutputs = WeakHashMap<Icon, Boolean>()
private val roundedIconLock = Any()

/**
 * Caps any bitmap-backed [Icon] going into an island notification bundle to [MAX_ISLAND_ICON_PX]
 * on its longest edge so large avatars cannot blow up Binder transactions. Icons that are already
 * within the limit or not bitmap-backed are returned unchanged without redrawing.
 */
fun Icon.boundedForIsland(context: Context): Icon {
    synchronized(roundedIconLock) {
        if (boundedIconOutputs.containsKey(this) || roundedIconOutputs.containsKey(this)) return this
        boundedIconCache[this]?.get()?.let { return it }

        val iconType = runCatching { type }.getOrDefault(-1)
        if (iconType != Icon.TYPE_BITMAP && iconType != Icon.TYPE_ADAPTIVE_BITMAP) {
            boundedIconOutputs[this] = true
            return this
        }

        return runCatching {
            val drawable = loadDrawable(context) ?: return this
            val srcBitmap = (drawable as? BitmapDrawable)?.bitmap
            val width = srcBitmap?.width ?: drawable.intrinsicWidth
            val height = srcBitmap?.height ?: drawable.intrinsicHeight
            if (width <= 0 || height <= 0 || (width <= MAX_ISLAND_ICON_PX && height <= MAX_ISLAND_ICON_PX)) {
                boundedIconOutputs[this] = true
                return this
            }

            val scale = MAX_ISLAND_ICON_PX.toFloat() / maxOf(width, height).toFloat()
            val targetW = (width * scale).roundToInt().coerceIn(1, MAX_ISLAND_ICON_PX)
            val targetH = (height * scale).roundToInt().coerceIn(1, MAX_ISLAND_ICON_PX)
            val scaled = if (srcBitmap != null && !srcBitmap.isRecycled) {
                Bitmap.createScaledBitmap(srcBitmap, targetW, targetH, true)
            } else {
                Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { bmp ->
                    drawable.setBounds(0, 0, targetW, targetH)
                    drawable.draw(Canvas(bmp))
                }
            }
            Icon.createWithBitmap(scaled).also { bounded ->
                boundedIconCache[this] = WeakReference(bounded)
                boundedIconOutputs[bounded] = true
            }
        }.getOrElse { this }
    }
}

/** Applies the configured notification icon corner radius once per source icon, always bounded to 192 px. */
fun Icon.toRounded(context: Context): Icon {
    if (!ConfigManager.getBoolean("pref_round_icon", FeatureDefaults.ROUND_ICON)) {
        return boundedForIsland(context)
    }
    val radiusPercent = ConfigManager.getInt("pref_round_icon_radius", 40).coerceIn(0, 100)
    if (radiusPercent == 0) return boundedForIsland(context)

    synchronized(roundedIconLock) {
        if (roundedIconOutputs.containsKey(this)) return this
        roundedIconCache[this]?.takeIf { it.radiusPercent == radiusPercent }?.icon?.get()?.let {
            return it
        }

        return runCatching {
            val drawable = loadDrawable(context) ?: return boundedForIsland(context)
            val size = MAX_ISLAND_ICON_PX
            val src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            try {
                drawable.setBounds(0, 0, size, size)
                drawable.draw(Canvas(src))

                val dst = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(dst)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                val radius = size * radiusPercent / 200f
                canvas.drawRoundRect(
                    RectF(0f, 0f, size.toFloat(), size.toFloat()),
                    radius,
                    radius,
                    paint,
                )
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                canvas.drawBitmap(src, 0f, 0f, paint)

                Icon.createWithBitmap(dst).also { rounded ->
                    roundedIconCache[this] = RoundedIconCacheEntry(
                        radiusPercent,
                        WeakReference(rounded),
                    )
                    roundedIconOutputs[rounded] = true
                    boundedIconOutputs[rounded] = true
                }
            } finally {
                src.recycle()
            }
        }.getOrElse { boundedForIsland(context) }
    }
}
