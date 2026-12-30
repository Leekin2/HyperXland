package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.content.res.Resources
import android.service.notification.StatusBarNotification
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.leekin2.xhyperisland.core.data.ChannelAliases
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.IslandRtlTextHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.OpenCardHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.reply.ReplyAction
import io.github.leekin2.xhyperisland.xposed.message.IslandTime
import io.github.leekin2.xhyperisland.xposed.message.MarqueeDismissPolicy
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.MainRefresh
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.WeakHashMap
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Hook SystemUI 中超级岛大岛视图的 TextView，实现自定义跑马灯（文字横向滚动）效果。
 */
object MarqueeHook : BaseHook() {

    private const val TAG = "HyperIsland[Marquee]"
    private const val SELF_PKG = "io.github.leekin2.xhyperisland"
    private const val SYSTEM_UI_PKG = "com.android.systemui"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val EXTRA_SOURCE_PKG = "hyperisland_source_pkg"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"
    private const val DIRECT_PROXY_CHANNEL = IslandDispatchContract.CHANNEL_ID

    @Volatile
    var isReady: Boolean = false
        private set

    override fun getTag() = TAG

    private inline fun trace(message: () -> String) {
        log { "marquee-trace ${message()}" }
    }

    override fun onConfigChanged() {
        cachedSpeed = null
        cachedSpeedDensity = 0f
        cachedWhitelist = null
        refreshShown.schedule()
    }

    /** Any setting comes by here. A text goes on scrolling unless its own switch was turned off. */
    private val refreshShown = MainRefresh(TAG) {
        scrollerMap.forEach { (view, controller) ->
            controller.speedPxPerSec = getMarqueeSpeed(view)
        }
        islandMarqueeState.filterValues { it }.keys
            .filterNot { isMarqueeOn(targetPkg[it].orEmpty(), targetChannel[it].orEmpty()) }
            .forEach { island ->
                islandMarqueeState[island] = false
                // The session stays: without a time limit of its own, the island is only closed by it.
                traverseInternal(island, false)
            }
    }

    private val scrollerMap = WeakHashMap<TextView, MarqueeController>()
    private val observedViews = WeakHashMap<TextView, TextViewListeners>()
    private val islandMarqueeState = WeakHashMap<ViewGroup, Boolean>()
    private val islandAutoHideSessions = WeakHashMap<ViewGroup, IslandAutoHideSession>()
    private val updateSteps = IslandUpdateSteps<ViewGroup, Any>()
    private val forcedSingleLineMaxLines = WeakHashMap<TextView, Int>()
    private val targetNotifications = java.util.Collections.synchronizedMap(
        WeakHashMap<View, StatusBarNotification>(),
    )

    private data class IslandAutoHideSession(
        val islandKey: String,
        val targetLoops: Int,
        val overrideTimeout: Boolean,
        val timeoutMs: Long,
        val minStayMs: Long,
        val notification: StatusBarNotification?,
        val allowPostCardScrollGrace: Boolean = false,
        val startedAtMs: Long = SystemClock.elapsedRealtime(),
        val scrollingViews: WeakHashMap<TextView, Int> = WeakHashMap(),
        var fallbackRunnable: Runnable? = null,
        var fallbackGeneration: Long = 0L,
        var dismissed: Boolean = false,
        var loopsDone: Boolean = false,
        /** The text has passed; the island only stays for the card the user is reading. */
        var waitsForCard: Boolean = false,
        var sawCardOpenOnFallback: Boolean = false,
        var postCardGraceGranted: Boolean = false,
    )

    @Volatile private var cachedSpeed: Int? = null
    @Volatile private var cachedSpeedDensity: Float = 0f

    private data class TextViewListeners(
        val layoutListeners: ArrayList<View.OnLayoutChangeListener>,
        val attachStateListener: View.OnAttachStateChangeListener,
        val textWatcher: android.text.TextWatcher
    )

    private fun normalizeText(text: String): String {
        return text
            .replace(Regex("[\\n\\r\\t\\u00A0\\u200B\\uFEFF]+"), " ")
            .replace(Regex(" +"), " ")
            .trim()
    }

    private fun findBigIslandView(view: View): ViewGroup? {
        var p = view.parent
        while (p is ViewGroup) {
            if (islandMarqueeState.containsKey(p)) return p
            p = p.parent
        }
        return null
    }

    private fun isMarqueeEnabledFor(textView: TextView): Boolean {
        val island = findBigIslandView(textView)
        return island?.let { islandMarqueeState[it] } ?: false
    }

    private fun getMarqueeSpeed(view: View? = null): Int {
        val density = view?.resources?.displayMetrics?.density
            ?: Resources.getSystem().displayMetrics.density
        val cached = cachedSpeed
        if (cached != null && cachedSpeedDensity == density) return cached
        val defaultSpeed = FeatureDefaults.defaultMarqueeSpeedPx(density)
        return ConfigManager.getInt("pref_marquee_speed", defaultSpeed)
            .coerceIn(20, 500)
            .also {
                cachedSpeedDensity = density
                cachedSpeed = it
            }
    }

    private fun restoreMaxLines(textView: TextView) {
        val originalMaxLines = forcedSingleLineMaxLines.remove(textView)
        if (originalMaxLines != null) {
            textView.setSingleLine(false)
            textView.maxLines = originalMaxLines
        }
    }

    private fun resetIslandMarqueeState(island: ViewGroup) {
        islandAutoHideSessions.remove(island)?.let { session ->
            cancelFallback(island, session)
        }
        if (islandMarqueeState.containsKey(island)) {
            scrollerMap.keys.toList()
                .filter { findBigIslandView(it) === island }
                .forEach { stopMarquee(it) }
            observedViews.keys.toList()
                .filter { findBigIslandView(it) === island }
                .forEach { unobserveTextView(it) }
            forcedSingleLineMaxLines.keys.toList()
                .filter { findBigIslandView(it) === island }
                .forEach { restoreMaxLines(it) }
            islandMarqueeState.remove(island)
        }
        targetPkg.remove(island)
        targetChannel.remove(island)
        targetNotifications.remove(island)
        targetIslandKey.remove(island)?.let(ActiveIslandDismissHook::invalidate)
    }

