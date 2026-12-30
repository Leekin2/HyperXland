package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.view.View
import android.view.ViewGroup
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap

/**
 * Hides status bar visuals using `View.setTransitionAlpha(0f)` (API 29+) while keeping touch
 * handling (shade/CC swipe-down), Super Island visibility, System UI animations (`View.mAlpha` /
 * Folme / `withEndAction`), and privacy indicators (`mPrivacyArea` / `mPrivacyContainer` /
 * `mHomePrivacyContainer`) completely untouched.
 *
 * Because `transitionAlpha` multiplies independently with `View.mAlpha` inside `RenderNode`,
 * System UI's show/hide/clock/privacy/keyguard animations never reveal hidden items and turning
 * the setting off simply restores `transitionAlpha = 1f` with zero alpha state tracking.
 */
object HideStatusBarHook : BaseHook() {

    private const val TAG = "HyperIsland[HideStatusBar]"
    internal const val PREF_ENABLED = "pref_hide_status_bar"
    internal const val PREF_LOCKSCREEN = "pref_hide_status_bar_lockscreen"

    private const val PHONE_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView"
    private const val KEYGUARD_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.MiuiKeyguardStatusBarView"

    private val mainHandler by lazy { SafeHandler(TAG) }
    private val phoneViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    private val keyguardViews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    private val hiddenPhoneViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val hiddenKeyguardViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val watchedPhoneGroups = WeakHashMap<ViewGroup, HierarchyWatch>()
    private val watchedKeyguardGroups = WeakHashMap<ViewGroup, HierarchyWatch>()

    private val hierarchyListenerField: Field? by lazy {
        findField(ViewGroup::class.java, "mOnHierarchyChangeListener")
    }

    private sealed interface HierarchyWatch {
        fun detach(group: ViewGroup)

        class Chained(
            val listener: ChainedHierarchyListener,
            val field: Field,
        ) : HierarchyWatch {
            override fun detach(group: ViewGroup) {
                listener.active = false
                runCatching {
                    val current = field.get(group)
                    if (current === listener) {
                        group.setOnHierarchyChangeListener(listener.delegate)
                    }
                }
            }
        }

        class LayoutFallback(
            val listener: View.OnLayoutChangeListener,
        ) : HierarchyWatch {
            override fun detach(group: ViewGroup) {
                group.removeOnLayoutChangeListener(listener)
            }
        }
    }

