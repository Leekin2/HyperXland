package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.model.MaterialType
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandBackgroundImages
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandMaterialTransitionPolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandType
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.StockReapplyGate
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.SuppressedDrawableMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandMaterialTransitionTest {

    private class FakeDrawable(private val stateToken: FakeConstantState) : Drawable() {
        var mutated = false
        override fun draw(canvas: Canvas) = Unit
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
        override fun getConstantState(): ConstantState = stateToken
        override fun mutate(): Drawable {
            mutated = true
            return this
        }
    }

    private class FakeConstantState : Drawable.ConstantState() {
        var creations = 0
        override fun newDrawable(): Drawable {
            creations++
            return FakeDrawable(this)
        }
        override fun newDrawable(res: Resources?): Drawable = newDrawable()
        override fun getChangingConfigurations(): Int = 0
    }

    @Test
    fun releasesSoftOuterOwnershipWhenEnteringAnyNonSoftVisibleState() {
        assertTrue(IslandMaterialTransitionPolicy.shouldReleaseSoftOuter(MaterialType.DEFAULT, isNoContent = false))
        assertTrue(IslandMaterialTransitionPolicy.shouldReleaseSoftOuter(MaterialType.GAUSSIAN, isNoContent = false))
        assertTrue(IslandMaterialTransitionPolicy.shouldReleaseSoftOuter(MaterialType.LIQUID, isNoContent = false))
        assertFalse(IslandMaterialTransitionPolicy.shouldReleaseSoftOuter(MaterialType.SOFT, isNoContent = false))
        assertFalse(IslandMaterialTransitionPolicy.shouldReleaseSoftOuter(MaterialType.DEFAULT, isNoContent = true))
    }

    @Test
    fun updateFakeFrameRefreshesAnyMissingMaterialNotOnlyOs4SoftGlass() {
        // Gaussian, Highlight, Liquid, OS3 Soft fallback, and OS4 Soft all use blurEnabled=true.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "BIG",
                targetVisible = true,
                targetAttached = true,
                usesSystemBackground = false,
                blurEnabled = true,
                blurApplied = false,
                hasTransitionImage = false,
                imageApplied = false,
            ),
        )
        // Custom image transition without blur must also refresh when revealed by Folme onBegin.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "SMALL",
                targetVisible = true,
                targetAttached = true,
                usesSystemBackground = false,
                blurEnabled = false,
                blurApplied = false,
                hasTransitionImage = true,
                imageApplied = false,
            ),
        )
        // Already-applied blur, hidden/detached target, or media system background must not re-apply.
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "BIG",
                targetVisible = true,
                targetAttached = true,
                usesSystemBackground = false,
                blurEnabled = true,
                blurApplied = true,
                hasTransitionImage = false,
                imageApplied = false,
            ),
        )
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "EXPAND",
                targetVisible = true,
                targetAttached = true,
                usesSystemBackground = true,
                blurEnabled = true,
                blurApplied = false,
                hasTransitionImage = false,
                imageApplied = false,
            ),
        )
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "BIG",
                targetVisible = false,
                targetAttached = true,
                usesSystemBackground = false,
                blurEnabled = true,
                blurApplied = false,
                hasTransitionImage = false,
                imageApplied = false,
            ),
        )
    }

    @Test
    fun sharedFakeLayersRestoreWhenLeavingToHiddenOrDefaultWithoutFlickeringCustomStates() {
        // Hidden fake view must restore shared black layers so the next DEFAULT transition is opaque.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = false,
                activeType = "BIG",
                activeViewVisible = false,
                hasManagedActiveVisual = false,
                expectsManagedVisual = true,
            ),
        )
        // Exiting to a DEFAULT slot restores shared layers even before the target child turns VISIBLE.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = true,
                activeType = "BIG",
                activeViewVisible = false,
                hasManagedActiveVisual = false,
                expectsManagedVisual = false,
            ),
        )
        // Entering a custom-material slot while its child is still INVISIBLE keeps layers clear to avoid a black flash.
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = true,
                activeType = "BIG",
                activeViewVisible = false,
                hasManagedActiveVisual = false,
                expectsManagedVisual = true,
            ),
        )
        // Active managed visual keeps shared black layers cleared.
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = true,
                activeType = "BIG",
                activeViewVisible = true,
                hasManagedActiveVisual = true,
                expectsManagedVisual = true,
            ),
        )
    }

    @Test
    fun savedDrawableRestoresLiveReferenceAndFallsBackToConstantStateAfterGc() {
        val state = FakeConstantState()
        val live = FakeDrawable(state)
        val saved = IslandTransitionVisualHook.SavedDrawable(live)

        // Live reference is returned directly while reachable.
        assertSame(live, saved.restore(null))

        // Simulate GC clearing the WeakReference inside SavedDrawable.
        val refField = IslandTransitionVisualHook.SavedDrawable::class.java.getDeclaredField("ref")
        refField.isAccessible = true
        (refField.get(saved) as java.lang.ref.WeakReference<*>).clear()

        val recreated = saved.restore(null)
        assertNotNull(recreated)
        assertNotSame(live, recreated)
        assertTrue(state.creations == 1)
        assertTrue((recreated as FakeDrawable).mutated)
    }

    @Test
    fun outgoingFakeGlassSlotIsKeptWhileVisiblyCrossfadingAndReleasedOnceHidden() {
        // Outgoing Gaussian/Highlight/Liquid/OS3-Soft slot visible during crossfade must stay intact.
        assertFalse(
            IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                rootVisible = true,
                isActiveSlot = false,
                slotVisible = true,
                slotAlpha = 0.85f,
                isSoftGlassSlot = false,
                activeSlotHasSoftGlass = false,
            ),
        )
        // Once faded out or turned INVISIBLE, release immediately to avoid leaking native blur.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                rootVisible = true,
                isActiveSlot = false,
                slotVisible = true,
                slotAlpha = 0.0f,
                isSoftGlassSlot = false,
                activeSlotHasSoftGlass = false,
            ),
        )
        assertTrue(
            IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                rootVisible = true,
                isActiveSlot = false,
                slotVisible = false,
                slotAlpha = 1.0f,
                isSoftGlassSlot = false,
                activeSlotHasSoftGlass = false,
            ),
        )
        // When fake root hides, every slot must release even if its local visibility stayed VISIBLE.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                rootVisible = false,
                isActiveSlot = true,
                slotVisible = true,
                slotAlpha = 1.0f,
                isSoftGlassSlot = false,
                activeSlotHasSoftGlass = false,
            ),
        )
        // OS4 SOFT -> OS4 SOFT handoff releases previous SOFT slot once the new SOFT slot is active.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                rootVisible = true,
                isActiveSlot = false,
                slotVisible = true,
                slotAlpha = 0.4f,
                isSoftGlassSlot = true,
                activeSlotHasSoftGlass = true,
            ),
        )
        // OS4 SOFT -> non-SOFT crossfade keeps outgoing SOFT visible until it fades out.
        assertFalse(
            IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                rootVisible = true,
                isActiveSlot = false,
                slotVisible = true,
                slotAlpha = 0.9f,
                isSoftGlassSlot = true,
                activeSlotHasSoftGlass = false,
            ),
        )
    }

    @Test
    fun failedFakeMaterialAttemptStopsPerFrameRetriesWithinSameTransition() {
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "BIG",
                targetVisible = true,
                targetAttached = true,
                usesSystemBackground = false,
                blurEnabled = true,
                blurApplied = false,
                hasTransitionImage = false,
                imageApplied = false,
                materialAttemptFailed = true,
            ),
        )
        // Next transition or config revision clears materialAttemptFailed and retries once.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = "BIG",
                targetVisible = true,
                targetAttached = true,
                usesSystemBackground = false,
                blurEnabled = true,
                blurApplied = false,
                hasTransitionImage = false,
                imageApplied = false,
                materialAttemptFailed = false,
            ),
        )
    }

    @Test
    fun brokenBackgroundImageCommitsStampOnceWithoutPerSecondReDecode() {
        val stamp = Pair(12345L, 512L)
        assertTrue(IslandBackgroundImages.shouldCommitDecodeResult(previousStamp = null, currentStamp = stamp))
        assertFalse(IslandBackgroundImages.shouldCommitDecodeResult(previousStamp = stamp, currentStamp = stamp))
        assertFalse(
            IslandBackgroundImages.shouldNotifyDecodeResult(
                hadPreviousContent = false,
                hasGif = false,
                hasImage = false,
            ),
        )
        assertTrue(
            IslandBackgroundImages.shouldNotifyDecodeResult(
                hadPreviousContent = true,
                hasGif = false,
                hasImage = false,
            ),
        )
    }

    @Test
    fun glassToDefaultCrossfadeDelaysSharedBlackLayerRestoreUntilOutgoingGlassFades() {
        // Outgoing glass slot still visibly crossfading into DEFAULT: do not flash black layers early.
        assertFalse(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = true,
                activeType = "SMALL",
                activeViewVisible = true,
                hasManagedActiveVisual = false,
                expectsManagedVisual = false,
                hasVisibleOutgoingManagedVisual = true,
            ),
        )
        // Once outgoing glass is gone, restore shared black layers so DEFAULT does not stay transparent.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = true,
                activeType = "SMALL",
                activeViewVisible = true,
                hasManagedActiveVisual = false,
                expectsManagedVisual = false,
                hasVisibleOutgoingManagedVisual = false,
            ),
        )
        // Hiding the fake root always restores shared black layers.
        assertTrue(
            IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = false,
                activeType = "SMALL",
                activeViewVisible = false,
                hasManagedActiveVisual = false,
                expectsManagedVisual = false,
                hasVisibleOutgoingManagedVisual = true,
            ),
        )
    }

    @Test
    fun fakeLayerTargetCapturesUpdatedTabletContainerColorInsteadOfKeepingStaleFirstColor() {
        val bigColorState = FakeConstantState()
        val bigColor = FakeDrawable(bigColorState)
        val expandColorState = FakeConstantState()
        val expandColor = FakeDrawable(expandColorState)

        val layerTarget = IslandTransitionVisualHook.FakeLayerTarget(
            rootBackground = null,
            containerBackground = bigColor,
            maskBackground = null,
        )
        assertSame(bigColor, layerTarget.containerBackground.restore(null))

        // Tablet FakeViewAnimator writes COLOR_EXPANDED onto fakeContainer before next clear.
        layerTarget.capture(root = null, container = expandColor, mask = null)
        assertSame(expandColor, layerTarget.containerBackground.restore(null))

        // Null clear does not erase the last captured stock background.
        layerTarget.capture(root = null, container = null, mask = null)
        assertSame(expandColor, layerTarget.containerBackground.restore(null))
    }

    @Test
    fun outlineTargetTypeUsesCallerTypeNameInsteadOfStaleViewState() {
        assertEquals(IslandType.SMALL, IslandMaterialTransitionPolicy.resolveOutlineTargetType("SMALL"))
        assertEquals(IslandType.BIG, IslandMaterialTransitionPolicy.resolveOutlineTargetType("BIG"))
        assertEquals(IslandType.EXPAND, IslandMaterialTransitionPolicy.resolveOutlineTargetType("EXPAND"))
        assertNull(IslandMaterialTransitionPolicy.resolveOutlineTargetType(null))
        assertNull(IslandMaterialTransitionPolicy.resolveOutlineTargetType("HIDDEN"))
    }

    @Test
    fun softToOtherGlassSuppressesTransientStockDrawableWhileDefaultDoesNot() {
        assertTrue(
            IslandMaterialTransitionPolicy.shouldSuppressStockDuringGlassHandoff(
                wasSoftOuter = true,
                nextMaterial = MaterialType.GAUSSIAN,
                isNoContent = false,
            ),
        )
        assertTrue(
            IslandMaterialTransitionPolicy.shouldSuppressStockDuringGlassHandoff(
                wasSoftOuter = true,
                nextMaterial = MaterialType.LIQUID,
                isNoContent = false,
            ),
        )
        assertFalse(
            IslandMaterialTransitionPolicy.shouldSuppressStockDuringGlassHandoff(
                wasSoftOuter = true,
                nextMaterial = MaterialType.DEFAULT,
                isNoContent = false,
            ),
        )
        assertFalse(
            IslandMaterialTransitionPolicy.shouldSuppressStockDuringGlassHandoff(
                wasSoftOuter = false,
                nextMaterial = MaterialType.GAUSSIAN,
                isNoContent = false,
            ),
        )
        assertFalse(
            IslandMaterialTransitionPolicy.shouldSuppressStockDuringGlassHandoff(
                wasSoftOuter = true,
                nextMaterial = MaterialType.GAUSSIAN,
                isNoContent = true,
            ),
        )
    }

    @Test
    fun suppressedSystemDrawableRestoresOnlyForMatchingStateNotificationAndTheme() {
        val saved = SuppressedDrawableMeta(
            type = IslandType.BIG,
            islandKey = "0|com.whatsapp|1|null|1000",
            colorStr = "#25D366",
            lightMode = false,
            uiModeNight = Configuration.UI_MODE_NIGHT_YES,
        )
        assertTrue(IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(saved, saved))
        // Different state (EXPAND vs BIG) must be rejected.
        assertFalse(
            IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(
                saved,
                saved.copy(type = IslandType.EXPAND),
            ),
        )
        // Different notification key must be rejected.
        assertFalse(
            IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(
                saved,
                saved.copy(islandKey = "0|org.telegram.messenger|2|null|1000"),
            ),
        )
        // Different theme (night vs light) or lightMode flag must be rejected.
        assertFalse(
            IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(
                saved,
                saved.copy(uiModeNight = Configuration.UI_MODE_NIGHT_NO),
            ),
        )
        assertFalse(
            IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(
                saved,
                saved.copy(lightMode = true),
            ),
        )
        // Different stroke color string must be rejected.
        assertFalse(
            IslandMaterialTransitionPolicy.canRestoreSuppressedDrawable(
                saved,
                saved.copy(colorStr = "#FF0000"),
            ),
        )
    }

    @Test
    fun stockReapplyGateStopsPerFrameLoopsAndResetsOnDrawableOrSoftClear() {
        val gate = StockReapplyGate<Any, IslandType>()
        val bg = Any()

        // First attempt for BIG is allowed; repeated call without a drawable stops per-frame loops.
        assertTrue(gate.tryAcquire(bg, IslandType.BIG))
        assertFalse(gate.tryAcquire(bg, IslandType.BIG))

        // Null setDrawable does not re-arm the loop.
        gate.onStockDrawableAccepted(bg, hasDrawable = false)
        assertFalse(gate.tryAcquire(bg, IslandType.BIG))

        // Real stock drawable arriving via setDrawable refreshes the attempt budget.
        gate.onStockDrawableAccepted(bg, hasDrawable = true)
        assertTrue(gate.tryAcquire(bg, IslandType.BIG))
        assertFalse(gate.tryAcquire(bg, IslandType.BIG))

        // Entering SOFT (clearOuterForSoftGlass) refreshes the budget so later SOFT -> DEFAULT works.
        gate.reset(bg)
        assertTrue(gate.tryAcquire(bg, IslandType.BIG))
        assertFalse(gate.tryAcquire(bg, IslandType.BIG))
    }
}
