package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.model.MaterialType

/** Context attached to a suppressed outer system drawable so stale states/themes/notifications never leak. */
internal data class SuppressedDrawableMeta(
    val type: IslandType,
    val islandKey: String?,
    val colorStr: String?,
    val lightMode: Boolean?,
    val uiModeNight: Int,
)

/**
 * Pure transition and material-ownership decisions shared by the background, blur, and fake
 * transition hooks so state transitions stay consistent and testable without Android loopers.
 */
internal object IslandMaterialTransitionPolicy {
    /**
     * Resolves the island type for a background callback:
     * 1. Active updateDarkLightMode ThreadLocal (destination before ContentView.state mutates)
     * 2. This backgroundView's own ContentView state
     * 3. Global lastIslandType fallback only when neither source is available
     */
    fun resolveTargetType(
        threadType: IslandType?,
        viewType: IslandType?,
        lastType: IslandType?,
    ): IslandType? = threadType ?: viewType ?: lastType

    /** Parses an explicit typeName passed from outline hooks without reading stale ContentView.state. */
    fun resolveOutlineTargetType(typeName: String?): IslandType? = when (typeName) {
        "SMALL" -> IslandType.SMALL
        "BIG" -> IslandType.BIG
        "EXPAND" -> IslandType.EXPAND
        else -> null
    }

    /**
     * Fake transition views host their active blur/image drawable on View.background itself.
     * Keep that background intact when updateBackgroundBg() runs for an active fake visual.
     */
    fun shouldClearBackgroundOnUpdate(
        isFakeContentView: Boolean,
        hasActiveFakeVisual: Boolean,
    ): Boolean = !isFakeContentView || !hasActiveFakeVisual

    /** Releases SOFT outer-drawable suppression synchronously on entering any visible non-SOFT state. */
    fun shouldReleaseSoftOuter(
        materialType: MaterialType,
        isNoContent: Boolean,
    ): Boolean = !isNoContent && materialType != MaterialType.SOFT

    /**
     * While handing off from SOFT to another glass material (Gaussian, Highlight, Liquid, or SOFT),
     * suppress the transient black stock drawable written by updateDarkLightMode so the outgoing
     * SOFT glass does not flash black before OuterBlurRegistry draws. Never suppress for DEFAULT.
     */
    fun shouldSuppressStockDuringGlassHandoff(
        wasSoftOuter: Boolean,
        nextMaterial: MaterialType,
        isNoContent: Boolean,
    ): Boolean = !isNoContent && wasSoftOuter && nextMaterial != MaterialType.DEFAULT

    /** Validates that a suppressed system drawable belongs to the same state, notification, and theme. */
    fun canRestoreSuppressedDrawable(
        saved: SuppressedDrawableMeta,
        current: SuppressedDrawableMeta,
    ): Boolean {
        if (saved.type != current.type) return false
        if (saved.uiModeNight != current.uiModeNight) return false
        if (saved.islandKey != current.islandKey) return false
        if (current.lightMode != null && saved.lightMode != null && saved.lightMode != current.lightMode) {
            return false
        }
        if (current.colorStr != null && saved.colorStr != null && saved.colorStr != current.colorStr) {
            return false
        }
        return true
    }

    /**
     * Decides whether an inactive fake transition slot should release its managed blur material.
     * Outgoing Gaussian/Highlight/Liquid/OS3-Soft slots stay intact while crossfading visibly, and
     * release as soon as the slot becomes invisible/faded out or the fake root hides.
     * OS4 Bionics SOFT->SOFT handoffs release the previous slot once the incoming SOFT slot owns
     * the single active Bionics RenderNode.
     */
    fun shouldReleaseInactiveFakeSlot(
        rootVisible: Boolean,
        isActiveSlot: Boolean,
        slotVisible: Boolean,
        slotAlpha: Float,
        isSoftGlassSlot: Boolean,
        activeSlotHasSoftGlass: Boolean,
    ): Boolean {
        if (!rootVisible) return true
        if (isActiveSlot) return false
        if (!slotVisible || slotAlpha <= 0.01f) return true
        return isSoftGlassSlot && activeSlotHasSoftGlass
    }

    /**
     * Folme's onBegin reveals the fake slot after fakeViewTo* returns. Refresh any configured
     * transition material (Gaussian, Highlight, Liquid, SOFT, or custom image) once visible,
     * retrying at most once per transition+slot+type+revision when material application fails.
     */
    fun shouldRefreshFakeTarget(
        type: String?,
        targetVisible: Boolean,
        targetAttached: Boolean,
        usesSystemBackground: Boolean,
        blurEnabled: Boolean,
        blurApplied: Boolean,
        hasTransitionImage: Boolean,
        imageApplied: Boolean,
        materialAttemptFailed: Boolean = false,
    ): Boolean {
        if (type == null || !targetVisible || !targetAttached || usesSystemBackground) return false
        if (blurEnabled) return !blurApplied && !materialAttemptFailed
        return hasTransitionImage && !imageApplied
    }

    /**
     * Restores cleared shared fake layers (root/container/mask) when hiding or transitioning to a
     * stock/DEFAULT slot, while keeping them clear during custom-material reveal before onBegin and
     * while an outgoing managed glass slot is still visibly crossfading out.
     */
    fun shouldRestoreSharedFakeLayers(
        rootShown: Boolean,
        activeType: String?,
        activeViewVisible: Boolean,
        hasManagedActiveVisual: Boolean,
        expectsManagedVisual: Boolean,
        hasVisibleOutgoingManagedVisual: Boolean = false,
    ): Boolean {
        if (!rootShown) return true
        if (hasVisibleOutgoingManagedVisual) return false
        if (activeType == null) return !hasManagedActiveVisual
        if (activeViewVisible) return !hasManagedActiveVisual
        return !expectsManagedVisual
    }
}

/**
 * Prevents per-frame reapply loops when `updateDarkLightMode` returns without producing a drawable
 * while resetting the attempt budget once a stock drawable actually arrives or SOFT clears the
 * outer drawable.
 */
internal class StockReapplyGate<ViewT : Any, TypeT : Any> {
    private val attempts = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ViewT, TypeT>())

    /** Returns true when a fresh stock reapply may be requested for [view] in [type]. */
    fun tryAcquire(view: ViewT, type: TypeT): Boolean = attempts.put(view, type) != type

    fun reset(view: ViewT) {
        attempts.remove(view)
    }

    fun onStockDrawableAccepted(view: ViewT, hasDrawable: Boolean) {
        if (hasDrawable) attempts.remove(view)
    }
}
