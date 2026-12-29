package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import io.github.leekin2.xhyperisland.xposed.hook.TextColorPolicy
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/** Turns white symbols black while they lie on a light page, and gives them their own colors back afterwards. */
internal object WhiteIconTint {
    private const val WHITE_THRESHOLD = 245
    private const val MIN_VISIBLE_PIXELS = 8
    private const val MIN_WHITE_RATIO = 0.98f
    private const val ICON_SAMPLE_SIZE = 64

    /** The symbol a view showed when we painted it, and the filter it had before. */
    private class Painted(val symbol: WeakReference<Drawable>, val filter: ColorFilter?)

    /** A bitmap can be drawn on again; its generation tells. */
    private class Sample(val generation: Int, val white: Boolean)

    private val painted = Collections.synchronizedMap(WeakHashMap<ImageView, Painted>())
    private val whiteResults = Collections.synchronizedMap(WeakHashMap<Drawable.ConstantState, Boolean>())
    private val whiteBitmaps = Collections.synchronizedMap(WeakHashMap<Bitmap, Sample>())
    private val blackFilter = PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN)

    fun apply(imageView: ImageView, dark: Boolean) {
        val symbol = imageView.drawable
        if (!dark || symbol == null) {
            restore(imageView)
            return
        }
        if (imageView.colorFilter === blackFilter && painted[imageView]?.symbol?.get() === symbol) return
        // A reused view may show another symbol by now, or its app has colored it anew.
        restore(imageView)
        if (isColored(imageView) || !isNearWhite(symbol)) return
        painted[imageView] = Painted(WeakReference(symbol), imageView.colorFilter)
        imageView.colorFilter = blackFilter
    }

    fun restore(imageView: ImageView) {
        val before = painted.remove(imageView)
        if (imageView.colorFilter === blackFilter) imageView.colorFilter = before?.filter
    }

    /** A white shape that its app shows in a color of its own, such as a green tick. */
    private fun isColored(imageView: ImageView): Boolean {
        val shown = imageView.colorFilter?.let(::onWhite)
            ?: imageView.imageTintList?.getColorForState(imageView.drawableState, Color.WHITE)
            ?: return false
        return !TextColorPolicy.isNearGray(shown)
    }

    private fun onWhite(filter: ColorFilter): Int {
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        Canvas(pixel).drawPaint(Paint().apply {
            color = Color.WHITE
            colorFilter = filter
        })
        return pixel.getPixel(0, 0).also { pixel.recycle() }
    }

    fun describe(source: Drawable): String =
        source.constantState?.let { whiteResults[it] }?.let { if (it) "nearWhite" else "colored" } ?: "uncached"

    private fun isNearWhite(source: Drawable): Boolean {
        // BitmapDrawable is the common notification-icon path. Inspect its pixels directly;
        // never change bounds or draw it into an off-screen Canvas.
        if (source is BitmapDrawable) return source.bitmap?.let(::isNearWhite) ?: false
        // Animated/vector drawables are deliberately left alone unless SystemUI exposes a
        // stable ConstantState clone. Sampling the live instance can disturb its animation
        // bounds and cause the icon to render at the top-left after a tint update.
        val sourceState = source.constantState
        if (source is Animatable && sourceState == null) return false
        if (sourceState != null) whiteResults[sourceState]?.let { return it }

        val drawable = sourceState?.newDrawable()?.mutate() ?: source
        val bitmap = runCatching {
            Bitmap.createBitmap(ICON_SAMPLE_SIZE, ICON_SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
        }.getOrNull() ?: return false
        val oldBounds = drawable.copyBounds()
        val result = try {
            drawable.setBounds(0, 0, ICON_SAMPLE_SIZE, ICON_SAMPLE_SIZE)
            drawable.draw(Canvas(bitmap))
            sample(bitmap)
        } catch (_: Throwable) {
            false
        } finally {
            drawable.bounds = oldBounds
            bitmap.recycle()
        }
        if (sourceState != null) whiteResults[sourceState] = result
        return result
    }

    private fun isNearWhite(bitmap: Bitmap): Boolean {
        if (bitmap.isRecycled) return false
        val generation = bitmap.generationId
        whiteBitmaps[bitmap]?.takeIf { it.generation == generation }?.let { return it.white }
        return sample(bitmap).also { whiteBitmaps[bitmap] = Sample(generation, it) }
    }

    private fun sample(bitmap: Bitmap): Boolean {
        if (bitmap.config == Bitmap.Config.HARDWARE) {
            // Its pixels can only be read from a copy.
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return false
            return try { sample(copy) } finally { copy.recycle() }
        }
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return false
        val stepX = (width / ICON_SAMPLE_SIZE).coerceAtLeast(1)
        val stepY = (height / ICON_SAMPLE_SIZE).coerceAtLeast(1)
        var visible = 0
        var white = 0
        for (y in 0 until height step stepY) {
            for (x in 0 until width step stepX) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) < 24) continue
                visible++
                if (Color.red(pixel) >= WHITE_THRESHOLD &&
                    Color.green(pixel) >= WHITE_THRESHOLD &&
                    Color.blue(pixel) >= WHITE_THRESHOLD
                ) {
                    white++
                }
            }
        }
        return visible >= MIN_VISIBLE_PIXELS && white.toFloat() / visible >= MIN_WHITE_RATIO
    }
}