    fun onNotificationRemoved(notification: StatusBarNotification) {
        val islands = synchronized(targetNotifications) {
            targetNotifications.entries
                .filter { sameNotification(it.value, notification) }
                .mapNotNull { it.key as? ViewGroup }
        }
        islands.forEach { island ->
            updateSteps.clear(island)
            resetIslandMarqueeState(island)
            targetNotifications.remove(island)
        }
    }

    private fun sameNotification(
        first: StatusBarNotification,
        second: StatusBarNotification,
    ): Boolean {
        return first.key == second.key &&
            first.postTime == second.postTime &&
            first.uid == second.uid &&
            first.id == second.id &&
            first.tag == second.tag
    }

    fun startMarquee(textView: TextView) {
        val fullText = textView.text?.toString() ?: ""
        val cleanText = normalizeText(fullText)
        if (cleanText.isEmpty()) {
            stopMarquee(textView)
            return
        }
        if (fullText != cleanText) {
            textView.text = cleanText
        }
        val measuredW = textView.paint.measureText(cleanText)
        val visibleW = resolveVisibleWidth(textView)
        val availableW = visibleW - textView.paddingLeft - textView.paddingRight
        val needMarquee = measuredW > availableW

        if (needMarquee && visibleW > 0) {
            // Only for a text that scrolls: changing and restoring a text that fits asks for a new
            // layout each time, which leads straight back here and never ends.
            if (textView.maxLines != 1) {
                if (!forcedSingleLineMaxLines.containsKey(textView)) {
                    forcedSingleLineMaxLines[textView] = textView.maxLines
                }
                textView.setSingleLine(true)
            }
            if (findBigIslandView(textView)?.let { islandAutoHideSessions[it] }?.loopsDone == true) {
                return
            }
            val speed = getMarqueeSpeed(textView)
            val controller = scrollerMap.getOrPut(textView) { MarqueeController(textView, speed) }
            controller.speedPxPerSec = speed
            controller.start()
        } else {
            stopMarquee(textView)
        }
    }

    fun stopMarquee(textView: TextView) {
        val controller = scrollerMap.remove(textView)
        controller?.stop()
        restoreMaxLines(textView)
        unregisterScrollingView(textView)
    }

    private fun resolveVisibleWidth(view: View): Int {
        var visibleW = if (view.width > 0) view.width else Int.MAX_VALUE
        var p = view.parent
        while (p is ViewGroup) {
            if (p.width > 0 && p.width < visibleW) visibleW = p.width
            p = p.parent
        }
        return if (visibleW == Int.MAX_VALUE) 0 else visibleW
    }

    fun traverseAndApplyMarquee(
        bigIslandView: ViewGroup,
        enabled: Boolean,
        autoHideLoops: Int = 0,
        overrideTimeout: Boolean = false,
        originalTimeoutSecs: Int = 5,
        minStaySecs: Int = 0,
        allowPostCardScrollGrace: Boolean = false,
    ) {
        val loops = if (enabled) autoHideLoops.coerceIn(0, 2) else 0
        val effectiveOverride = enabled && overrideTimeout && loops > 0
        val hasText = enabled && hasMarqueeText(bigIslandView)
        val sessionLoops = if (loops > 0 && !hasText && !effectiveOverride) 0 else loops
//        trace { "apply enabled=$enabled loops=$loops override=$effectiveOverride text=$hasText " +
//                "island=${System.identityHashCode(bigIslandView)}" }
        islandMarqueeState[bigIslandView] = enabled
        configureAutoHideSession(
            bigIslandView,
            sessionLoops,
            effectiveOverride,
            originalTimeoutSecs.coerceAtLeast(1) * 1000L,
            minStaySecs.coerceAtLeast(0) * 1000L,
            allowPostCardScrollGrace,
        )
        traverseInternal(bigIslandView, enabled)
    }

    private fun applyMarqueePlan(bigIslandView: ViewGroup, plan: MarqueeDismissPolicy.SessionPlan) {
        val loops = plan.autoHideLoops.coerceIn(0, 2)
        val effectiveOverride = plan.overrideTimeout && loops > 0
        val hasText = hasMarqueeText(bigIslandView)
        val sessionLoops = if (loops > 0 && !hasText && !effectiveOverride) 0 else loops
        islandMarqueeState[bigIslandView] = true
        configureAutoHideSession(
            island = bigIslandView,
            targetLoops = sessionLoops,
            overrideTimeout = effectiveOverride,
            timeoutMs = plan.fallbackTimeoutMs,
            minStayMs = plan.minStayMs,
            allowPostCardScrollGrace = plan.allowPostCardScrollGrace,
        )
        traverseInternal(bigIslandView, true)
    }

