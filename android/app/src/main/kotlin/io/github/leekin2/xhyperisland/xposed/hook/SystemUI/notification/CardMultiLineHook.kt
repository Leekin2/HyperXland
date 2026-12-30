package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.message.LockscreenPrivacyPolicy
import io.github.leekin2.xhyperisland.xposed.message.RecentMessageHistory
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.WeakMemberCache
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap

/**
 * Lifts HyperOS's single-line content limit on `ModuleNewImageTextViewHolder` (`focusContent`)
 * strictly for xHyperIsland notifications marked with [RecentMessageHistory.EXTRA_MULTILINE_CARD],
 * so both the expanded island card and the panel "Island card" show up to 3 recent unread messages
 * stacked vertically (newest at the bottom) with each line ellipsized to fit cleanly without
 * mid-line clipping.
 *
 * Installed only when `pref_recent_messages` is enabled via [io.github.leekin2.xhyperisland.xposed.HookGates].
 * Recycled holders for foreign or single-line cards are restored cleanly before `chain.proceed()`.
 * On the lockscreen, enforces Android's private-notification policy so panel cards never reveal
 * older messages while locked.
 */
object CardMultiLineHook : BaseHook() {
    private const val TAG = "HyperIsland[CardMultiLine]"
    private const val OWNER = "CardMultiLineHook"
    private const val HOLDER_CLASS = "miui.systemui.notification.focus.moduleV3.ModuleNewImageTextViewHolder"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"

    private const val TAG_ORIG_STATE = 0x7f0f_6b01
    private const val TAG_RAW_LINES = 0x7f0f_6b02
    private const val TAG_LAYOUT_LISTENER = 0x7f0f_6b03
    private const val TAG_APPLIED_SIG = 0x7f0f_6b04
    private const val TAG_LOCK_META = 0x7f0f_6b05

    private const val ISLAND_VIEW_PREFIX = "miui.systemui.dynamicisland."
    private const val MAX_ROOT_DEPTH = 12

    /** HyperOS caps the island card at 168dp; above this text size only two lines fit over the buttons. */
    private const val THREE_LINE_MAX_FONT_SCALE = 1.2f

    private data class OriginalContentState(
        val singleLine: Boolean,
        val maxLines: Int,
        val maxEms: Int,
        val ellipsize: TextUtils.TruncateAt?,
        val lineSpacingExtra: Float,
        val lineSpacingMultiplier: Float,
    )

    private data class LockMeta(
        val visibility: Int,
        val fullLines: List<String>,
        val lockedCollapsed: Boolean,
        /** Bound with one line, so HyperOS measured the card for one line until the next message. */
        val sizedForOneLine: Boolean = false,
    )

