package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.message.ButtonChipLayout
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.WeakMemberCache
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Keeps island card button labels (`ModuleTextButton4ViewHolder`) at a readable 12-13 sp size by
 * lifting HyperOS's 120 dp `maxWidth` cap, reducing padding/gap first, allocating width
 * proportionally to label length, and allowing 2 lines with end ellipsis only when still needed.
 *
 * Scoped strictly to notifications owned by xHyperIsland so foreign focus cards are untouched;
 * when a recycled holder ceases to be owned by xHyperIsland, listeners, tags, and original plugin
 * view values are restored cleanly.
 */
object CardButtonLayoutHook : BaseHook() {
    private const val TAG = "HyperIsland[CardButtons]"
    private const val OWNER = "CardButtonLayoutHook"
    private const val HOLDER_CLASS = "miui.systemui.notification.focus.moduleV3.ModuleTextButton4ViewHolder"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val EXTRA_SOURCE_PKG = "hyperisland_source_pkg"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"

    private const val TAG_LAYOUT_WATCH = 0x7f0f_6a01
    private const val TAG_APPLIED_SIG = 0x7f0f_6a02
    private const val TAG_BASE_TEXT_SIZE = 0x7f0f_6a03
    private const val TAG_LAYOUT_LISTENER = 0x7f0f_6a04
    private const val TAG_ORIG_STATE = 0x7f0f_6a05

    private data class OriginalButtonState(
        val tvTextSizePx: Float,
        val tvMaxWidth: Int,
        val tvMinWidth: Int,
        val tvMaxLines: Int,
        val tvGravity: Int,
        val tvEllipsize: TextUtils.TruncateAt?,
        val tvLpWidth: Int,
        val tvMarginStart: Int,
        val tvMarginEnd: Int,
        val tvTopMargin: Int,
        val tvBottomMargin: Int,
        val btnLpWidth: Int,
        val btnLpHeight: Int,
        val btnWeight: Float,
        val btnMarginStart: Int,
        val btnMarginEnd: Int,
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )

