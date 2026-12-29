package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.SystemUiReflection.findMethod
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.SystemUiReflection.findField
import android.graphics.drawable.Drawable
import android.view.View
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

internal class IslandStockDrawables {
    fun forget(view: View) {
        suppressedSystemDrawables.remove(view)
        replacedSystemDrawables.remove(view)
    }

    private data class SuppressedDrawable(
        val drawable: Drawable,
        val meta: SuppressedDrawableMeta,
    )

    private val suppressedSystemDrawables = Collections.synchronizedMap(
        WeakHashMap<View, SuppressedDrawable>()
    )
    private val replacedSystemDrawables = Collections.synchronizedMap(
        WeakHashMap<View, ReplacedDrawable>()
    )

    private data class ReplacedDrawable(val stock: Drawable?, val custom: WeakReference<Drawable>)

    fun rememberSuppressedSystemDrawable(
        backgroundView: View,
        drawable: Drawable,
        meta: SuppressedDrawableMeta,
    ) {
        suppressedSystemDrawables[backgroundView] = SuppressedDrawable(drawable, meta)
    }

    fun peekSuppressedSystemDrawable(
        backgroundView: View,
        expected: SuppressedDrawableMeta,
    ): Drawable? {
        val entry = suppressedSystemDrawables[backgroundView] ?: return null
        return if (IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(entry.meta, expected)) {
            entry.drawable
        } else {
            null
        }
    }

    fun rememberReplacedDrawable(backgroundView: View, stock: Drawable?, custom: Drawable) {
        val previous = replacedSystemDrawables[backgroundView]
        val original = if (previous != null && previous.custom.get() === stock) previous.stock else stock
        replacedSystemDrawables[backgroundView] = ReplacedDrawable(original, WeakReference(custom))
    }

    fun restoreMediaOuterDrawable(backgroundView: View, expected: SuppressedDrawableMeta? = null) {
        if (expected != null) {
            restoreSuppressedSystemDrawable(backgroundView, expected)
        } else {
            suppressedSystemDrawables.remove(backgroundView)
        }
        restoreReplacedDrawable(backgroundView)
    }

    fun restoreReplacedDrawable(backgroundView: View) {
        val replacement = replacedSystemDrawables.remove(backgroundView) ?: return
        val field = findField(backgroundView.javaClass, "drawable") ?: return
        val custom = replacement.custom.get() ?: return
        runCatching {
            if (field.get(backgroundView) === custom) {
                field.set(backgroundView, replacement.stock)
                backgroundView.invalidate()
            }
        }
    }

    /**
     * Restores the suppressed stock drawable only if it belongs to the exact same island state,
     * notification, and theme context. Stale entries from another state/theme/notification are
     * discarded instead of applied.
     */
    fun restoreSuppressedSystemDrawable(
        backgroundView: View,
        expected: SuppressedDrawableMeta,
    ): Boolean {
        val entry = suppressedSystemDrawables.remove(backgroundView) ?: return false
        if (!IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(entry.meta, expected)) {
            return false
        }
        val field = findField(backgroundView.javaClass, "drawable") ?: return false
        val restored = runCatching {
            field.set(backgroundView, entry.drawable)
            true
        }.getOrDefault(false)
        if (!restored) return false
        runCatching {
            val alphaField = findField(backgroundView.javaClass, "backgroundAlpha")
            if (alphaField != null && alphaField.getFloat(backgroundView) <= 0f) {
                alphaField.setFloat(backgroundView, 1f)
            }
        }
        runCatching {
            findMethod(backgroundView.javaClass, "scheduleUpdate")?.invoke(backgroundView)
        }
        backgroundView.invalidate()
        return true
    }

    fun setWeakCallback(drawable: Drawable, view: View) {
        drawable.callback = WeakDrawableCallback(view)
    }

    private class WeakDrawableCallback(view: View) : Drawable.Callback {
        private val view = WeakReference(view)

        override fun invalidateDrawable(who: Drawable) {
            view.get()?.invalidateDrawable(who)
        }

        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
            view.get()?.scheduleDrawable(who, what, `when`)
        }

        override fun unscheduleDrawable(who: Drawable, what: Runnable) {
            view.get()?.unscheduleDrawable(who, what)
        }
    }
}