    private val mainHandler by lazy { SafeHandler(TAG) }

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )

    // Guarded by `synchronized(trackedViews)` so binder/inflater threads and main thread never race.
    private val trackedViews = WeakHashMap<TextView, Boolean>()

    @Volatile
    private var lockReceiverRegistered = false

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
                val wantMultiLine = sbn != null && safelyOr(TAG, false) { isMultiLineOwned(sbn) }
                if (holder != null && !wantMultiLine) {
                    safely(TAG) { detachHolder(holder) }
                }
                val result = chain.proceed()
                if (holder != null && wantMultiLine && sbn != null) {
                    safely(TAG) { applyHolder(holder, sbn) }
                }
                result
            }
            log(module) { "hooked $HOLDER_CLASS.bind" }
        } catch (t: Throwable) {
            synchronized(hookedClasses) { hookedClasses.remove(holderClass) }
            logError(module, "hook failed: ${t.brief()}")
        }
    }

    private fun isMultiLineOwned(sbn: StatusBarNotification): Boolean {
        val extras = sbn.notification?.extras ?: return false
        return extras.getString(EXTRA_OWNER) == OWNER_MARKER &&
            extras.getBoolean(RecentMessageHistory.EXTRA_MULTILINE_CARD, false)
    }

    private fun applyHolder(holder: Any, sbn: StatusBarNotification) {
        val tv = readField(holder.javaClass, holder, "focusContent") as? TextView ?: return
        ensureLockReceiver(tv.context)
        val rawLines = tv.text?.toString()
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeLast(maxCardLines(tv.resources.configuration.fontScale))
            .orEmpty()
        if (rawLines.size < 2) {
            if (tv.getTag(TAG_LOCK_META) != null) releaseFixedCardHeight(tv)
            restoreTextView(tv)
            return
        }
        val visibility = sbn.notification?.visibility ?: Notification.VISIBILITY_PRIVATE
        val hideForLock = LockscreenPrivacyPolicy.shouldHideMultiLineContent(
            context = tv.context,
            notificationVisibility = visibility,
            restoreLockscreenOn = false,
        )
        if (hideForLock) {
            collapseForLockscreen(tv, visibility, rawLines, sizedForOneLine = true)
            releaseFixedCardHeight(tv)
            return
        }
        releaseFixedCardHeight(tv)
        tv.setTag(TAG_LOCK_META, LockMeta(visibility = visibility, fullLines = rawLines, lockedCollapsed = false))
        synchronized(trackedViews) { trackedViews[tv] = true }
        applyMultiLine(tv, rawLines)
    }

    private fun detachHolder(holder: Any) {
        val tv = readField(holder.javaClass, holder, "focusContent") as? TextView ?: return
        if (tv.getTag(TAG_LOCK_META) != null || tv.getTag(TAG_ORIG_STATE) != null) releaseFixedCardHeight(tv)
        restoreTextView(tv)
    }

    internal fun maxCardLines(fontScale: Float): Int =
        if (fontScale <= THREE_LINE_MAX_FONT_SCALE) RecentMessageHistory.CARD_MAX_LINES else 2

    /**
     * HyperOS writes the first measured height into the island card's layout params and reuses the
     * same view for later messages of the chat, so its next measure returns the old height and extra
     * lines push the buttons out of the card. Let the next measure (always run after bind) see the
     * content height again. Only the field is written: bind may run off the main thread, and the
     * changed text already requests the layout. The shade card has no fixed height and is left alone.
     */
    private fun releaseFixedCardHeight(tv: TextView) {
        var root: ViewGroup.LayoutParams? = null
        var view: View? = tv
        var depth = 0
        while (view != null) {
            if (view.javaClass.name.startsWith(ISLAND_VIEW_PREFIX)) break
            if (depth++ > MAX_ROOT_DEPTH) return
            val params = view.layoutParams
            if (view is ViewGroup && params != null && params.height > 0 && params.width > 0) root = params
            val parent = view.parent
            if (parent != null && parent !is View) return
            view = parent as? View
        }
        root?.height = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    /**
     * Collapses a multi-line card back to stock 1.0 single-line appearance (showing only the
     * newest single line without prior history) while the screen is locked under private policy.
     */
    private fun collapseForLockscreen(
        tv: TextView,
        visibility: Int,
        fullLines: List<String>,
        sizedForOneLine: Boolean = false,
    ) {
        restoreTextViewVisuals(tv)
        val newestOnly = fullLines.lastOrNull().orEmpty()
        if (tv.text?.toString() != newestOnly) {
            tv.text = newestOnly
        }
        tv.setTag(
            TAG_LOCK_META,
            LockMeta(
                visibility = visibility,
                fullLines = fullLines,
                lockedCollapsed = true,
                sizedForOneLine = sizedForOneLine,
            ),
        )
        synchronized(trackedViews) { trackedViews[tv] = true }
    }

    private fun ensureLockReceiver(context: Context) {
        if (lockReceiverRegistered) return
        val appCtx = runCatching { context.applicationContext }.getOrNull() ?: context
        synchronized(this) {
            if (lockReceiverRegistered) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    safely(TAG) {
                        val action = intent?.action ?: return@safely
                        mainHandler.post {
                            safely(TAG) {
                                handleLockStateChangeOnMain(appCtx, action)
                            }
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= 33) {
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appCtx.registerReceiver(receiver, filter)
                }
                lockReceiverRegistered = true
            }
        }
    }

    private fun handleLockStateChangeOnMain(context: Context, action: String) {
        val snapshot = synchronized(trackedViews) { trackedViews.keys.toList() }
        for (tv in snapshot) {
            val meta = tv.getTag(TAG_LOCK_META) as? LockMeta
            if (meta == null) {
                synchronized(trackedViews) { trackedViews.remove(tv) }
                continue
            }
            if (action == Intent.ACTION_SCREEN_OFF) {
                // On SCREEN_OFF keyguard may lock immediately after broadcast; evaluate the single
                // unified policy with assumeLocked=true (includes DPM, showNotifications, allowPrivate).
                val hideWhenLocked = LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                    context = context,
                    notificationVisibility = meta.visibility,
                    restoreLockscreenOn = false,
                    assumeLocked = true,
                )
                if (hideWhenLocked && !meta.lockedCollapsed) {
                    collapseForLockscreen(tv, meta.visibility, meta.fullLines)
                }
            } else if (action == Intent.ACTION_USER_PRESENT || action == Intent.ACTION_SCREEN_ON) {
                if (meta.lockedCollapsed && !meta.sizedForOneLine) {
                    val stillHidden = LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                        context = context,
                        notificationVisibility = meta.visibility,
                        restoreLockscreenOn = false,
                        assumeLocked = false,
                    )
                    if (!stillHidden &&
                        tv.isAttachedToWindow &&
                        tv.text?.toString() == meta.fullLines.lastOrNull()
                    ) {
                        tv.setTag(TAG_LOCK_META, meta.copy(lockedCollapsed = false))
                        applyMultiLine(tv, meta.fullLines)
                    }
                }
            }
        }
    }

    /**
     * Configures [tv] to display up to [RecentMessageHistory.CARD_MAX_LINES] messages, one visual
     * line per message, ellipsizing any long line to the view's measured width so lines never wrap
     * and push newer messages off the card.
     *
     * Exposed internally for plugin visual verification tests.
     */
    internal fun applyMultiLine(tv: TextView, lines: List<String>) {
        val capped = lines.takeLast(RecentMessageHistory.CARD_MAX_LINES)
        if (capped.size < 2) {
            restoreTextView(tv)
            return
        }
        captureOriginalStateIfNeeded(tv)
        tv.isSingleLine = false
        tv.maxLines = capped.size
        tv.maxEms = Int.MAX_VALUE
        tv.ellipsize = TextUtils.TruncateAt.END
        val extraPx = tv.resources.displayMetrics.density * 2f
        tv.setLineSpacing(extraPx, 1.0f)

        tv.setTag(TAG_RAW_LINES, capped)
        // bind() has just written the unfitted text again, even when the lines and the width are the same.
        tv.setTag(TAG_APPLIED_SIG, null)
        installLayoutWatch(tv)
        fitLinesToWidth(tv, capped)
    }

    private fun fitLinesToWidth(tv: TextView, lines: List<String>) {
        val availablePx = tv.width - tv.paddingLeft - tv.paddingRight
        if (availablePx <= 0) {
            val joined = lines.joinToString("\n")
            if (tv.text?.toString() != joined) {
                tv.text = joined
            }
            return
        }
        val sig = "$availablePx|${tv.textSize.toInt()}|${lines.size}|${lines.hashCode()}"
        if (tv.getTag(TAG_APPLIED_SIG) == sig) return
        tv.setTag(TAG_APPLIED_SIG, sig)

        val paint = tv.paint
        val maxW = availablePx.toFloat()
        val fitted = lines.joinToString("\n") { line ->
            TextUtils.ellipsize(line, paint, maxW, TextUtils.TruncateAt.END).toString()
        }
        if (tv.text?.toString() != fitted) {
            tv.text = fitted
        }
    }

    private fun installLayoutWatch(tv: TextView) {
        if (tv.getTag(TAG_LAYOUT_LISTENER) != null) return
        val listener = View.OnLayoutChangeListener { v, left, _, right, _, oldLeft, _, oldRight, _ ->
            safely(TAG) {
                val width = right - left
                if (width <= 0 || width == oldRight - oldLeft) return@safely
                val textView = v as? TextView ?: return@safely
                @Suppress("UNCHECKED_CAST")
                val raw = textView.getTag(TAG_RAW_LINES) as? List<String> ?: return@safely
                textView.post {
                    safely(TAG) {
                        if (textView.getTag(TAG_RAW_LINES) === raw) {
                            fitLinesToWidth(textView, raw)
                        }
                    }
                }
            }
        }
        tv.setTag(TAG_LAYOUT_LISTENER, listener)
        tv.addOnLayoutChangeListener(listener)
    }

    private fun captureOriginalStateIfNeeded(tv: TextView) {
        if (tv.getTag(TAG_ORIG_STATE) != null) return
        tv.setTag(
            TAG_ORIG_STATE,
            OriginalContentState(
                singleLine = tv.isSingleLine,
                maxLines = tv.maxLines,
                maxEms = tv.maxEms,
                ellipsize = tv.ellipsize,
                lineSpacingExtra = tv.lineSpacingExtra,
                lineSpacingMultiplier = tv.lineSpacingMultiplier,
            ),
        )
    }

    private fun restoreTextViewVisuals(tv: TextView) {
        val listener = tv.getTag(TAG_LAYOUT_LISTENER) as? View.OnLayoutChangeListener
        if (listener != null) {
            tv.removeOnLayoutChangeListener(listener)
            tv.setTag(TAG_LAYOUT_LISTENER, null)
        }
        tv.setTag(TAG_RAW_LINES, null)
        tv.setTag(TAG_APPLIED_SIG, null)
        val orig = tv.getTag(TAG_ORIG_STATE) as? OriginalContentState ?: return
        tv.setTag(TAG_ORIG_STATE, null)
        tv.isSingleLine = orig.singleLine
        tv.maxLines = orig.maxLines
        if (orig.maxEms >= 0) tv.maxEms = orig.maxEms
        tv.ellipsize = orig.ellipsize
        tv.setLineSpacing(orig.lineSpacingExtra, orig.lineSpacingMultiplier)
    }

    private fun restoreTextView(tv: TextView) {
        synchronized(trackedViews) { trackedViews.remove(tv) }
        tv.setTag(TAG_LOCK_META, null)
        restoreTextViewVisuals(tv)
    }

    private fun readField(clazz: Class<*>, target: Any, name: String): Any? =
        fieldCache.get(clazz, name)?.let { runCatching { it.get(target) }.getOrNull() }
}
