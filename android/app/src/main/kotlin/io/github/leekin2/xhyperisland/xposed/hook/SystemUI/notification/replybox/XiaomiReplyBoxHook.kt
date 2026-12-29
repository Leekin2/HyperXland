// Based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.content.res.Resources
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Applies HyperOS's reply box, action chips, message-count pill tint, and sent-reply recovery
 * to Android-template notifications (Telegram, WhatsApp, SMS...).
 */
object XiaomiReplyBoxHook : BaseHook() {
    private const val TAG = "HyperIsland[ReplyBox]"
    private const val OWNER = "XiaomiReplyBoxHook"
    private const val SYSTEMUI = "com.android.systemui"
    private const val SB = "com.android.systemui.statusbar."
    private const val REMOTE_INPUT_VIEW = "${SB}policy.RemoteInputView"
    private const val INJECTOR = "${SB}notification.policy.RemoteInputViewInjectorImp"
    private const val WRAPPER_INJECTOR = "${SB}notification.row.wrapper.NotificationViewWrapperInjector"
    private val STYLE_CALLERS = setOf("getActionsContainerLayout", "onDefocus", "setFocusAnimationScaleY")

    private val installed = AtomicBoolean(false)
    private val missingParts = CopyOnWriteArraySet<String>()

    @Volatile private var enabled = false
    @Volatile private var cachedLayouts: IntArray? = null
    @Volatile private var a15FallbackActive = false
    // Main-thread-only nesting counters for swapped RemoteInputView layout & A15 style queries.
    private var swappingLayoutDepth = 0
    private var forceMiuiStyleDepth = 0

    override fun getTag(): String = TAG

    override val configChangeKey: String = CorePrefKeys.PREF_XIAOMI_REPLY_BOX

    fun statusDetail(): String =
        ReplyBoxTags.formatStatusSummary(installed.get(), enabled, missingParts)

    override fun onConfigChanged() {
        val next = ConfigManager.getBoolean(CorePrefKeys.PREF_XIAOMI_REPLY_BOX, false)
        enabled = next
        if (!next) SentReplyRecoveryHook.cancelPending()
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != SYSTEMUI) return
        enabled = ConfigManager.getBoolean(CorePrefKeys.PREF_XIAOMI_REPLY_BOX, false)
        if (!installed.compareAndSet(false, true)) return

