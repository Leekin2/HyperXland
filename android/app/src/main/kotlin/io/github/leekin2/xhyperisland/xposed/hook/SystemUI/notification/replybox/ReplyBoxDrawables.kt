// Based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.shapes.PathShape
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.utils.safely
import java.lang.reflect.Method

/** Pure drawables, surfaces, RTL-safe geometry, and blur helpers for Xiaomi reply boxes. */
internal object ReplyBoxDrawables {
    private const val TAG = "HyperIsland[ReplyBox]"

    private val OVAL_OUTLINE = object : ViewOutlineProvider() {
        override fun getOutline(v: View, outline: Outline) {
            safely(TAG) {
                outline.setOval(0, 0, v.width, v.height)
            }
        }
    }

    @Volatile private var blurResolved = false
    @Volatile private var blurBgMode: Method? = null
    @Volatile private var blurBgRadius: Method? = null
    @Volatile private var blurViewMode: Method? = null

    fun isNight(context: Context?): Boolean {
        val cfg = context?.resources?.configuration ?: return false
        return (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun lightInk(color: Int): Boolean =
        Color.luminance(color or 0xFF000000.toInt()) > 0.5f

    fun lightInk(view: View, fallback: Boolean): Boolean {
        val title = findTitle(view)
        return if (title is TextView) lightInk(title.currentTextColor) else fallback
    }

    fun findTitle(from: View): View? {
        var v: View? = from
        for (i in 0 until 8) {
            val current = v ?: break
            val title = current.findViewById<View>(android.R.id.title)
            if (title != null) return title
            v = current.parent as? View
        }
        return null
    }

    /** Fill behind light or dark text, keeping lock-screen white text readable on light cards. */
    fun surface(context: Context?, lightInk: Boolean, onDark: Int, onLight: Int, darkInk: Int): Int {
        if (!lightInk) return darkInk
        return if (isNight(context)) onDark else onLight
    }

    fun reshapeBox(background: Any?, context: Context, light: Boolean) {
        val gd = background as? GradientDrawable ?: return
        val box = gd.mutate() as? GradientDrawable ?: return
        val dp = context.resources.displayMetrics.density
        box.cornerRadius = 100f * dp
        box.setColor(surface(context, light, 0x1AFFFFFF, 0x26000000, 0x0F000000))
        box.setStroke(
            Math.round(2f * dp),
            surface(context, light, 0x40FFFFFF, 0x66FFFFFF, 0x29000000),
        )
    }

    /** Material paper-plane icon (22dp) that mirrors horizontally in RTL layouts. */
    fun planeIcon(context: Context): Drawable {
        val dp = context.resources.displayMetrics.density
        val size = maxOf(1, Math.round(22f * dp))
        val plane = Path().apply {
            moveTo(2.01f, 21f)
            lineTo(23f, 12f)
            lineTo(2.01f, 3f)
            lineTo(2f, 10f)
            lineTo(17f, 12f)
            lineTo(2f, 14f)
            close()
            offset(-0.5f, 0f)
        }
        return RtlMirrorShapeDrawable(PathShape(plane, 24f, 24f)).apply {
            intrinsicWidth = size
            intrinsicHeight = size
            paint.color = 0xFFFFFFFF.toInt()
            isAutoMirrored = true
        }
    }

    fun sendBackground(context: Context, light: Boolean): StateListDrawable {
        val size = maxOf(1, Math.round(40f * context.resources.displayMetrics.density))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_enabled), circle(ReplyBoxTags.SEND_BLUE, size))
            addState(
                IntArray(0),
                circle(surface(context, light, 0x1FFFFFFF, 0x33000000, 0x14000000), size),
            )
        }
    }

    fun circle(color: Int, size: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setSize(size, size)
    }

    /** Ensures TalkBack announces the send button even if the inflated layout omitted a label. */
    fun ensureSendAccessibilityLabel(send: View, context: Context) {
        if (!send.contentDescription.isNullOrBlank()) return
        val res = context.resources
        val pkg = context.packageName
        val label = listOf("remote_input_send_description", "send_button", "remote_input_send")
            .firstNotNullOfOrNull { name ->
                val id = res.getIdentifier(name, "string", pkg)
                if (id != 0) runCatching { res.getString(id) }.getOrNull()?.takeIf(String::isNotBlank) else null
            }
            ?: runCatching { context.getString(android.R.string.ok) }.getOrNull()
        if (!label.isNullOrBlank()) send.contentDescription = label
    }

    fun padReplyBox(box: View) {
        if (box.getTag(ReplyBoxTags.TAG_REPLY_GAP) != null) return
        box.setTag(ReplyBoxTags.TAG_REPLY_GAP, java.lang.Boolean.TRUE)
        val gap = Math.round(10f * box.resources.displayMetrics.density)
        box.setPaddingRelative(box.paddingStart, box.paddingTop, box.paddingEnd, box.paddingBottom + gap)
    }

    /** Aligns box and send button on one line and matches the circle diameter to box height. */
    fun matchSendToBox(content: View, send: View, progress: View?, isEnabled: () -> Boolean) {
        val boxParams = content.layoutParams
        if (boxParams is LinearLayout.LayoutParams) {
            boxParams.gravity = Gravity.CENTER_VERTICAL
            content.layoutParams = boxParams
        }
        if (java.lang.Boolean.TRUE == content.getTag(ReplyBoxTags.TAG_MATCH_LISTENER)) return
        content.setTag(ReplyBoxTags.TAG_MATCH_LISTENER, java.lang.Boolean.TRUE)
        val resize = Runnable {
            safely(TAG) {
                if (!isEnabled()) return@safely
                val size = content.height
                if (size <= 0 || send.visibility != View.VISIBLE) return@safely
                val targetKey = ReplyBoxTags.sizeKey(size, size)
                if (targetKey != send.getTag(ReplyBoxTags.TAG_APPLIED_SIZE) &&
                    (send.width != size || send.height != size)
                ) {
                    square(send, size)
                } else {
                    send.setTag(ReplyBoxTags.TAG_APPLIED_SIZE, targetKey)
                }
                if (progress != null && targetKey != progress.getTag(ReplyBoxTags.TAG_APPLIED_SIZE)) {
                    val inset = Math.round(size * 0.27f)
                    progress.setPadding(inset, inset, inset, inset)
                    square(progress, size)
                }
            }
        }
        content.addOnLayoutChangeListener { v, _, t, _, b, _, ot, _, ob ->
            safely(TAG) {
                if (!isEnabled()) return@safely
                val size = b - t
                if (size <= 0 || send.visibility != View.VISIBLE) return@safely
                val targetKey = ReplyBoxTags.sizeKey(size, size)
                if (targetKey == send.getTag(ReplyBoxTags.TAG_APPLIED_SIZE)) return@safely
                if (size == ob - ot && send.width == size && send.height == size) return@safely
                v.removeCallbacks(resize)
                v.post(resize)
            }
        }
        content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                safely(TAG) { v.removeCallbacks(resize) }
            }
        })
    }

    private fun square(view: View, size: Int) {
        if (size <= 0) return
        val key = ReplyBoxTags.sizeKey(size, size)
        if (key == view.getTag(ReplyBoxTags.TAG_APPLIED_SIZE)) return
        val lp = view.layoutParams ?: return
        view.setTag(ReplyBoxTags.TAG_APPLIED_SIZE, key)
        var changed = lp.width != size || lp.height != size
        lp.width = size
        lp.height = size
        if (lp is FrameLayout.LayoutParams && lp.gravity != Gravity.CENTER) {
            lp.gravity = Gravity.CENTER
            changed = true
        }
        if (view.minimumWidth != size) view.minimumWidth = size
        if (view.minimumHeight != size) view.minimumHeight = size
        if (changed) view.layoutParams = lp
        val frame = view.parent as? View ?: return
        val flp = frame.layoutParams
        if (flp != null && flp.height != ViewGroup.LayoutParams.WRAP_CONTENT && flp.height in 0 until size) {
            flp.height = size
            frame.layoutParams = flp
        }
    }

    /** HyperOS background blur clipped to a circle; skipped silently on ROMs without it. */
    fun frost(view: View, context: Context) {
        view.outlineProvider = OVAL_OUTLINE
        view.clipToOutline = true
        if (!blurResolved) {
            try {
                blurBgMode = View::class.java.getMethod("setMiBackgroundBlurMode", Int::class.javaPrimitiveType)
                blurBgRadius = View::class.java.getMethod("setMiBackgroundBlurRadius", Int::class.javaPrimitiveType)
                blurViewMode = View::class.java.getMethod("setMiViewBlurMode", Int::class.javaPrimitiveType)
            } catch (_: Throwable) {
                blurBgMode = null
                blurBgRadius = null
                blurViewMode = null
            }
            blurResolved = true
        }
        val bgMode = blurBgMode ?: return
        val bgRadius = blurBgRadius ?: return
        val viewMode = blurViewMode ?: return
        runCatching {
            val radius = Math.round(20f * context.resources.displayMetrics.density)
            bgMode.invoke(view, 1)
            bgRadius.invoke(view, radius)
            viewMode.invoke(view, 1)
        }
    }

    /** Standard ShapeDrawable ignores autoMirrored; flip horizontally when layout direction is RTL. */
    private class RtlMirrorShapeDrawable(shape: PathShape) : ShapeDrawable(shape) {
        override fun draw(canvas: Canvas) {
            safely(TAG) {
                if (layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                    val save = canvas.save()
                    try {
                        canvas.scale(-1f, 1f, bounds.exactCenterX(), bounds.exactCenterY())
                        super.draw(canvas)
                    } finally {
                        canvas.restoreToCount(save)
                    }
                } else {
                    super.draw(canvas)
                }
            }
        }
    }
}