    private val fieldCache = WeakMemberCache<Field> { clazz, name ->
        var current: Class<*>? = clazz
        while (current != null) {
            val found = runCatching { current.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            if (found != null) return@WeakMemberCache found
            current = current.superclass
        }
        null
    }

    override fun getTag(): String = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookLoader(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { loader ->
            hookLoader(module, loader)
        }
    }

    private fun hookLoader(module: XposedModule, loader: ClassLoader) {
        val holderClass = try {
            Class.forName(HOLDER_CLASS, false, loader)
        } catch (_: ClassNotFoundException) {
            return
        } catch (t: Throwable) {
            logWarn(module, "cannot inspect $HOLDER_CLASS: ${t.brief()}")
            return
        }
        synchronized(hookedClasses) {
            if (!hookedClasses.add(holderClass)) return
        }
        try {
            val bindMethod = holderClass.declaredMethods.firstOrNull { method ->
                method.name == "bind" &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[1] == StatusBarNotification::class.java
            }
            if (bindMethod == null) {
                logWarn(module, "$HOLDER_CLASS.bind not found on this ROM")
                return
            }
            module.profiledHook(OWNER, bindMethod).intercept { chain ->
                val holder = chain.thisObject
                val sbn = chain.args.getOrNull(1) as? StatusBarNotification
                val owned = sbn != null && safelyOr(TAG, false) { isOwned(sbn) }
                if (holder != null && !owned) {
                    safely(TAG) { detachHolder(holder) }
                }
                val result = chain.proceed()
                if (holder != null && owned) {
                    safely(TAG) { adjustHolder(holder) }
                }
                result
            }
            log(module) { "hooked $HOLDER_CLASS.bind" }
        } catch (t: Throwable) {
            synchronized(hookedClasses) { hookedClasses.remove(holderClass) }
            logError(module, "hook failed: ${t.brief()}")
        }
    }

    private fun isOwned(sbn: StatusBarNotification): Boolean {
        val extras = sbn.notification?.extras ?: return false
        return extras.getString(EXTRA_OWNER) == OWNER_MARKER ||
            !extras.getString(EXTRA_SOURCE_PKG).isNullOrBlank()
    }

    private fun adjustHolder(holder: Any) {
        val clazz = holder.javaClass
        val container = readField(clazz, holder, "container") as? LinearLayout ?: return
        val pairs = ArrayList<Pair<View, TextView>>(3)
        for (idx in 1..3) {
            val btn = readField(clazz, holder, "action$idx") as? View ?: continue
            if (btn.visibility != View.VISIBLE) continue
            val titleView = readField(clazz, holder, "action${idx}TitleView") as? TextView ?: continue
            pairs += btn to titleView
        }
        if (pairs.isEmpty()) return
        installLayoutWatch(container, pairs)
        applyCardButtonLayout(container, pairs)
    }

    private fun detachHolder(holder: Any) {
        val clazz = holder.javaClass
        val container = readField(clazz, holder, "container") as? LinearLayout ?: return
        val listener = container.getTag(TAG_LAYOUT_LISTENER) as? View.OnLayoutChangeListener
        if (listener != null) {
            container.removeOnLayoutChangeListener(listener)
            container.setTag(TAG_LAYOUT_LISTENER, null)
        }
        val hadWatch = container.getTag(TAG_LAYOUT_WATCH) != null || container.getTag(TAG_APPLIED_SIG) != null
        container.setTag(TAG_LAYOUT_WATCH, null)
        container.setTag(TAG_APPLIED_SIG, null)
        if (!hadWatch) return
        for (idx in 1..3) {
            val btn = readField(clazz, holder, "action$idx") as? View ?: continue
            val tv = readField(clazz, holder, "action${idx}TitleView") as? TextView ?: continue
            restoreOriginalState(btn, tv)
        }
    }

    private fun captureOriginalStateIfNeeded(btn: View, tv: TextView) {
        if (tv.getTag(TAG_ORIG_STATE) != null) return
        val tvLp = tv.layoutParams as? ViewGroup.MarginLayoutParams
        val btnLp = btn.layoutParams as? LinearLayout.LayoutParams
        tv.setTag(
            TAG_ORIG_STATE,
            OriginalButtonState(
                tvTextSizePx = tv.textSize,
                tvMaxWidth = tv.maxWidth,
                tvMinWidth = tv.minWidth,
                tvMaxLines = tv.maxLines,
                tvGravity = tv.gravity,
                tvEllipsize = tv.ellipsize,
                tvLpWidth = tvLp?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT,
                tvMarginStart = tvLp?.marginStart ?: 0,
                tvMarginEnd = tvLp?.marginEnd ?: 0,
                tvTopMargin = tvLp?.topMargin ?: 0,
                tvBottomMargin = tvLp?.bottomMargin ?: 0,
                btnLpWidth = btnLp?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT,
                btnLpHeight = btnLp?.height ?: ViewGroup.LayoutParams.MATCH_PARENT,
                btnWeight = btnLp?.weight ?: 0f,
                btnMarginStart = btnLp?.marginStart ?: 0,
                btnMarginEnd = btnLp?.marginEnd ?: 0,
            ),
        )
    }

    private fun restoreOriginalState(btn: View, tv: TextView) {
        val orig = tv.getTag(TAG_ORIG_STATE) as? OriginalButtonState
        tv.setTag(TAG_ORIG_STATE, null)
        tv.setTag(TAG_BASE_TEXT_SIZE, null)
        if (orig == null) return
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, orig.tvTextSizePx)
        tv.maxWidth = orig.tvMaxWidth
        tv.minWidth = orig.tvMinWidth
        tv.isSingleLine = orig.tvMaxLines == 1
        tv.maxLines = orig.tvMaxLines
        tv.gravity = orig.tvGravity
        tv.ellipsize = orig.tvEllipsize
        val tvLp = tv.layoutParams as? ViewGroup.MarginLayoutParams
        if (tvLp != null) {
            tvLp.width = orig.tvLpWidth
            tvLp.marginStart = orig.tvMarginStart
            tvLp.marginEnd = orig.tvMarginEnd
            tvLp.topMargin = orig.tvTopMargin
            tvLp.bottomMargin = orig.tvBottomMargin
            tv.layoutParams = tvLp
        }
        val btnLp = btn.layoutParams as? LinearLayout.LayoutParams
        if (btnLp != null) {
            btnLp.width = orig.btnLpWidth
            btnLp.height = orig.btnLpHeight
            btnLp.weight = orig.btnWeight
            btnLp.marginStart = orig.btnMarginStart
            btnLp.marginEnd = orig.btnMarginEnd
            btn.layoutParams = btnLp
        }
    }

    private fun installLayoutWatch(container: LinearLayout, buttons: List<Pair<View, TextView>>) {
        container.setTag(TAG_LAYOUT_WATCH, buttons)
        if (container.getTag(TAG_LAYOUT_LISTENER) != null) return
        container.setTag(TAG_APPLIED_SIG, "")
        val listener = View.OnLayoutChangeListener { v, left, _, right, _, oldLeft, _, oldRight, _ ->
            safely(TAG) {
                val width = right - left
                if (width <= 0 || width == oldRight - oldLeft) return@safely
                val linear = v as? LinearLayout ?: return@safely
                @Suppress("UNCHECKED_CAST")
                val tracked = linear.getTag(TAG_LAYOUT_WATCH) as? List<Pair<View, TextView>> ?: return@safely
                linear.post {
                    safely(TAG) {
                        if (linear.getTag(TAG_LAYOUT_WATCH) === tracked) {
                            applyCardButtonLayout(linear, tracked)
                        }
                    }
                }
            }
        }
        container.setTag(TAG_LAYOUT_LISTENER, listener)
        container.addOnLayoutChangeListener(listener)
    }