        val loader = param.defaultClassLoader
        installPart(module, "reply_box") { hookReplyBox(module, loader) }
        installPart(module, "action_buttons") { ReplyActionButtonsHook.install(module, loader) { enabled } }
        installPart(module, "sent_reply") { SentReplyRecoveryHook.install(module, loader) { enabled } }
        installPart(module, "count_pill") { hookCountPill(module) }
    }

    private fun installPart(module: XposedModule, part: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            missingParts.add(part)
            log(module) { "$part unavailable on this ROM: ${t.brief()}" }
        }
    }

    private fun hookReplyBox(module: XposedModule, loader: ClassLoader) {
        val remoteInputView = Class.forName(REMOTE_INPUT_VIEW, false, loader)
        val contentField = ReplyBoxTags.findFieldOrNull(remoteInputView, "mContentView")
            ?: throw NoSuchFieldException("$REMOTE_INPUT_VIEW.mContentView")
        val sendField = ReplyBoxTags.findFieldOrNull(remoteInputView, "mSendButton")
            ?: throw NoSuchFieldException("$REMOTE_INPUT_VIEW.mSendButton")
        val progressField = ReplyBoxTags.findFieldOrNull(remoteInputView, "mProgressBar")
            ?: throw NoSuchFieldException("$REMOTE_INPUT_VIEW.mProgressBar")
        val editField = ReplyBoxTags.findFieldOrNull(remoteInputView, "mEditText")
            ?: throw NoSuchFieldException("$REMOTE_INPUT_VIEW.mEditText")

        // Hot path: first check volatile enabled and cached layout ID; zero allocation/logging on miss.
        val inflate = LayoutInflater::class.java.getDeclaredMethod(
            "inflate",
            Int::class.javaPrimitiveType,
            ViewGroup::class.java,
            Boolean::class.javaPrimitiveType,
        )
        module.profiledHook(OWNER, inflate).intercept { chain ->
            if (!enabled) return@intercept chain.proceed()
            val id = chain.args.getOrNull(0) as? Int ?: return@intercept chain.proceed()
            val cached = cachedLayouts
            if (cached != null && (cached[0] == 0 || id != cached[0])) return@intercept chain.proceed()
            val inflater = chain.thisObject as? LayoutInflater ?: return@intercept chain.proceed()
            val ids = resolveLayouts(inflater) ?: return@intercept chain.proceed()
            if (id != ids[0]) return@intercept chain.proceed()
            val args = chain.args.toTypedArray()
            args[0] = ids[1]
            val onMain = Looper.myLooper() == Looper.getMainLooper()
            if (onMain) swappingLayoutDepth++
            val inflated = try {
                chain.proceed(args)
            } finally {
                if (onMain) swappingLayoutDepth--
            }
            if (inflated is View && remoteInputView.isInstance(inflated)) {
                inflated.setTag(ReplyBoxTags.TAG_SWAPPED_INPUT, java.lang.Boolean.TRUE)
            }
            inflated
        }

        // Optional on Android 15 HyperOS 3 where RemoteInputViewInjectorImp does not exist.
        val (injectorField, miuiBgField, directMiuiBgField) = hookInjectorOrFallback(module, loader, remoteInputView)

        val actions = remoteInputView.getDeclaredMethod("getActionsContainerLayout")
        val frameworkRow = Resources.getSystem().getIdentifier("actions_container_layout", "id", "android")
        module.profiledHook(OWNER, actions).intercept { chain ->
            val self = chain.thisObject as? View
            val found = withForceMiuiStyle(self) { chain.proceed() }
            if (!enabled || found != null || frameworkRow == 0) return@intercept found
            (self?.parent as? ViewGroup)?.findViewById(frameworkRow)
        }

        val tint = remoteInputView.getDeclaredMethod(
            "setBackgroundTintColor",
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
        )
        module.profiledHook(OWNER, tint).intercept { chain ->
            val view = chain.thisObject as? View
            val result = withForceMiuiStyle(view) { chain.proceed() }
            if (!enabled) return@intercept result
            if (view == null) return@intercept result
            val context = view.context ?: return@intercept result
            view.background = null
            val light = ReplyBoxDrawables.lightInk(view, ReplyBoxDrawables.isNight(context))
            readMiuiBackground(view, injectorField, miuiBgField, directMiuiBgField)?.let {
                ReplyBoxDrawables.reshapeBox(it, context, light)
            }
            (contentField.get(view) as? View)?.let {
                ReplyBoxDrawables.reshapeBox(it.background, context, light)
            }
            (editField.get(view) as? TextView)?.let { tv ->
                tv.setTextColor(if (light) 0xE6FFFFFF.toInt() else 0xE6000000.toInt())
                tv.setHintTextColor(if (light) 0x99FFFFFF.toInt() else 0x8C000000.toInt())
            }
            (sendField.get(view) as? ImageView)?.let { iv ->
                iv.background = ReplyBoxDrawables.sendBackground(context, light)
                iv.imageTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_enabled), IntArray(0)),
                    intArrayOf(0xFFFFFFFF.toInt(), if (light) 0x80FFFFFF.toInt() else 0x73000000),
                )
            }
            (progressField.get(view) as? ProgressBar)?.let { pb ->
                pb.indeterminateTintList = ColorStateList.valueOf(
                    if (light) 0xE6FFFFFF.toInt() else 0xCC000000.toInt(),
                )
                pb.background = ReplyBoxDrawables.circle(
                    ReplyBoxDrawables.surface(context, light, 0x40FFFFFF, 0x33000000, 0x26000000),
                    0,
                )
            }
            result
        }

        val finish = remoteInputView.getDeclaredMethod("onFinishInflate")
        module.profiledHook(OWNER, finish).intercept { chain ->
            val result = chain.proceed()
            if (!enabled) return@intercept result
            val view = chain.thisObject as? View ?: return@intercept result
            if (Looper.myLooper() == Looper.getMainLooper() && swappingLayoutDepth > 0) {
                view.setTag(ReplyBoxTags.TAG_SWAPPED_INPUT, java.lang.Boolean.TRUE)
            }
            val context = view.context ?: return@intercept result
            val isNight = ReplyBoxDrawables.isNight(context)
            readMiuiBackground(view, injectorField, miuiBgField, directMiuiBgField)?.let {
                ReplyBoxDrawables.reshapeBox(it, context, isNight)
            }
            val content = contentField.get(view) as? View
            if (content != null) ReplyBoxDrawables.reshapeBox(content.background, context, isNight)
            val send = sendField.get(view) as? View
            val progress = progressField.get(view) as? View
            if (send is ImageView) {
                send.setImageDrawable(ReplyBoxDrawables.planeIcon(context))
                send.scaleType = ImageView.ScaleType.CENTER
            }
            if (send != null) {
                send.background = ReplyBoxDrawables.sendBackground(context, isNight)
                ReplyBoxDrawables.frost(send, context)
                ReplyBoxDrawables.ensureSendAccessibilityLabel(send, context)
            }
            if (progress != null) {
                progress.background = ReplyBoxDrawables.circle(if (isNight) 0x40FFFFFF else 0x26000000, 0)
                ReplyBoxDrawables.frost(progress, context)
            }
            if (content != null && send != null) {
                ReplyBoxDrawables.matchSendToBox(content, send, progress) { enabled }
            }
            ReplyBoxDrawables.padReplyBox(view)
            result
        }
    }

    private fun hookInjectorOrFallback(
        module: XposedModule,
        loader: ClassLoader,
        remoteInputView: Class<*>,
    ): Triple<Field?, Field?, Field?> {
        val directBg = ReplyBoxTags.findFieldOrNull(remoteInputView, "mMiuiContentBackground")
        val injectorClass = runCatching { Class.forName(INJECTOR, true, loader) }.getOrNull()
        if (injectorClass == null) {
            installA15WrapperFallback(module, loader, remoteInputView)
            return Triple(null, null, directBg)
        }
        // OS4 takes ExpandableNotificationRow; OS3 A16 takes NotificationEntry. Match by name + arity.
        val showMiuiStyle = injectorClass.declaredMethods.firstOrNull {
            it.name == "showMiuiStyle" && it.parameterCount == 1
        }
        if (showMiuiStyle == null) {
            missingParts.add("showMiuiStyle")
        } else {
            val isStatic = Modifier.isStatic(showMiuiStyle.modifiers)
            val initialized = AtomicBoolean(!isStatic)
            module.profiledHook(OWNER, showMiuiStyle).intercept { chain ->
                if (!enabled) return@intercept chain.proceed()
                if (initialized.compareAndSet(false, true)) {
                    runCatching { chain.proceed() }
                }
                true
            }
            deoptimizeStyleCallers(module, loader, remoteInputView)
        }
        val injectorField = ReplyBoxTags.findFieldOrNull(remoteInputView, "mInjector")
        val miuiBgField = ReplyBoxTags.findFieldOrNull(injectorClass, "miuiContentBackground")
        return Triple(injectorField, miuiBgField, directBg)
    }

    private inline fun <T> withForceMiuiStyle(view: View?, block: () -> T): T {
        val active = a15FallbackActive &&
            enabled &&
            view != null &&
            java.lang.Boolean.TRUE == view.getTag(ReplyBoxTags.TAG_SWAPPED_INPUT) &&
            Looper.myLooper() == Looper.getMainLooper()
        if (!active) return block()
        forceMiuiStyleDepth++
        return try {
            block()
        } finally {
            forceMiuiStyleDepth--
        }
    }

    /**
     * HyperOS 3 on Android 15 has no RemoteInputViewInjectorImp; five methods consult
     * NotificationViewWrapperInjector.isNativeNotificationViewWrapper directly. Force false
     * only while those methods run on a view we swapped, scoped by a main-thread depth counter.
     */
    private fun installA15WrapperFallback(
        module: XposedModule,
        loader: ClassLoader,
        remoteInputView: Class<*>,
    ) {
        val wrapperInjector = runCatching { Class.forName(WRAPPER_INJECTOR, true, loader) }.getOrNull()
        val isNative = wrapperInjector?.declaredMethods?.firstOrNull {
            it.name == "isNativeNotificationViewWrapper" &&
                Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 1
        }
        if (isNative == null) {
            missingParts.add("injector")
            log(module) { "RemoteInputViewInjectorImp and NotificationViewWrapperInjector absent on this ROM" }
            return
        }
        module.profiledHook(OWNER, isNative).intercept { chain ->
            if (enabled && forceMiuiStyleDepth > 0 && Looper.myLooper() == Looper.getMainLooper()) {
                return@intercept false
            }
            chain.proceed()
        }
        runCatching { module.deoptimize(isNative) }

        val focusScale = runCatching {
            remoteInputView.getDeclaredMethod("setFocusAnimationScaleY", Float::class.javaPrimitiveType)
        }.getOrNull()
        if (focusScale != null) {
            module.profiledHook(OWNER, focusScale).intercept { chain ->
                withForceMiuiStyle(chain.thisObject as? View) { chain.proceed() }
            }
            runCatching { module.deoptimize(focusScale) }
        } else {
            missingParts.add("setFocusAnimationScaleY")
        }

        val topMargin = runCatching {
            remoteInputView.getDeclaredMethod("setTopMargin", Int::class.javaPrimitiveType)
        }.getOrNull()
        if (topMargin != null) {
            module.profiledHook(OWNER, topMargin).intercept { chain ->
                withForceMiuiStyle(chain.thisObject as? View) { chain.proceed() }
            }
            runCatching { module.deoptimize(topMargin) }
        } else {
            missingParts.add("setTopMargin")
        }

        val candidates = linkedSetOf<Class<*>>().apply {
            runCatching { addAll(remoteInputView.declaredClasses) }
            for (i in 1..15) {
                runCatching { add(Class.forName("$REMOTE_INPUT_VIEW\$$i", false, loader)) }
            }
        }
        val fadeTarget = ReplyBoxTags.findFadeOutListener(remoteInputView, candidates)
        if (fadeTarget != null) {
            for (method in fadeTarget.onAnimationEndMethods) {
                module.profiledHook(OWNER, method).intercept { chain ->
                    val owner = chain.thisObject?.let { runCatching { fadeTarget.ownerField.get(it) as? View }.getOrNull() }
                    withForceMiuiStyle(owner) { chain.proceed() }
                }
                runCatching { module.deoptimize(method) }
            }
        } else {
            missingParts.add("fade_listener")
        }

        for (name in listOf("getActionsContainerLayout", "setBackgroundTintColor")) {
            remoteInputView.declaredMethods.filter { it.name == name }.forEach {
                runCatching { module.deoptimize(it) }
            }
        }
        a15FallbackActive = true
        log(module) { "Installed Android 15 NotificationViewWrapperInjector fallback for RemoteInputView" }
    }

    /** The check is tiny, so compiled callers may carry a copy of it and would never reach the hook. */
    private fun deoptimizeStyleCallers(module: XposedModule, loader: ClassLoader, remoteInputView: Class<*>) {
        val callers = buildList {
            runCatching { addAll(remoteInputView.declaredMethods.filter { it.name in STYLE_CALLERS }) }
            for (i in 1..9) {
                runCatching {
                    val listener = Class.forName("$REMOTE_INPUT_VIEW\$$i", false, loader)
                    addAll(listener.declaredMethods.filter { it.name.startsWith("onAnimationEnd") })
                }
            }
        }
        callers.forEach { runCatching { module.deoptimize(it) } }
    }

    private fun readMiuiBackground(
        view: View,
        injectorField: Field?,
        miuiBgField: Field?,
        directMiuiBgField: Field?,
    ): Any? {
        if (injectorField != null && miuiBgField != null) {
            val injector = runCatching { injectorField.get(view) }.getOrNull()
            if (injector != null) return runCatching { miuiBgField.get(injector) }.getOrNull()
        }
        return directMiuiBgField?.let { runCatching { it.get(view) }.getOrNull() }
    }

    private fun resolveLayouts(inflater: LayoutInflater): IntArray? {
        val context = inflater.context ?: return null
        if (context.packageName != SYSTEMUI) return null
        cachedLayouts?.let { return if (it[0] == 0) null else it }
        val res = context.resources
        val aosp = res.getIdentifier("remote_input", "layout", SYSTEMUI)
        val miui = res.getIdentifier("miui_remote_input", "layout", SYSTEMUI)
        val ids = if (aosp != 0 && miui != 0) intArrayOf(aosp, miui) else intArrayOf(0, 0)
        if (ids[0] == 0) missingParts.add("miui_remote_input")
        cachedLayouts = ids
        return if (ids[0] == 0) null else ids
    }

    @SuppressLint("BlockedPrivateApi", "PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
    private fun hookCountPill(module: XposedModule) {
        val button = Class.forName("com.android.internal.widget.NotificationExpandButton")
        val pairs = arrayOf(
            ReplyBoxTags.findFieldOrNull(button, "mHighlightPillColor")
                ?: throw NoSuchFieldException("NotificationExpandButton.mHighlightPillColor"),
            ReplyBoxTags.findFieldOrNull(button, "mDefaultPillColor")
                ?: throw NoSuchFieldException("NotificationExpandButton.mDefaultPillColor"),
            ReplyBoxTags.findFieldOrNull(button, "mHighlightTextColor")
                ?: throw NoSuchFieldException("NotificationExpandButton.mHighlightTextColor"),
            ReplyBoxTags.findFieldOrNull(button, "mDefaultTextColor")
                ?: throw NoSuchFieldException("NotificationExpandButton.mDefaultTextColor"),
        )
        val update = button.getDeclaredMethod("updateColors")
        module.profiledHook(OWNER, update).intercept { chain ->
            if (enabled) {
                val self = chain.thisObject
                if (self != null) {
                    var i = 0
                    while (i < pairs.size) {
                        pairs[i].setInt(self, pairs[i + 1].getInt(self))
                        i += 2
                    }
                }
            }
            chain.proceed()
        }
    }
}