    private class ChainedHierarchyListener(
        val delegate: ViewGroup.OnHierarchyChangeListener?,
        private val onAdded: (View) -> Unit,
        private val onRemoved: (View) -> Unit,
    ) : ViewGroup.OnHierarchyChangeListener {
        @Volatile
        var active: Boolean = true

        override fun onChildViewAdded(parent: View?, child: View?) {
            delegate?.onChildViewAdded(parent, child)
            if (active && child != null) {
                safely(TAG) { onAdded(child) }
            }
        }

        override fun onChildViewRemoved(parent: View?, child: View?) {
            delegate?.onChildViewRemoved(parent, child)
            if (active && child != null) {
                safely(TAG) { onRemoved(child) }
            }
        }
    }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        val loader = param.defaultClassLoader
        hookPhoneStatusBarView(module, loader)
        hookKeyguardStatusBarView(module, loader)
        // Hot-enable support: discover already-inflated status bar views if enabled mid-session.
        mainHandler.post {
            safely(TAG) {
                discoverExistingViewsOnMain()
                syncAllOnMain()
            }
        }
    }

    override fun onConfigChanged() {
        mainHandler.post {
            safely(TAG) {
                syncAllOnMain()
            }
        }
    }

    private fun isPhoneEnabled(): Boolean = ConfigManager.getBoolean(PREF_ENABLED, false)

    private fun isLockscreenEnabled(): Boolean =
        isPhoneEnabled() && ConfigManager.getBoolean(PREF_LOCKSCREEN, false)

    private fun hookPhoneStatusBarView(module: XposedModule, loader: ClassLoader) {
        val clazz = runCatching { Class.forName(PHONE_STATUS_BAR_VIEW, false, loader) }.getOrNull() ?: return
        for (methodName in listOf("onFinishInflate", "onAttachedToWindow")) {
            val method = runCatching { clazz.getDeclaredMethod(methodName) }.getOrNull() ?: continue
            module.profiledHook(TAG, method).intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View ?: return@intercept result
                safely(TAG) {
                    phoneViews.add(view)
                    if (isPhoneEnabled()) {
                        hidePhoneBarChildren(view)
                    }
                }
                result
            }
        }
        log(module) { "hooked $PHONE_STATUS_BAR_VIEW" }
    }

    private fun hookKeyguardStatusBarView(module: XposedModule, loader: ClassLoader) {
        val clazz = runCatching { Class.forName(KEYGUARD_STATUS_BAR_VIEW, false, loader) }.getOrNull() ?: return
        for (methodName in listOf("onFinishInflate", "onAttachedToWindow")) {
            val method = runCatching { clazz.getDeclaredMethod(methodName) }.getOrNull() ?: continue
            module.profiledHook(TAG, method).intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View ?: return@intercept result
                safely(TAG) {
                    keyguardViews.add(view)
                    if (isLockscreenEnabled()) {
                        hideKeyguardBarChildren(view)
                    }
                }
                result
            }
        }
        log(module) { "hooked $KEYGUARD_STATUS_BAR_VIEW" }
    }

    private fun syncAllOnMain() {
        if ((isPhoneEnabled() && phoneViews.isEmpty()) || (isLockscreenEnabled() && keyguardViews.isEmpty())) {
            discoverExistingViewsOnMain()
        }
        syncPhoneBarsOnMain()
        syncKeyguardBarsOnMain()
    }

    private fun discoverExistingViewsOnMain() {
        runCatching {
            val wmgClass = Class.forName("android.view.WindowManagerGlobal")
            val wmg = wmgClass.getMethod("getInstance").invoke(null) ?: return
            val viewsField = wmgClass.getDeclaredField("mViews").apply { isAccessible = true }
            val roots = (viewsField.get(wmg) as? List<*>)?.filterIsInstance<View>() ?: return
            for (root in roots) {
                scanViewTree(root)
            }
        }
    }

    private fun scanViewTree(view: View) {
        when (view.javaClass.name) {
            PHONE_STATUS_BAR_VIEW -> phoneViews.add(view)
            KEYGUARD_STATUS_BAR_VIEW -> keyguardViews.add(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                scanViewTree(view.getChildAt(i))
            }
        }
    }

    private fun syncPhoneBarsOnMain() {
        if (isPhoneEnabled()) {
            synchronized(phoneViews) { phoneViews.toList() }.forEach(::hidePhoneBarChildren)
        } else {
            restoreAll(hiddenPhoneViews, watchedPhoneGroups)
        }
    }

    private fun syncKeyguardBarsOnMain() {
        if (isLockscreenEnabled()) {
            synchronized(keyguardViews) { keyguardViews.toList() }.forEach(::hideKeyguardBarChildren)
        } else {
            restoreAll(hiddenKeyguardViews, watchedKeyguardGroups)
        }
    }

    private fun restoreAll(
        hidden: MutableSet<View>,
        watches: MutableMap<ViewGroup, HierarchyWatch>,
    ) {
        val watchSnapshot = watches.entries.map { it.key to it.value }
        watches.clear()
        watchSnapshot.forEach { (group, watch) ->
            safely(TAG) { watch.detach(group) }
        }
        val viewSnapshot = hidden.toList()
        hidden.clear()
        viewSnapshot.forEach { view ->
            safely(TAG) {
                view.transitionAlpha = 1f
                view.invalidate()
            }
        }
    }

    /**
     * Hides visual child containers of `MiuiPhoneStatusBarView` while NEVER hiding privacy
     * indicators (`mPrivacyArea`, `mPrivacyContainer`, `mHomePrivacyContainer`) or their ancestors.
     */
    private fun hidePhoneBarChildren(bar: View) {
        val protected = collectViews(bar, PHONE_PRIVACY_FIELDS)
        val candidates = collectViews(bar, PHONE_HIDE_FIELDS)
        if (bar is ViewGroup) {
            attachWatch(
                group = bar,
                watches = watchedPhoneGroups,
                onAdded = { if (isPhoneEnabled()) hidePhoneBarChildren(bar) },
                onRemoved = { child ->
                    releaseSubtreeIfHidden(child, hiddenPhoneViews)
                    detachWatchesInSubtree(child, watchedPhoneGroups)
                },
                onLayoutChanged = { if (isPhoneEnabled()) hidePhoneBarChildren(bar) },
            )
        }
        for (child in candidates) {
            hideSubtreeExcluding(
                node = child,
                protected = protected,
                hidden = hiddenPhoneViews,
                watches = watchedPhoneGroups,
                isStillEnabled = ::isPhoneEnabled,
                resolveProtected = { collectViews(bar, PHONE_PRIVACY_FIELDS) },
            )
        }
    }

    /**
     * Hides visual child containers of `MiuiKeyguardStatusBarView` while preserving privacy
     * indicators (`mStatusBarPrivacyArea`, `mStatusBarPrivacyContainer`) and their ancestors.
     */
    private fun hideKeyguardBarChildren(bar: View) {
        val protected = collectViews(bar, KEYGUARD_PRIVACY_FIELDS)
        val candidates = collectViews(bar, KEYGUARD_HIDE_FIELDS)
        if (bar is ViewGroup) {
            attachWatch(
                group = bar,
                watches = watchedKeyguardGroups,
                onAdded = { if (isLockscreenEnabled()) hideKeyguardBarChildren(bar) },
                onRemoved = { child ->
                    releaseSubtreeIfHidden(child, hiddenKeyguardViews)
                    detachWatchesInSubtree(child, watchedKeyguardGroups)
                },
                onLayoutChanged = { if (isLockscreenEnabled()) hideKeyguardBarChildren(bar) },
            )
        }
        for (child in candidates) {
            hideSubtreeExcluding(
                node = child,
                protected = protected,
                hidden = hiddenKeyguardViews,
                watches = watchedKeyguardGroups,
                isStillEnabled = ::isLockscreenEnabled,
                resolveProtected = { collectViews(bar, KEYGUARD_PRIVACY_FIELDS) },
            )
        }
    }

    /**
     * Recursively hides [node] via `transitionAlpha = 0f` unless [node] is a protected view or
     * an ancestor of any protected view. Ancestors of protected views remain at `transitionAlpha = 1f`,
     * receive a chained hierarchy watch so later-added non-privacy children are hidden immediately,
     * and have their children traversed recursively.
     */
    private fun hideSubtreeExcluding(
        node: View,
        protected: List<View>,
        hidden: MutableSet<View>,
        watches: MutableMap<ViewGroup, HierarchyWatch>,
        isStillEnabled: () -> Boolean,
        resolveProtected: () -> List<View>,
    ) {
        if (protected.any { it === node }) {
            releaseIfHidden(node, hidden)
            return
        }
        if (isStrictAncestorOfAny(node, protected)) {
            releaseIfHidden(node, hidden)
            if (node is ViewGroup) {
                attachWatch(
                    group = node,
                    watches = watches,
                    onAdded = { added ->
                        if (isStillEnabled()) {
                            hideSubtreeExcluding(
                                node = added,
                                protected = resolveProtected(),
                                hidden = hidden,
                                watches = watches,
                                isStillEnabled = isStillEnabled,
                                resolveProtected = resolveProtected,
                            )
                        }
                    },
                    onRemoved = { removed ->
                        releaseSubtreeIfHidden(removed, hidden)
                        detachWatchesInSubtree(removed, watches)
                    },
                )
                for (i in 0 until node.childCount) {
                    hideSubtreeExcluding(
                        node = node.getChildAt(i),
                        protected = protected,
                        hidden = hidden,
                        watches = watches,
                        isStillEnabled = isStillEnabled,
                        resolveProtected = resolveProtected,
                    )
                }
            }
            return
        }
        if (hidden.add(node) || node.transitionAlpha != 0f) {
            node.transitionAlpha = 0f
        }
    }

    private fun releaseIfHidden(view: View, hidden: MutableSet<View>) {
        if (hidden.remove(view)) {
            view.transitionAlpha = 1f
        }
    }

    private fun releaseSubtreeIfHidden(view: View, hidden: MutableSet<View>) {
        releaseIfHidden(view, hidden)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                releaseSubtreeIfHidden(view.getChildAt(i), hidden)
            }
        }
    }

    private fun detachWatchesInSubtree(view: View, watches: MutableMap<ViewGroup, HierarchyWatch>) {
        if (view is ViewGroup) {
            watches.remove(view)?.let { watch ->
                safely(TAG) { watch.detach(view) }
            }
            for (i in 0 until view.childCount) {
                detachWatchesInSubtree(view.getChildAt(i), watches)
            }
        }
    }

    private fun attachWatch(
        group: ViewGroup,
        watches: MutableMap<ViewGroup, HierarchyWatch>,
        onAdded: (View) -> Unit,
        onRemoved: (View) -> Unit,
        onLayoutChanged: ((ViewGroup) -> Unit)? = null,
    ) {
        if (group in watches) return
        val field = hierarchyListenerField
        if (field != null) {
            val installed = runCatching {
                val existing = field.get(group) as? ViewGroup.OnHierarchyChangeListener
                val chained = ChainedHierarchyListener(existing, onAdded, onRemoved)
                group.setOnHierarchyChangeListener(chained)
                watches[group] = HierarchyWatch.Chained(chained, field)
                true
            }.getOrDefault(false)
            if (installed) return
        }
        // Fallback if mOnHierarchyChangeListener is inaccessible: never overwrite existing listener.
        // Only rescan when the direct child identity list actually changes (avoids O(N) scans per tick).
        var lastChildIds = snapshotChildIds(group)
        val layoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            safely(TAG) {
                val vg = v as? ViewGroup ?: return@safely
                val currentIds = snapshotChildIds(vg)
                if (currentIds.contentEquals(lastChildIds)) return@safely
                lastChildIds = currentIds
                if (onLayoutChanged != null) {
                    onLayoutChanged(vg)
                } else {
                    for (i in 0 until vg.childCount) {
                        onAdded(vg.getChildAt(i))
                    }
                }
            }
        }
        group.addOnLayoutChangeListener(layoutListener)
        watches[group] = HierarchyWatch.LayoutFallback(layoutListener)
    }

    private fun snapshotChildIds(vg: ViewGroup): IntArray =
        IntArray(vg.childCount) { idx -> System.identityHashCode(vg.getChildAt(idx)) }

    private fun collectViews(owner: View, fieldNames: List<String>): List<View> {
        val clazz = owner.javaClass
        return fieldNames.mapNotNull { name ->
            val field = findField(clazz, name) ?: return@mapNotNull null
            runCatching { field.get(owner) as? View }.getOrNull()
        }
    }

    private fun isStrictAncestorOfAny(candidate: View, protected: List<View>): Boolean {
        for (p in protected) {
            var cur = p.parent
            while (cur is View) {
                if (cur === candidate) return true
                cur = cur.parent
            }
        }
        return false
    }

    /**
     * Pure recursive partition used by [hideSubtreeExcluding] and unit tests: returns
     * `(nodesToHide, protectedAncestorsToWatch)` for a subtree rooted at [root], never hiding
     * any node in [protected] or any ancestor of [protected] at arbitrary depth.
     */
    internal fun <V : Any> planSubtreeHiding(
        root: V,
        protected: List<V>,
        parentOf: (V) -> V?,
        childrenOf: (V) -> List<V>,
    ): Pair<List<V>, List<V>> {
        val toHide = ArrayList<V>()
        val toWatch = ArrayList<V>()
        fun isStrictAncestor(candidate: V): Boolean {
            for (p in protected) {
                var cur = parentOf(p)
                while (cur != null) {
                    if (cur === candidate) return true
                    cur = parentOf(cur)
                }
            }
            return false
        }
        fun visit(node: V) {
            if (protected.any { it === node }) return
            if (isStrictAncestor(node)) {
                toWatch += node
                childrenOf(node).forEach(::visit)
                return
            }
            toHide += node
        }
        visit(root)
        return toHide to toWatch
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null) {
            val found = runCatching { cur.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            if (found != null) return found
            cur = cur.superclass
        }
        return null
    }

    private val PHONE_PRIVACY_FIELDS = listOf(
        "mPrivacyArea",
        "mPrivacyContainer",
        "mHomePrivacyContainer",
    )

    private val PHONE_HIDE_FIELDS = listOf(
        "mStatusBarLeftContainer",
        "mStatusBatteryContainer",
        "mSystemIconArea",
        "mOperatorNameView",
    )

    private val KEYGUARD_PRIVACY_FIELDS = listOf(
        "mStatusBarPrivacyArea",
        "mStatusBarPrivacyContainer",
    )

    private val KEYGUARD_HIDE_FIELDS = listOf(
        "mKeyguardLeftSide",
        "mKeyguardRightSide",
        "mCarrierTextLayout",
        "mKeyguardClock",
        "mAlarmLayout",
    )
}
