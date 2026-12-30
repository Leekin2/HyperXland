// Based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.message.ButtonChipLayout
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Optional

/** Styles Android-template action buttons as Xiaomi chips and trims empty thumbnail strips. */
internal object ReplyActionButtonsHook {
    private const val TAG = "HyperIsland[ReplyBox]"
    private const val OWNER = "XiaomiReplyBoxHook"
    private const val SYSTEMUI = "com.android.systemui"
    private const val SB = "com.android.systemui.statusbar."
    private const val ROW = "${SB}notification.row.ExpandableNotificationRow"
    private const val WRAPPER = "${SB}notification.row.wrapper.NotificationViewWrapper"
    private const val WRAPPER_INJECTOR = "${SB}notification.row.wrapper.NotificationViewWrapperInjector"
    private const val HEADER_WRAPPER = "${SB}notification.row.wrapper.NotificationHeaderViewWrapper"
    private const val DECORATED_WRAPPER = "${SB}notification.row.wrapper.MiuiNotificationDecoratedCustomViewWrapper"
    private const val PROGRESS_WRAPPER = "${SB}notification.row.wrapper.MiuiNotificationProgressViewWrapper"

    @Volatile private var actionResIds: IntArray? = null

    private val collapsibleIndentField = object : ClassValue<Optional<Field>>() {
        override fun computeValue(type: Class<*>): Optional<Field> =
            Optional.ofNullable(ReplyBoxTags.findFieldOrNull(type, "mCollapsibleIndentDimen"))
    }

    fun install(module: XposedModule, loader: ClassLoader, isEnabled: () -> Boolean) {
        val wrapper = Class.forName(WRAPPER, false, loader)
        val row = Class.forName(ROW, false, loader)
        val viewField = ReplyBoxTags.findFieldOrNull(wrapper, "mView")
            ?: throw NoSuchFieldException("$WRAPPER.mView")
        val isNative = Class.forName(WRAPPER_INJECTOR, false, loader)
            .getDeclaredMethod("isNativeNotificationViewWrapper", wrapper)
            .apply { isAccessible = true }
        val systemRes = Resources.getSystem()
        val actionsId = systemRes.getIdentifier("actions", "id", "android")
        if (actionsId == 0) throw NoSuchFieldException("android:id/actions")
        val containerId = systemRes.getIdentifier("actions_container", "id", "android")
        val stripIds = intArrayOf(
            systemRes.getIdentifier("notification_headerless_view_row", "id", "android"),
            systemRes.getIdentifier("conversation_image_message_container", "id", "android"),
            systemRes.getIdentifier("right_icon", "id", "android"),
        )
        val isHeadsUp = ReplyBoxTags.findNoArgBoolMethod(row, "isHeadsUpState", "isHeadsUp")
        val isPinned = ReplyBoxTags.findNoArgBoolMethod(row, "isPinned")

        // On HyperOS 3 R8 strips `super.onContentUpdated` from subclasses of NotificationViewWrapper
        // because the base method was empty. Hooking the concrete bases covered by
        // isNativeNotificationViewWrapper ensures 100% coverage on OS3 (A15/A16) and OS4 without
        // missed subclass overrides; TAG_STYLE_TASK coalesces any duplicate post on the same view.
        val targets = buildList {
            add(Class.forName(HEADER_WRAPPER, false, loader).getDeclaredMethod("onContentUpdated", row))
            for (optName in listOf(DECORATED_WRAPPER, PROGRESS_WRAPPER)) {
                runCatching {
                    Class.forName(optName, false, loader).getDeclaredMethod("onContentUpdated", row)
                }.getOrNull()?.let(::add)
            }
        }
        for (updated in targets) {
            module.profiledHook(OWNER, updated).intercept { chain ->
                val result = chain.proceed()
                if (!isEnabled()) return@intercept result
                val self = chain.thisObject ?: return@intercept result
                if (isNative.invoke(null, self) != true) return@intercept result
                val content = viewField.get(self) as? View ?: return@intercept result
                val rowView = chain.args.getOrNull(0) as? View ?: return@intercept result

                val prev = content.getTag(ReplyBoxTags.TAG_STYLE_TASK)
                if (prev is Runnable) content.removeCallbacks(prev)
                val task = Runnable {
                    safely(TAG) {
                        content.setTag(ReplyBoxTags.TAG_STYLE_TASK, null)
                        if (!isEnabled()) return@safely
                        val list = content.findViewById<View>(actionsId)
                        if (list is ViewGroup) {
                            watchListLayout(list, rowView.context, isEnabled)
                            styleButtons(list, rowView.context)
                        }
                        trimCollapsedStrip(content, stripIds, isEnabled)
                        val hasButtons = list is ViewGroup && hasVisibleButtons(list)
                        val container = if (containerId != 0) content.findViewById<View>(containerId) else null
                        if (container != null) {
                            keepClearOfHandle(container, hasButtons && isPopUp(rowView, isHeadsUp, isPinned))
                        }
                    }
                }
                content.setTag(ReplyBoxTags.TAG_STYLE_TASK, task)
                content.post(task)
                result
            }
        }
    }