    /**
     * Applies proportional width allocation and readable 12-13 sp text formatting to a card button
     * row. Exposed internally so plugin preview / visual verification tests can invoke the exact
     * same logic on inflated HyperOS button layouts.
     */
    internal fun applyCardButtonLayout(
        container: LinearLayout,
        buttons: List<Pair<View, TextView>>,
    ) {
        val visible = buttons.filter { (btn, _) -> btn.visibility == View.VISIBLE }
        if (visible.isEmpty()) return

        val dm = container.resources.displayMetrics
        val density = dm.density
        val minReadablePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            ButtonChipLayout.MIN_READABLE_SP,
            dm,
        )
        val defaultCardPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            ButtonChipLayout.DEFAULT_CARD_SP,
            dm,
        )

        val textWidths = ArrayList<Float>(visible.size)
        val labels = ArrayList<String>(visible.size)
        val sigBuilder = StringBuilder()
        val available = (container.width - container.paddingStart - container.paddingEnd).coerceAtLeast(0)
        sigBuilder.append(available).append('|').append(visible.size).append('|').append(dm.scaledDensity)

        var startPx = defaultCardPx
        for ((btn, tv) in visible) {
            captureOriginalStateIfNeeded(btn, tv)
            val baseSize = (tv.getTag(TAG_BASE_TEXT_SIZE) as? Float) ?: tv.textSize.also {
                tv.setTag(TAG_BASE_TEXT_SIZE, it)
            }
            startPx = maxOf(startPx, baseSize, minReadablePx)
            val label = tv.text?.toString().orEmpty()
            labels += label
            sigBuilder.append('|').append(label.length).append(':').append(label.hashCode())
        }

        val sig = sigBuilder.toString()
        if (available > 0 && sig == container.getTag(TAG_APPLIED_SIG)) return
        if (available > 0) container.setTag(TAG_APPLIED_SIG, sig)

        for ((_, tv) in visible) {
            // Lift HyperOS's 120 dp maxWidth cap and keep text size at least 12-13 sp (respecting font scale).
            tv.maxWidth = Int.MAX_VALUE
            tv.minWidth = 0
        }

        val minButtonWidthPx = (52f * density).roundToInt()
        // Short labels must stay whole: give each button at least its longest word (or best two-line
        // split) and shrink this row's text toward 12 sp only when that still does not fit.
        val (sizePx, plan) = ButtonChipLayout.fitRow(
            labels = labels,
            paint = visible.first().second.paint,
            startPx = startPx,
            minPx = minReadablePx,
            stepPx = 0.5f * dm.scaledDensity,
            availableWidthPx = available,
            density = density,
            steps = ButtonChipLayout.CARD_STEPS,
            fillRow = true,
            minButtonWidthPx = minButtonWidthPx,
        )
        for ((_, tv) in visible) {
            if (kotlin.math.abs(tv.textSize - sizePx) > 0.1f) {
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
            }
            val label = tv.text?.toString().orEmpty()
            textWidths += if (label.isEmpty()) 0f else tv.paint.measureText(label)
        }

        val verticalMarginPx = ((if (plan.anyWrapped) 5f else 8f) * density).roundToInt()
        val horizontalMarginPx = plan.horizontalPaddingPx

        for (i in visible.indices) {
            val (btn, tv) = visible[i]
            val item = plan.items[i]

            val lp = (btn.layoutParams as? LinearLayout.LayoutParams)
                ?: LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            if (item.widthPx != null) {
                lp.width = 0
                lp.weight = item.widthPx.coerceAtLeast(1).toFloat()
            } else {
                lp.width = 0
                lp.weight = maxOf(textWidths[i], 1f)
            }
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            lp.marginStart = if (i == 0) 0 else plan.gapPx
            lp.marginEnd = 0
            btn.layoutParams = lp

            tv.gravity = Gravity.CENTER
            tv.ellipsize = TextUtils.TruncateAt.END
            if (item.maxLines > 1) {
                tv.isSingleLine = false
                tv.maxLines = item.maxLines
            } else {
                tv.isSingleLine = true
                tv.maxLines = 1
            }

            val tvLp = tv.layoutParams as? ViewGroup.MarginLayoutParams
            if (tvLp != null) {
                tvLp.width = ViewGroup.LayoutParams.MATCH_PARENT
                tvLp.marginStart = horizontalMarginPx
                tvLp.marginEnd = horizontalMarginPx
                tvLp.topMargin = verticalMarginPx
                tvLp.bottomMargin = verticalMarginPx
                tv.layoutParams = tvLp
            }
        }
    }

    private fun readField(clazz: Class<*>, target: Any, name: String): Any? =
        fieldCache.get(clazz, name)?.let { runCatching { it.get(target) }.getOrNull() }
}