    private fun hasMarqueeText(view: View): Boolean {
        if (view is TextView) {
            return !isInExpandedView(view) && normalizeText(view.text?.toString().orEmpty()).isNotEmpty()
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasMarqueeText(view.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun configureAutoHideSession(
        island: ViewGroup,
        targetLoops: Int,
        overrideTimeout: Boolean,
        timeoutMs: Long,
        minStayMs: Long,
        allowPostCardScrollGrace: Boolean,
    ) {
        val islandKey = targetIslandKey[island].orEmpty()
        val current = islandAutoHideSessions[island]
        if (targetLoops <= 0) {
            current?.let {
                cancelFallback(island, it)
            }
            islandAutoHideSessions.remove(island)
            return
        }
        current?.let {
            cancelFallback(island, it)
        }
        val session = IslandAutoHideSession(
            islandKey = islandKey,
            targetLoops = targetLoops,
            overrideTimeout = overrideTimeout,
            timeoutMs = timeoutMs.coerceAtLeast(1_000L),
            minStayMs = minStayMs.coerceAtLeast(0L),
            notification = targetNotifications[island],
            allowPostCardScrollGrace = allowPostCardScrollGrace,
        )
        islandAutoHideSessions[island] = session
        trace { "create session island=${System.identityHashCode(island)} loops=$targetLoops override=$overrideTimeout timeout=${session.timeoutMs} minStay=${session.minStayMs} grace=$allowPostCardScrollGrace" }
        scheduleFallbackIfNeeded(island, session)
    }

    private fun cancelFallback(island: ViewGroup, session: IslandAutoHideSession) {
        session.fallbackRunnable?.let(island::removeCallbacks)
        session.fallbackRunnable = null
        session.fallbackGeneration++
    }

    private fun registerScrollingView(textView: TextView) {
        val island = findBigIslandView(textView) ?: return
        val session = islandAutoHideSessions[island] ?: return
        if (session.waitsForCard || session.loopsDone) return
        if (!session.scrollingViews.containsKey(textView)) {
            session.scrollingViews[textView] = 0
        }
        trace { "register view=${System.identityHashCode(textView)} island=${System.identityHashCode(island)}" }
        cancelFallback(island, session)
    }

    private fun unregisterScrollingView(textView: TextView) {
        val island = findBigIslandView(textView)
        if (island != null) {
            val session = islandAutoHideSessions[island]
            if (session != null && session.scrollingViews.remove(textView) != null) {
                trace { "unregister view=${System.identityHashCode(textView)} island=${System.identityHashCode(island)}" }
                scheduleFallbackIfNeeded(island, session)
            }
            return
        }
        // View detached 后已经没有父链，无法通过 findBigIslandView 找到原岛。
        // 从所有会话中清理，避免 override timeout 永远等待一个已移除的 TextView。
        islandAutoHideSessions.forEach { (candidateIsland, session) ->
            if (session.scrollingViews.remove(textView) != null) {
                trace { "unregister detached view=${System.identityHashCode(textView)} island=${System.identityHashCode(candidateIsland)}" }
                scheduleFallbackIfNeeded(candidateIsland, session)
            }
        }
    }

    private fun onLoopCompleted(textView: TextView, completedLoops: Int) {
        val island = findBigIslandView(textView) ?: return
        val session = islandAutoHideSessions[island] ?: return
        if (!session.scrollingViews.containsKey(textView)) return
        session.scrollingViews[textView] = completedLoops
        val shouldDismiss = if (session.overrideTimeout) {
            session.scrollingViews.isNotEmpty() &&
                session.scrollingViews.values.all { it >= session.targetLoops }
        } else {
            completedLoops >= session.targetLoops
        }
        if (shouldDismiss) {
            val remaining = if (session.minStayMs > 0L) {
                session.minStayMs - (SystemClock.elapsedRealtime() - session.startedAtMs)
            } else {
                0L
            }
            if (remaining > 0L) {
                session.loopsDone = true
                trace { "loop done, wait ${remaining}ms island=${System.identityHashCode(island)}" }
                scheduleMinStayDismiss(island, session, remaining)
            } else {
                trace { "loop dismiss island=${System.identityHashCode(island)} loops=$completedLoops" }
                dismissIsland(island, session)
            }
        }
    }

    private fun scheduleMinStayDismiss(island: ViewGroup, session: IslandAutoHideSession, delayMs: Long) {
        if (session.dismissed) return
        cancelFallback(island, session)
        val generation = session.fallbackGeneration
        val islandRef = WeakReference(island)
        val runnable = Runnable {
            safely(TAG) {
                if (session.fallbackGeneration != generation) return@safely
                session.fallbackRunnable = null
                val activeIsland = islandRef.get() ?: return@safely
                if (islandAutoHideSessions[activeIsland] === session) {
                    dismissIsland(activeIsland, session)
                }
            }
        }
        session.fallbackRunnable = runnable
        island.postDelayed(runnable, delayMs.coerceAtLeast(0L))
    }

    private fun scheduleFallbackIfNeeded(island: ViewGroup, session: IslandAutoHideSession) {
        if (!session.overrideTimeout || session.dismissed || session.scrollingViews.isNotEmpty() ||
            session.fallbackRunnable != null) return
        val elapsed = SystemClock.elapsedRealtime() - session.startedAtMs
        scheduleFallbackCheck(island, session, (session.timeoutMs - elapsed).coerceAtLeast(0L))
    }

    private fun scheduleFallbackCheck(island: ViewGroup, session: IslandAutoHideSession, delayMs: Long) {
        if (session.dismissed) return
        cancelFallback(island, session)
        val generation = session.fallbackGeneration
        val islandRef = WeakReference(island)
        val runnable = Runnable {
            safely(TAG) {
                if (session.fallbackGeneration != generation) return@safely
                session.fallbackRunnable = null
                val activeIsland = islandRef.get() ?: return@safely
                if (islandAutoHideSessions[activeIsland] !== session) return@safely
                handleFallbackFire(activeIsland, session)
            }
        }
        session.fallbackRunnable = runnable
        island.postDelayed(runnable, delayMs.coerceAtLeast(0L))
    }

    private fun handleFallbackFire(island: ViewGroup, session: IslandAutoHideSession) {
        val key = targetIslandKey[island] ?: session.islandKey.takeIf { it.isNotBlank() }
        val cardOpen = key != null && OpenCardHook.holds(key)
        trace { "fallback fire island=${System.identityHashCode(island)} views=${session.scrollingViews.size} cardOpen=$cardOpen" }
        when (
            val action = MarqueeDismissPolicy.onFallbackTriggered(
                cardOpen = cardOpen,
                hasActiveScrollingViews = session.scrollingViews.isNotEmpty(),
                loopsCompleted = session.loopsDone,
                allowPostCardScrollGrace = session.allowPostCardScrollGrace,
                sawCardOpenBeforeFallback = session.sawCardOpenOnFallback,
                postCardGraceGranted = session.postCardGraceGranted,
                recheckMs = OpenCardHook.RECHECK_MS,
            )
        ) {
            MarqueeDismissPolicy.FallbackAction.KeepScrolling -> Unit
            MarqueeDismissPolicy.FallbackAction.DismissNow -> dismissIsland(island, session)
            is MarqueeDismissPolicy.FallbackAction.WaitForCardLocked -> dismissLater(island, session)
            is MarqueeDismissPolicy.FallbackAction.DeferWhileCardOpenUnlocked -> {
                session.sawCardOpenOnFallback = true
                // Intentionally do NOT set session.waitsForCard so marquee can start after card collapses.
                scheduleFallbackCheck(island, session, action.recheckMs)
            }
            is MarqueeDismissPolicy.FallbackAction.GrantPostCardGrace -> {
                session.postCardGraceGranted = true
                scheduleFallbackCheck(island, session, action.graceMs)
            }
        }
    }

    private fun dismissIsland(island: ViewGroup, session: IslandAutoHideSession) {
        if (session.dismissed) return
        val key = targetIslandKey[island] ?: session.islandKey.takeIf { it.isNotBlank() }
        if (key == null) {
            trace { "dismiss aborted: no island key island=${System.identityHashCode(island)}" }
            return
        }
        if (OpenCardHook.holds(key)) {
            dismissLater(island, session)
            return
        }
        session.dismissed = true
        cancelFallback(island, session)
        ActiveIslandDismissHook.dismiss(key, session.notification)
        // A separate island carries the key of its own notification; the card belongs to the original one.
        val sourceKey = session.notification?.notification?.extras?.getString(IslandDispatchContract.EXTRA_SOURCE_KEY)
        ReplyAction.onCardClosed(sourceKey ?: key)
    }

    /** The card of this island is open: ask again until the user has closed it. */
    private fun dismissLater(island: ViewGroup, session: IslandAutoHideSession) {
        session.waitsForCard = true
        cancelFallback(island, session)
        val generation = session.fallbackGeneration
        val islandRef = WeakReference(island)
        val runnable = Runnable {
            safely(TAG) {
                if (session.fallbackGeneration != generation) return@safely
                session.fallbackRunnable = null
                val activeIsland = islandRef.get() ?: return@safely
                if (islandAutoHideSessions[activeIsland] === session) dismissIsland(activeIsland, session)
            }
        }
        session.fallbackRunnable = runnable
        island.postDelayed(runnable, OpenCardHook.RECHECK_MS)
    }

    private fun isInExpandedView(view: View): Boolean {
        var p: View? = view
        while (p != null) {
            val className = p.javaClass.simpleName
            if (className.contains("DynamicIslandExpandedView") || 
                className.contains("ExpandedView")) {
                return true
            }
            p = if (p.parent is View) p.parent as View else null
        }
        return false
    }

    private fun traverseInternal(view: View, enabled: Boolean) {
        if (view is TextView) {
            if (isInExpandedView(view)) return
            if (enabled) {
                observeTextView(view)
                startMarquee(view)
            } else {
                unobserveTextView(view)
                stopMarquee(view)
            }
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                traverseInternal(view.getChildAt(i), enabled)
            }
        }
    }

    private fun observeTextView(view: TextView) {
        if (observedViews.containsKey(view)) return

        val listeners = ArrayList<View.OnLayoutChangeListener>()
        val layoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            safely(TAG) {
                val tv = v as TextView
                if (isInExpandedView(tv)) return@safely
                tv.post {
                    safely(TAG) {
                        if (isMarqueeEnabledFor(tv)) startMarquee(tv)
                        else stopMarquee(tv)
                    }
                }
            }
        }
        listeners.add(layoutListener)
        view.addOnLayoutChangeListener(layoutListener)

        val textWatcher = object : android.text.TextWatcher {
            private val viewRef = WeakReference(view)

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                safely(TAG) {
                    val textView = viewRef.get() ?: return@safely
                    if (isInExpandedView(textView)) return@safely
                    textView.post {
                        safely(TAG) {
                            val attachedView = viewRef.get() ?: return@safely
                            if (isMarqueeEnabledFor(attachedView)) startMarquee(attachedView)
                            else stopMarquee(attachedView)
                        }
                    }
                }
            }
        }
        view.addTextChangedListener(textWatcher)
        val attachStateListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}