    private fun trimCollapsedStrip(content: View, stripIds: IntArray, isEnabled: () -> Boolean) {
        applyStripTrim(content, stripIds)
        val top = findStripRow(content, stripIds[0]) ?: return
        // Attach the layout watcher once per view using the shared tag so recycled rows never stack listeners.
        if (top.getTag(ReplyBoxTags.TAG_STRIP_WATCH) == null) {
            top.setTag(ReplyBoxTags.TAG_STRIP_WATCH, java.lang.Boolean.TRUE)
            top.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                safely(TAG) {
                    if (isEnabled()) applyStripTrim(content, stripIds)
                }
            }
        }
    }

    private fun findStripRow(content: View, rowId: Int): View? {
        if (rowId == 0) return null
        val headerless = content.findViewById<View>(rowId)
        return headerless?.parent as? View
    }

    private fun applyStripTrim(content: View, stripIds: IntArray) {
        val top = findStripRow(content, stripIds[0]) ?: return
        val column = top.parent as? ViewGroup ?: return
        val hasThumbnail = isShown(content, stripIds[1]) || isShown(content, stripIds[2])
        for (i in 0 until column.childCount) {
            val child = column.getChildAt(i)
            if (child === top || child !is ViewGroup) continue
            var empty = true
            for (k in 0 until child.childCount) {
                if (child.getChildAt(k).visibility == View.VISIBLE) {
                    empty = false
                    break
                }
            }
            if (empty && hasThumbnail) {
                if (child.visibility != View.VISIBLE) continue
                child.setTag(ReplyBoxTags.TAG_STRIP, java.lang.Boolean.TRUE)
                child.visibility = View.GONE
            } else if (child.getTag(ReplyBoxTags.TAG_STRIP) != null) {
                child.setTag(ReplyBoxTags.TAG_STRIP, null)
                child.visibility = View.VISIBLE
            }
        }
    }

    private fun isShown(root: View, id: Int): Boolean {
        if (id == 0) return false
        val v = root.findViewById<View>(id)
        return v != null && v.visibility == View.VISIBLE
    }

    private fun keepClearOfHandle(container: View, popUp: Boolean) {
        val lp = container.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val gap = Math.round(10f * container.resources.displayMetrics.density)
        val applied = container.getTag(ReplyBoxTags.TAG_GAP)
        val hasGap = applied is Int && lp.bottomMargin == applied
        if (popUp == hasGap) {
            if (!popUp && applied != null) container.setTag(ReplyBoxTags.TAG_GAP, null)
            return
        }
        if (popUp) {
            lp.bottomMargin += gap
            container.setTag(ReplyBoxTags.TAG_GAP, lp.bottomMargin)
        } else {
            lp.bottomMargin = maxOf(0, lp.bottomMargin - gap)
            container.setTag(ReplyBoxTags.TAG_GAP, null)
        }
        container.layoutParams = lp
    }

    private fun hasVisibleButtons(list: ViewGroup): Boolean {
        if (list.visibility == View.GONE) return false
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            if (child is Button && child.visibility != View.GONE) return true
        }
        return false
    }

    private fun isPopUp(row: View, isHeadsUp: Method?, isPinned: Method?): Boolean {
        if (isHeadsUp != null && runCatching { isHeadsUp.invoke(row) == true }.getOrDefault(false)) return true
        if (isPinned != null && runCatching { isPinned.invoke(row) == true }.getOrDefault(false)) return true
        return false
    }

    private fun resolveActionResIds(res: Resources): IntArray {
        actionResIds?.let { return it }
        return intArrayOf(
            res.getIdentifier("notification_action_bg_color", "color", SYSTEMUI),
            res.getIdentifier("notification_action_text_color", "color", SYSTEMUI),
            res.getIdentifier("notification_action_text_size", "dimen", SYSTEMUI),
            res.getIdentifier("notification_action_padding", "dimen", SYSTEMUI),
        ).also { actionResIds = it }
    }

    private fun styleButtons(list: ViewGroup, systemUi: Context?) {
        val ctx = systemUi ?: return
        val res = ctx.resources
        val ids = resolveActionResIds(res)
        val bg = ids[0]
        val text = ids[1]
        val size = ids[2]
        val pad = ids[3]
        if (bg == 0 || text == 0) return

        val buttons = ArrayList<Button>()
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            if (child is Button && child.visibility != View.GONE) buttons.add(child)
        }
        if (buttons.isEmpty()) return

        val dm = res.displayMetrics
        val dp = dm.density
        val title = ReplyBoxDrawables.findTitle(list)
        val light = if (title is TextView) {
            ReplyBoxDrawables.lightInk(title.currentTextColor)
        } else {
            val fallback = runCatching { ctx.getColor(text) }
                .getOrElse { if (ReplyBoxDrawables.isNight(ctx)) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
            ReplyBoxDrawables.lightInk(fallback)
        }
        val chipColor = ReplyBoxDrawables.surface(ctx, light, 0x26FFFFFF, 0x33000000, 0x17000000)
        val textColor = if (light) 0xE6FFFFFF.toInt() else 0xCC000000.toInt()
        val rawSizePx = if (size != 0) runCatching { res.getDimension(size) }.getOrDefault(0f) else 0f
        val minReadablePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            ButtonChipLayout.MIN_READABLE_SP,
            dm,
        )
        val textSizePx = maxOf(rawSizePx, minReadablePx)

        val labels = ArrayList<String>(buttons.size)
        val sigBuilder = StringBuilder()
        val available = list.width - list.paddingStart - list.paddingEnd - collapsibleIndent(list)
        sigBuilder.append(available).append('|').append(buttons.size).append('|').append(dm.scaledDensity)
            .append('|').append(chipColor).append('|').append(textColor).append('|').append(textSizePx.toRawBits())

        for (button in buttons) {
            val label = button.text
            labels += label?.toString().orEmpty()
            sigBuilder.append('|').append(label?.length ?: 0).append(':').append(label?.toString()?.hashCode() ?: 0)
        }

        // Check signature BEFORE mutating textSize/maxWidth so a matching re-pass never clobbers a fitted row.
        val sig = sigBuilder.toString()
        if (available > 0 && sig == list.getTag(ReplyBoxTags.TAG_APPLIED_CHIP_SIG)) return
        if (available > 0) list.setTag(ReplyBoxTags.TAG_APPLIED_CHIP_SIG, sig)

        for (button in buttons) {
            val chip = GradientDrawable().apply {
                cornerRadius = 20f * dp
                setColor(chipColor)
            }
            button.background = chip
            button.backgroundTintList = null
            button.setTextColor(textColor)
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
            button.minHeight = 0
            button.minimumHeight = 0
            button.minWidth = 0
            button.minimumWidth = 0
            button.maxWidth = Int.MAX_VALUE
            button.isAllCaps = false
        }

        // Same rule as island card buttons: a word is never cut; shrink toward 12 sp only if needed.
        val (sizePx, plan) = ButtonChipLayout.fitRow(
            labels = labels,
            paint = buttons.first().paint,
            startPx = textSizePx,
            minPx = minReadablePx,
            stepPx = 0.5f * dm.scaledDensity,
            availableWidthPx = available,
            density = dp,
            steps = ButtonChipLayout.PANEL_STEPS,
            fillRow = false,
            minButtonWidthPx = 0,
        )
        if (kotlin.math.abs(sizePx - textSizePx) > 0.1f) {
            for (button in buttons) button.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
        }
        val baseVertical = if (pad != 0) {
            runCatching { res.getDimensionPixelSize(pad) }.getOrElse { Math.round(7f * dp) }
        } else {
            Math.round(7f * dp)
        }
        val vertical = if (plan.anyWrapped) minOf(baseVertical, Math.round(5f * dp)) else baseVertical
        for (i in buttons.indices) {
            val button = buttons[i]
            val item = plan.items[i]
            button.setPaddingRelative(plan.horizontalPaddingPx, vertical, plan.horizontalPaddingPx, vertical)
            button.gravity = Gravity.CENTER
            button.ellipsize = TextUtils.TruncateAt.END
            if (item.maxLines > 1) {
                button.isSingleLine = false
                button.maxLines = item.maxLines
            } else {
                button.isSingleLine = true
                button.maxLines = 1
            }
            if (item.widthPx != null) {
                button.maxWidth = item.widthPx
            }
            val lp = button.layoutParams as? LinearLayout.LayoutParams ?: continue
            lp.width = item.widthPx ?: ViewGroup.LayoutParams.WRAP_CONTENT
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            lp.weight = 0f
            lp.marginStart = if (i == 0) 0 else plan.gapPx
            lp.marginEnd = 0
            button.layoutParams = lp
        }
    }

    private fun watchListLayout(list: ViewGroup, systemUi: Context?, isEnabled: () -> Boolean) {
        if (list.getTag(ReplyBoxTags.TAG_LAYOUT_WATCH) != null) return
        list.setTag(ReplyBoxTags.TAG_LAYOUT_WATCH, java.lang.Boolean.TRUE)
        list.addOnLayoutChangeListener { v, left, _, right, _, oldLeft, _, oldRight, _ ->
            safely(TAG) {
                if (!isEnabled()) return@safely
                val w = right - left
                if (w <= 0 || w == oldRight - oldLeft) return@safely
                val group = v as? ViewGroup ?: return@safely
                group.post {
                    safely(TAG) {
                        if (isEnabled()) styleButtons(group, systemUi)
                    }
                }
            }
        }
    }

    private fun collapsibleIndent(list: View): Int {
        val f = collapsibleIndentField.get(list.javaClass)
        if (f.isEmpty) return 0
        return runCatching {
            val dimen = f.get().getInt(list)
            if (dimen == 0) 0 else list.resources.getDimensionPixelOffset(dimen)
        }.getOrDefault(0)
    }
}