            override fun onViewDetachedFromWindow(v: View) {
                safely(TAG) {
                    (v as? TextView)?.let {
                        unobserveTextView(it)
                        stopMarquee(it)
                    }
                }
            }
        }
        view.addOnAttachStateChangeListener(attachStateListener)
        observedViews[view] = TextViewListeners(listeners, attachStateListener, textWatcher)
    }

    private fun unobserveTextView(view: TextView) {
        val listeners = observedViews.remove(view) ?: return
        listeners.layoutListeners.forEach { view.removeOnLayoutChangeListener(it) }
        view.removeOnAttachStateChangeListener(listeners.attachStateListener)
        view.removeTextChangedListener(listeners.textWatcher)
    }

    private val hookedClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val targetPkg = java.util.Collections.synchronizedMap(WeakHashMap<View, String>())
    private val targetChannel = java.util.Collections.synchronizedMap(WeakHashMap<View, String>())
    private val targetIslandKey = java.util.Collections.synchronizedMap(WeakHashMap<View, String>())
    @Volatile private var cachedWhitelist: Map<String, Set<String>>? = null
    private val directProxyExpireAt =
        java.util.Collections.synchronizedMap(mutableMapOf<String, Long>())

    fun markDirectProxyPosted(pkg: String, channelId: String) {
        if (pkg.isBlank()) return
        val safeChannel = channelId.ifBlank { "toast" }
        val key = "$pkg#$safeChannel"
        directProxyExpireAt[key] = SystemClock.elapsedRealtime() + 10_000L
    }

    private fun takeRecentDirectProxySource(): Pair<String, String>? {
        val now = SystemClock.elapsedRealtime()
        val newest = synchronized(directProxyExpireAt) {
            directProxyExpireAt.values.removeAll { it <= now }
            directProxyExpireAt.entries.filter { !it.key.startsWith('#') }.maxByOrNull { it.value }?.key
        } ?: return null
        return newest.substringBefore('#') to newest.substringAfter('#')
    }

    /** A counter shows a fixed number, so nothing scrolls there and its island closes on its own. */
    private fun isMarqueeOn(pkg: String, channelId: String): Boolean {
        val toast = channelId == "toast"
        val counter = !toast && ConfigManager.getString(
            "pref_channel_template_${pkg}_$channelId",
            "notification_island",
        ) == "notification_count_island"
        if (counter) return false
        val key = if (toast) "pref_toast_marquee_$pkg" else "pref_channel_marquee_${pkg}_$channelId"
        return when (ConfigManager.getString(key, "default")) {
            "on" -> true
            "off" -> false
            else -> ConfigManager.getBoolean("pref_default_marquee", FeatureDefaults.DEFAULT_MARQUEE)
        }
    }

    private fun loadWhitelist(): Map<String, Set<String>> {
        cachedWhitelist?.let { return it }
        val csv = ConfigManager.getString("pref_generic_whitelist")
        val map = csv.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .associate { pkg ->
                val channelCsv = ConfigManager.getString("pref_channels_$pkg")
                val channels = if (channelCsv.isBlank()) emptySet()
                else channelCsv.split(",").filter { it.isNotBlank() }.toSet()
                pkg to channels
            }
        if (map.isNotEmpty()) cachedWhitelist = map
        return map
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookDynamicClassLoaders(module)
    }

    private fun hookContentViewClasses(module: XposedModule, classLoader: ClassLoader) {
        // 按 ClassLoader identityHashCode 去重
        if (!hookedClassLoaders.add(System.identityHashCode(classLoader))) return
        val classNames = arrayOf(
            "miui.systemui.dynamicisland.window.content.DynamicIslandContentView"
        )
        for (className in classNames) {
            try {
                val clazz = classLoader.loadClass(className)
                val updateMethod = clazz.declaredMethods.firstOrNull { it.name == "updateBigIslandView" }
                if (updateMethod != null) {
                    val expectsBooleanResult = updateMethod.returnType != Void.TYPE
                    module.profiledHook("MarqueeHook", updateMethod).intercept { chain ->
                        val islandView = chain.thisObject as? ViewGroup
                        val arg0Data = chain.args.getOrNull(0)
                        val continuation = if (chain.args.size >= 3) chain.args[2] else null
                        val (resumeOwner, isResumeCont) = inspectContinuation(continuation)
                        val invocation = islandView?.let { view ->
                            updateSteps.onEnter(
                                view = view,
                                arg0Data = arg0Data,
                                continuation = continuation,
                                resumeOwnerContinuation = resumeOwner,
                                isResumeContinuation = isResumeCont,
                            ).also { inv ->
                                if (inv.shouldResetBeforeProceed) {
                                    resetIslandMarqueeState(view)
                                }
                            }
                        }
                        val result = try {
                            chain.proceed()
                        } catch (t: Throwable) {
                            if (islandView != null && invocation != null) {
                                updateSteps.onError(islandView, invocation)
                            }
                            throw t
                        }
                        try {
                            if (islandView == null || invocation == null) return@intercept result
                            val completion = updateSteps.onExit(
                                view = islandView,
                                invocation = invocation,
                                result = result,
                                expectsBooleanResult = expectsBooleanResult,
                                fallbackCurrentData = { readCurrentIslandData(islandView) },
                            )
                            if (completion.kind != IslandUpdateSteps.OutcomeKind.APPLY) {
                                return@intercept result
                            }
                            val islandData = completion.data ?: return@intercept result
                            var pkgName = ""
                            var channelId = ""
                            var islandKey = ""
                            var isOngoing = false
                            var isOwned = false
                            var textStaySecs = 0
                            var keepUntilRead = false
                            var autoExpand = false
                            var autoExpandMarquee = false
                            var autoExpandCardSecs = 0
                            try {
                                islandKey = islandData.javaClass.getMethod("getKey")
                                    .invoke(islandData) as? String ?: ""
                                val getExtrasMethod = islandData.javaClass.getMethod("getExtras")
                                val extras = getExtrasMethod.invoke(islandData) as? android.os.Bundle
                                val sbn = extras?.getParcelable("miui.sbn", StatusBarNotification::class.java)
                                val notifExtras = sbn?.notification?.extras
                                val owner = notifExtras?.getString(EXTRA_OWNER)
                                    ?: extras?.getString(EXTRA_OWNER)
                                val sourcePkg = (notifExtras?.getString(EXTRA_SOURCE_PKG)
                                    ?: extras?.getString(EXTRA_SOURCE_PKG))
                                    ?.trim()
                                    .orEmpty()
                                isOwned = owner == OWNER_MARKER || sourcePkg.isNotEmpty()
                                if (!isOwned) return@intercept result
                                pkgName = sbn?.packageName ?: ""
                                channelId = sbn?.notification?.channelId ?: ""
                                val sourceChannel = (notifExtras?.getString("hyperisland_source_channel")
                                    ?: extras?.getString("hyperisland_source_channel")
                                    ?: notifExtras?.getString("hyperisland_channel_id")
                                    ?: extras?.getString("hyperisland_channel_id"))
                                    ?.trim()
                                    .orEmpty()
                                if (sourcePkg.isNotEmpty()) {
                                    pkgName = sourcePkg
                                    channelId = sourceChannel.ifEmpty {
                                        if (channelId.isNotEmpty()) channelId else "toast"
                                    }
                                } else if (
                                    (pkgName == SELF_PKG || pkgName == SYSTEM_UI_PKG) &&
                                        channelId == DIRECT_PROXY_CHANNEL
                                ) {
                                    val recent = takeRecentDirectProxySource()
                                    if (recent != null) {
                                        pkgName = recent.first
                                        channelId = recent.second
                                    }
                                } else if (sourceChannel.isNotEmpty()) {
                                    channelId = sourceChannel
                                }
                                textStaySecs = (notifExtras?.getInt(IslandTime.EXTRA_TEXT_STAY_SECS, 0) ?: 0)
                                    .takeIf { it > 0 }
                                    ?: (extras?.getInt(IslandTime.EXTRA_TEXT_STAY_SECS, 0) ?: 0)
                                        .coerceAtLeast(0)
                                keepUntilRead = (notifExtras?.getBoolean(IslandTime.EXTRA_KEEP_UNTIL_READ, false) == true) ||
                                    (extras?.getBoolean(IslandTime.EXTRA_KEEP_UNTIL_READ, false) == true)
                                autoExpand = (notifExtras?.getBoolean(IslandTime.EXTRA_AUTO_EXPAND, false) == true) ||
                                    (extras?.getBoolean(IslandTime.EXTRA_AUTO_EXPAND, false) == true)
                                autoExpandMarquee = (notifExtras?.getBoolean(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE, false) == true) ||
                                    (extras?.getBoolean(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE, false) == true)
                                autoExpandCardSecs = (notifExtras?.getInt(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS, 0) ?: 0)
                                    .takeIf { it > 0 }
                                    ?: (extras?.getInt(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS, 0) ?: 0)
                                        .coerceAtLeast(0)
                                isOngoing = (sbn?.notification?.flags ?: 0) and android.app.Notification.FLAG_ONGOING_EVENT != 0
                                if (sbn != null) targetNotifications[islandView] = sbn
                                targetPkg[islandView] = pkgName
                                targetChannel[islandView] = channelId
                                if (islandKey.isNotEmpty()) {
                                    val notificationKey = sbn?.key
                                    targetIslandKey[islandView] = notificationKey ?: islandKey
                                }
                            } catch (_: Exception) {}
                            // Never touch foreign islands; prior state on a recycled view was already cleared above.
                            if (!isOwned || pkgName.isEmpty()) return@intercept result

                            val isToastSource = channelId == "toast"
                            if (!isToastSource) {
                                val whitelist = loadWhitelist()
                                val allowedChannels = whitelist[pkgName]
                                if (allowedChannels == null) {
                                    return@intercept result
                                }

                                if (allowedChannels.isNotEmpty() && channelId.isEmpty()) {
                                    return@intercept result
                                }

                                if (allowedChannels.isNotEmpty() && channelId.isNotEmpty() && channelId !in allowedChannels) {
                                    val alias = ChannelAliases.match(pkgName, channelId, allowedChannels)
                                    if (alias != null) {
                                        channelId = alias
                                        targetChannel[islandView] = channelId
                                    } else {
                                        return@intercept result
                                    }
                                }
                            }

                            val enabled = isMarqueeOn(pkgName, channelId)
                            if (!enabled || isOngoing) {
                                return@intercept result
                            }

                            val configuredAutoHideLoops = if (keepUntilRead || autoExpand || autoExpandMarquee || textStaySecs > 0) {
                                0
                            } else {
                                val effectiveAutoHide = if (isToastSource) {
                                    val autoHideRaw = ConfigManager.getString(
                                        "pref_toast_marquee_auto_hide_$pkgName",
                                        "default"
                                    )
                                    val defaultAutoHideRaw = ConfigManager.getString(
                                        "pref_default_marquee_auto_hide",
                                        "off"
                                    )
                                    if (autoHideRaw == "default") defaultAutoHideRaw else autoHideRaw
                                } else {
                                    val autoHideRaw = ConfigManager.getString(
                                        "pref_channel_marquee_auto_hide_${pkgName}_${channelId}",
                                        "default"
                                    )
                                    val defaultAutoHideRaw = ConfigManager.getString(
                                        "pref_default_marquee_auto_hide",
                                        "off"
                                    )
                                    if (autoHideRaw == "default") defaultAutoHideRaw else autoHideRaw
                                }
                                effectiveAutoHide
                                    .removeSuffix("_override")
                                    .toIntOrNull()
                                    ?.coerceIn(1, 2)
                                    ?: 0
                            }
                            val originalTimeoutSecs = resolveMessageTimeoutSecs(pkgName, channelId, isToastSource)
                            val plan = MarqueeDismissPolicy.planSession(
                                keepUntilRead = keepUntilRead,
                                autoExpand = autoExpand,
                                autoExpandMarquee = autoExpandMarquee,
                                autoExpandCardSecs = autoExpandCardSecs,
                                textStaySecs = textStaySecs,
                                configuredAutoHideLoops = configuredAutoHideLoops,
                                originalTimeoutSecs = originalTimeoutSecs,
                            )
                            applyMarqueePlan(islandView, plan)
                        } catch (e: Exception) {
                            logError("Error in updateBigIslandView hook: ${e.brief()}")
                        }
                        result
                    }
                    isReady = true
                    module.log { "Hooked updateBigIslandView on $className (classLoader=${System.identityHashCode(classLoader)})" }
                }
            } catch (_: Exception) {}
        }
    }

    private fun resolveMessageTimeoutSecs(pkgName: String, channelId: String, isToastSource: Boolean): Int {
        if (isToastSource) {
            val rawTimeout = ConfigManager.getString("pref_toast_timeout_$pkgName", "default")
            return if (rawTimeout == "default") {
                ConfigManager.getInt("pref_default_timeout", 5).coerceAtLeast(1)
            } else {
                rawTimeout.toIntOrNull()?.coerceAtLeast(1) ?: 5
            }
        }
        val rawChannelTimeout = ConfigManager.getString("pref_channel_timeout_${pkgName}_${channelId}", "default")
        if (rawChannelTimeout != "default") {
            return rawChannelTimeout.toIntOrNull()?.coerceAtLeast(1) ?: 5
        }
        val rawAppTimeout = ConfigManager.getString("pref_app_timeout_$pkgName", "default")
        if (rawAppTimeout != "default") {
            return rawAppTimeout.toIntOrNull()?.coerceAtLeast(1) ?: 5
        }
        return ConfigManager.getInt("pref_default_timeout", 5).coerceAtLeast(1)
    }

    private fun readCurrentIslandData(islandView: ViewGroup): Any? = runCatching {
        islandView.javaClass.getMethod("getCurrentIslandData").invoke(islandView)
    }.getOrNull()

    /**
     * Identifies whether a suspend continuation is resuming this very call: `invokeSuspend` sets the
     * sign bit of `label` right before it. A caller waiting for a fresh call has a positive label.
     * Also resolves its parent caller continuation via BaseContinuationImpl.getCompletion/completion.
     */
    private fun inspectContinuation(continuation: Any?): Pair<Any?, Boolean> {
        if (continuation == null) return null to false
        var label = 0
        var c: Class<*>? = continuation.javaClass
        while (c != null && c != Any::class.java) {
            val f = runCatching { c.getDeclaredField("label") }.getOrNull()
            if (f != null) {
                label = runCatching {
                    f.isAccessible = true
                    f.getInt(continuation)
                }.getOrDefault(0)
                break
            }
            c = c.superclass
        }
        val owner = runCatching {
            continuation.javaClass.getMethod("getCompletion").invoke(continuation)
        }.getOrNull() ?: run {
            var ownerFieldValue: Any? = null
            var cur: Class<*>? = continuation.javaClass
            while (cur != null && cur != Any::class.java) {
                val f = runCatching { cur.getDeclaredField("completion") }.getOrNull()
                if (f != null) {
                    ownerFieldValue = runCatching {
                        f.isAccessible = true
                        f.get(continuation)
                    }.getOrNull()
                    break
                }
                cur = cur.superclass
            }
            ownerFieldValue
        }
        val isResume = label < 0 || continuation.javaClass.name.contains("updateBigIslandView\$")
        return owner to isResume
    }

    private fun hookDynamicClassLoaders(module: XposedModule) {
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { cl ->
            hookContentViewClasses(module, cl)
        }
    }

    class MarqueeController(
        view: TextView,
        var speedPxPerSec: Int = 100,
        private val delayMs: Int = 1500
    ) : Choreographer.FrameCallback {

        private companion object {
            const val PAUSE_AT_END_MS = 1000
            /** After a stall the text goes on from where it was instead of jumping. */
            const val MAX_FRAME_SECONDS = 0.1f
        }

        private var currentScrollX = 0f
        private var isRunning = false
        private var startTimeNanos = 0L
        private var lastFrameTimeNanos = 0L
        private var hiddenSinceNanos = 0L
        private val choreographer = Choreographer.getInstance()
        private val viewRef = WeakReference(view)
        private var state = 0
        private var currentText = ""
        private var rightToLeft = false
        private var completedLoops = 0
        private var pace = 0f
        private var activePassSecs = 0f
        private var cachedMaxScrollText: String? = null
        private var cachedMaxScrollAvailableW = -1
        private var cachedMaxScrollTextSize = -1f
        private var cachedMaxScroll = 0f
        private var cachedIslandRef: WeakReference<ViewGroup>? = null

        private fun resolveIsland(view: TextView): ViewGroup? {
            val cached = cachedIslandRef?.get()
            if (cached != null && islandMarqueeState.containsKey(cached)) return cached
            return findBigIslandView(view).also { island ->
                cachedIslandRef = island?.let(::WeakReference)
            }
        }

        fun start() {
            val view = viewRef.get() ?: return
            cachedIslandRef = findBigIslandView(view)?.let(::WeakReference)
            val textNow = normalizeText(view.text.toString())
            registerScrollingView(view)
            if (isRunning && currentText == textNow) return
            currentText = textNow
            cachedMaxScrollText = null
            rightToLeft = IslandRtlTextHook.isRtlLeading(textNow)
            isRunning = true
            currentScrollX = 0f
            state = 0
            completedLoops = 0
            activePassSecs = 0f
            startTimeNanos = 0L
            hiddenSinceNanos = 0L
            choreographer.removeFrameCallback(this)
            choreographer.postFrameCallback(this)
        }

        fun stop() {
            isRunning = false
            choreographer.removeFrameCallback(this)
            viewRef.get()?.let { show(it, 0f) }
        }

        private fun show(view: TextView, passed: Float) {
            val layout = view.layout
            val start = if (layout == null) 0 else scrollStart(
                rightToLeft = rightToLeft,
                layoutWidth = layout.width,
                viewWidth = view.width - view.compoundPaddingLeft - view.compoundPaddingRight,
                lineLeft = { layout.getLineLeft(0) },
                lineRight = { layout.getLineRight(0) },
            )
            view.scrollTo(scrollPosition(start, passed, rightToLeft), 0)
        }

        private fun getRealMaxScroll(): Float {
            val view = viewRef.get() ?: return 0f
            var visibleW = if (view.width > 0) view.width else Int.MAX_VALUE
            var p = view.parent
            while (p is ViewGroup) {
                if (p.width > 0 && p.width < visibleW) visibleW = p.width
                p = p.parent
            }
            if (visibleW == Int.MAX_VALUE) visibleW = 0
            val availableW = visibleW - view.paddingLeft - view.paddingRight
            val textSize = view.textSize
            if (cachedMaxScrollText == currentText &&
                cachedMaxScrollAvailableW == availableW &&
                cachedMaxScrollTextSize == textSize
            ) {
                return cachedMaxScroll
            }
            val textWidth = view.paint.measureText(currentText)
            cachedMaxScrollText = currentText
            cachedMaxScrollAvailableW = availableW
            cachedMaxScrollTextSize = textSize
            cachedMaxScroll = kotlin.math.max(0f, textWidth - availableW.toFloat())
            return cachedMaxScroll
        }

        override fun doFrame(frameTimeNanos: Long) {
            safely(TAG) {
                if (!isRunning) return@safely
                val view = viewRef.get()
                if (view == null) {
                    stop()
                    return@safely
                }
                if (!view.isAttachedToWindow) {
                    unregisterScrollingView(view)
                    stop()
                    return@safely
                }
                // A hidden island (its card is open, the screen is off, its window is not up yet) pauses and
                // goes on from the same place; giving it up would close the island before it was read.
                val shown = view.isShown && view.windowVisibility == View.VISIBLE
                val wasHidden = hiddenSinceNanos != 0L
                if ((!shown || wasHidden) && startTimeNanos != 0L) {
                    startTimeNanos += frameTimeNanos - lastFrameTimeNanos
                    lastFrameTimeNanos = frameTimeNanos
                }
                if (!shown) {
                    if (!wasHidden) hiddenSinceNanos = frameTimeNanos
                    if (findBigIslandView(view)?.let { islandAutoHideSessions[it] }?.dismissed == true) {
                        stop()
                        return@safely
                    }
                    val hiddenMs = (frameTimeNanos - hiddenSinceNanos) / 1_000_000L
                    choreographer.postFrameCallbackDelayed(this, hiddenMarqueePollMs(hiddenMs))
                    return@safely
                }
                hiddenSinceNanos = 0L
                if (startTimeNanos == 0L) {
                    startTimeNanos = frameTimeNanos
                    lastFrameTimeNanos = frameTimeNanos
                }
                val maxScroll = getRealMaxScroll()
                if (maxScroll <= 0) {
                    unregisterScrollingView(view)
                    stop()
                    return@safely
                }

                val elapsedMs = (frameTimeNanos - startTimeNanos) / 1_000_000
                when (state) {
                    0 -> if (elapsedMs >= delayMs) {
                        state = 1
                        activePassSecs = delayMs / 1_000f
                        lastFrameTimeNanos = frameTimeNanos
                        cachedIslandRef = findBigIslandView(view)?.let(::WeakReference)
                        val islandWaits = cachedIslandRef?.get()
                            ?.let { islandAutoHideSessions[it] }?.overrideTimeout == true
                        pace = scrollPace(speedPxPerSec, maxScroll, islandWaits)
                    }
                    1 -> {
                        val dtSec = ((frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f)
                            .coerceAtMost(MAX_FRAME_SECONDS)
                        activePassSecs += dtSec
                        val islandWaits = resolveIsland(view)
                            ?.let { islandAutoHideSessions[it] }?.overrideTimeout == true
                        pace = scrollPace(speedPxPerSec, maxScroll, islandWaits)
                        currentScrollX += pace * dtSec
                        if (currentScrollX >= maxScroll) {
                            currentScrollX = maxScroll
                            state = 2
                            startTimeNanos = frameTimeNanos
                            show(view, currentScrollX)
                        } else if (hasExceededWaitingPassCap((activePassSecs * 1_000f).toLong(), islandWaits)) {
                            completedLoops += 1
                            onLoopCompleted(view, completedLoops)
                            val island = findBigIslandView(view)
                            val session = island?.let { islandAutoHideSessions[it] }
                            if (session?.dismissed == true || session?.loopsDone == true) {
                                stop()
                                return@safely
                            }
                            currentScrollX = 0f
                            show(view, 0f)
                            state = 0
                            activePassSecs = 0f
                            startTimeNanos = frameTimeNanos
                        } else {
                            show(view, currentScrollX)
                        }
                    }
                    2 -> if (elapsedMs > PAUSE_AT_END_MS) {
                        completedLoops += 1
                        onLoopCompleted(view, completedLoops)
                        val island = findBigIslandView(view)
                        val session = island?.let { islandAutoHideSessions[it] }
                        if (session?.dismissed == true || session?.loopsDone == true) {
                            stop()
                            return@safely
                        }
                        currentScrollX = 0f
                        show(view, 0f)
                        state = 0
                        activePassSecs = 0f
                        startTimeNanos = frameTimeNanos
                    }
                }
                lastFrameTimeNanos = frameTimeNanos
                val nextDelayMs = marqueeNextFrameDelayMs(
                    state = state,
                    elapsedMs = (frameTimeNanos - startTimeNanos) / 1_000_000L,
                    startDelayMs = delayMs.toLong(),
                    endPauseMs = PAUSE_AT_END_MS.toLong(),
                )
                if (nextDelayMs <= 0L) {
                    choreographer.postFrameCallback(this)
                } else {
                    choreographer.postFrameCallbackDelayed(this, nextDelayMs)
                }
            }
        }
    }
}
