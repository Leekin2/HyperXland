package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.HostRect
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.IslandHostPorts
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.IslandSlot
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.IslandStateKind
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.TemplateAreaPair
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.TouchInput
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandOrientation
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandResultGeometry
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandScene
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandSession
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.MusicDemandDimensions
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.NativeMeasureResult
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.SafeInsets
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.hooks.ThreeIslandMaterialBinder
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.IslandContentSize
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.policy.layout.ThreeIslandLayout
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.session.IslandRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeIslandGestureAndMaterialTest {

    private class FakeHost : IslandHostPorts {
        val owner = Any()
        val window = Any()
        val bigHandler = Any()
        val hiddenHandler = Any()
        val slots = mutableMapOf<IslandSlot, Any?>()
        val queued = mutableListOf<Any>()
        val keys = mutableMapOf<Any, String>()
        val kinds = mutableMapOf<Any, IslandStateKind>()
        var showOnceView: Any? = null
        val swipedViews = mutableListOf<Any>()
        val resetViews = mutableListOf<Any>()
        var resetSwipeGate: ((Any) -> Boolean)? = null
        var swipeRightEvent: Any = "SWIPE_RIGHT"
        var swipeLeftEvent: Any = "SWIPE_LEFT"

        override fun ownerOf(content: Any): Any? = owner
        override fun windowOf(owner: Any): Any? = window
        override fun orientationOf(owner: Any): IslandOrientation = IslandOrientation.PORTRAIT
        override fun smallestScreenWidthDp(owner: Any): Int = 411
        override fun isTinyScreen(owner: Any): Boolean = false
        override fun inConfigRebuild(owner: Any): Boolean = false
        override fun showOnce(owner: Any): Any? = showOnceView
        override fun tempShow(handler: Any): Any? = null
        override fun current(owner: Any, slot: IslandSlot): Any? = slots[slot]
        override fun handler(owner: Any, slot: IslandSlot): Any? = when (slot) {
            IslandSlot.BIG -> bigHandler
            IslandSlot.HIDDEN -> hiddenHandler
            else -> null
        }
        override fun queue(owner: Any): MutableList<Any> = queued
        override fun fillNative(owner: Any, slot: IslandSlot) = Unit
        override fun admitNative(owner: Any, view: Any) = Unit
        override fun key(view: Any): String? = keys[view]
        override fun state(view: Any): Any? = kinds[view]
        override fun stateKind(view: Any): IslandStateKind = kinds[view] ?: IslandStateKind.OTHER
        override fun isContent(view: Any): Boolean = view in keys
        override fun isFake(view: Any): Boolean = false
        override fun isCoordinator(value: Any): Boolean = value === owner
        override fun isSmallState(value: Any?): Boolean = false
        override fun realContent(view: Any): Any? = view
        override fun nativeSmallWidth(view: Any): Int = 96
        override fun circularSmallWidth(view: Any): Int = 96
        override fun number(owner: Any, member: String): Int = 0
        override fun ceilDimension(owner: Any, member: String): Int = 0
        override fun call(owner: Any, member: String, vararg args: Any?): Any? = null
        override fun nextState(view: Any, slot: IslandSlot): Any = slot
        override fun setState(view: Any, state: Any?) = Unit
        override fun setLastState(view: Any, state: Any?) = Unit
        override fun lendToHidden(view: Any) = Unit
        override fun renderBig(source: Any?): Any = IslandSlot.BIG
        override fun setCurrent(handler: Any, view: Any?) = Unit
        override fun addState(handler: Any, view: Any, state: Any?) = Unit
        override fun stop(handler: Any) = Unit
        override fun enqueueHidden(handler: Any, view: Any) = Unit
        override fun updateTouchRegion(owner: Any) = Unit
        override fun userExpanded(owner: Any): Boolean = false
        override fun setUserExpanded(owner: Any, value: Boolean) = Unit
        override fun animationController(owner: Any): Any? = null
        override fun windowCoordinator(window: Any): Any? = null
        override fun swipeCoordinator(coordinator: Any): Any? = null
        override fun fakeView(view: Any): Any? = null
        override fun templateAreas(view: Any): List<TemplateAreaPair> = emptyList()
        override fun templateReady(view: Any): Boolean = true
        override fun fixedCutoutWidth(view: Any): Int = 100
        override fun bigIslandView(view: Any): Any? = null
        override fun packageName(view: Any): String? = null
        override fun smallRect(view: Any, x: Int): HostRect? = null
        override fun bigRect(view: Any): HostRect? = null
        override fun expandedRect(view: Any): HostRect? = null
        override fun isSwipeTowardsSmall(window: Any, x: Float): Boolean = x > 0f
        override fun touchAction(event: Any): Int = TouchInput.DOWN
        override fun touchX(event: Any): Float = 0f
        override fun touchY(event: Any): Float = 0f
        override fun isSwipeRight(event: Any): Boolean = event === swipeRightEvent
        override fun isSwipeLeft(event: Any): Boolean = event === swipeLeftEvent
        override fun onSwipe(view: Any, x: Float, y: Float, current: Any?, next: Any?) {
            swipedViews += view
        }
        override fun resetSwipe(view: Any) {
            if (resetSwipeGate?.invoke(view) == false) return
            resetViews += view
        }
        override fun measuredContentSize(view: Any, input: Any): IslandContentSize? = null
        override fun measuredSmallWidth(input: Any): Int = 0
        override fun safeInsets(owner: Any): SafeInsets = SafeInsets.NONE
        override fun sceneOf(owner: Any, input: Any, orientation: IslandOrientation): IslandScene =
            IslandScene(1440, 3200, 140, 160, 20, 100, 600, SafeInsets.NONE, orientation)
        override fun minimumBigWidth(helper: Any): Int = 240
        override fun nativeResult(result: Any): NativeMeasureResult = NativeMeasureResult(380, 360, 480, 12)
        override fun createResult(geometry: IslandResultGeometry): Any = geometry
        override fun musicDemand(view: Any): MusicDemandDimensions? = null
        override fun mediaAreasAvailable(view: Any): Boolean = false
        override fun lyricModuleInstalled(view: Any): Boolean = false
        override fun windowState(view: Any): Any? = null
        override fun configChange(windowState: Any): Boolean = false
        override fun setConfigChange(windowState: Any, value: Boolean) = Unit
        override fun viewModel(view: Any): Any? = null
        override fun updateViewState(viewModel: Any, view: Any) = Unit
        override fun animationView(animator: Any): Any? = null
        override fun pressBigIsland(animator: Any, view: Any) = Unit
        override fun resetPressBigIsland(animator: Any, view: Any) = Unit
    }

    private fun newRuntime(host: FakeHost): Pair<IslandRuntime, IslandSession> {
        val runtime = IslandRuntime(
            host = host,
            preferences = ThreeIslandPreferences,
            retiring = { false },
            musicSpectrum = null,
            mediaRender = null,
        )
        return runtime to checkNotNull(runtime.sessions.getOrCreate(host.owner))
    }

    @Test
    fun revealSwipeWithVisibleSummaryDoesNotResetHiddenViewOnRelease() {
        val host = FakeHost()
        val big = Any()
        val hidden = Any()
        host.keys[big] = "big"
        host.keys[hidden] = "hidden"
        host.kinds[big] = IslandStateKind.BIG
        host.kinds[hidden] = IslandStateKind.HIDDEN
        host.slots[IslandSlot.BIG] = big
        host.queued += hidden

        val (runtime, session) = newRuntime(host)
        assertTrue(runtime.gestures.handleSwipe(session, x = 40f, y = 0f))
        assertTrue(host.swipedViews.isEmpty())
        assertTrue(runtime.gestures.resetSwipe(session))
        // Hidden view was never swiped, so release must not drive a spring-back reset on it.
        assertTrue(host.resetViews.isEmpty())
    }

    @Test
    fun resetSwipeAlwaysResetsActivePreviewEvenWhenSummarySwipeDisabledMidGesture() {
        val host = FakeHost()
        val big = Any()
        val small = Any()
        val extra = Any()
        host.keys[big] = "big"
        host.keys[small] = "small"
        host.keys[extra] = "extra"
        host.kinds[big] = IslandStateKind.BIG
        host.kinds[small] = IslandStateKind.SMALL
        host.kinds[extra] = IslandStateKind.HIDDEN
        host.slots[IslandSlot.BIG] = big
        host.slots[IslandSlot.SMALL] = small

        val (runtime, session) = newRuntime(host)
        session.slot.extras = listOf(extra)
        session.interaction.gesture.begin("extra")

        // Swipe left starts a preview on the third island (extra).
        assertTrue(runtime.gestures.handleSwipe(session, x = -60f, y = 0f))
        assertEquals(listOf(extra), host.swipedViews)

        // A transient showOnce appears before the finger lifts, disabling summarySwipe mid-gesture.
        host.showOnceView = Any()
        assertTrue(runtime.gestures.resetSwipe(session))
        assertEquals(listOf(extra), host.resetViews)
        assertNull(session.interaction.swipePreview)
        assertNull(session.interaction.summaryTracking)
    }

    @Test
    fun cancelTouchResetsActiveSwipePreview() {
        val host = FakeHost()
        val big = Any()
        val small = Any()
        val extra = Any()
        host.keys[big] = "big"
        host.keys[small] = "small"
        host.keys[extra] = "extra"
        host.kinds[big] = IslandStateKind.BIG
        host.kinds[small] = IslandStateKind.SMALL
        host.kinds[extra] = IslandStateKind.HIDDEN
        host.slots[IslandSlot.BIG] = big
        host.slots[IslandSlot.SMALL] = small

        val (runtime, session) = newRuntime(host)
        session.slot.extras = listOf(extra)
        session.interaction.gesture.begin("extra")

        assertTrue(runtime.gestures.handleSwipe(session, x = -50f, y = 0f))
        assertEquals(listOf(extra), host.swipedViews)

        runtime.gestures.routeWindowTouch(session, TouchInput(TouchInput.CANCEL, 0f, 0f))
        assertEquals(listOf(extra), host.resetViews)
        assertNull(session.interaction.swipePreview)
        assertNull(session.interaction.summaryTracking)
    }

    @Test
    fun handleAppEventClearsSummaryTracking() {
        val host = FakeHost()
        val big = Any()
        host.keys[big] = "big"
        host.kinds[big] = IslandStateKind.BIG
        host.slots[IslandSlot.BIG] = big

        val (runtime, session) = newRuntime(host)
        session.interaction.summaryTracking = true
        session.interaction.gesture.cancel()

        assertTrue(runtime.gestures.handleAppEvent(session, listOf(big), host.swipeLeftEvent))
        assertNull(session.interaction.summaryTracking)
    }

    @Test
    fun materialBinderRefreshesWhenNotInFullRowOrWhenDeparting() {
        assertTrue(ThreeIslandMaterialBinder.shouldRefreshMaterial(fullRow = false, departing = false))
        assertTrue(ThreeIslandMaterialBinder.shouldRefreshMaterial(fullRow = true, departing = true))
        assertFalse(ThreeIslandMaterialBinder.shouldRefreshMaterial(fullRow = true, departing = false))
    }

    @Test
    fun cancelTouchFollowedByNativeResetSwipeResetsTargetExactlyOnce() {
        val host = FakeHost()
        val big = Any()
        val small = Any()
        val extra = Any()
        host.keys[big] = "big"
        host.keys[small] = "small"
        host.keys[extra] = "extra"
        host.kinds[big] = IslandStateKind.BIG
        host.kinds[small] = IslandStateKind.SMALL
        host.kinds[extra] = IslandStateKind.HIDDEN
        host.slots[IslandSlot.BIG] = big
        host.slots[IslandSlot.SMALL] = small

        val (runtime, session) = newRuntime(host)
        session.slot.extras = listOf(extra)
        session.interaction.gesture.begin("extra")

        assertTrue(runtime.gestures.handleSwipe(session, x = -50f, y = 0f))
        assertEquals(listOf(extra), host.swipedViews)

        // Window dispatchTouchEvent(ACTION_CANCEL) runs before TouchInteractor.onTouchEvent(CANCEL).
        runtime.gestures.routeWindowTouch(session, TouchInput(TouchInput.CANCEL, 0f, 0f))
        assertEquals(listOf(extra), host.resetViews)

        // Immediately afterwards SwipeEventCoordinator.resetSwipe runs; SummaryGestureBinder must consume it
        // so native SwipeEventCoordinator does not reset the same view a second time.
        val consumedByBinder = runtime.gestures.resetSwipe(session)
        if (!consumedByBinder) {
            // Simulate native SwipeEventCoordinator.resetSwipe fallback when binder returns false.
            host.resetSwipe(extra)
        }
        assertTrue(consumedByBinder)
        assertEquals(listOf(extra), host.resetViews)
    }

    @Test
    fun resetSwipeKeepsSwipePreviewUntilHostResetFinishesUnderTouchRoutingBinderCondition() {
        val host = FakeHost()
        val hidden = Any()
        host.keys[hidden] = "hidden"
        host.kinds[hidden] = IslandStateKind.HIDDEN
        host.queued += hidden

        val (runtime, session) = newRuntime(host)
        session.scene.layout = ThreeIslandLayout(420, 600, 300, 1040, false, 1440)
        // Touch started on another key (clickKey != key(preview)) while reveal swipe previews
        // the queued hidden island; TouchRoutingBinder only allows resetSwipe while
        // session.interaction.swipePreview === view.
        session.interaction.gesture.begin("other")

        // Mirror TouchRoutingBinder.kt:71-75 exactly.
        host.resetSwipeGate = { view ->
            val scoped = runtime.enabled(session) && session.scene.layout != null &&
                !session.interaction.gesture.allows(runtime.key(view)) &&
                session.interaction.swipePreview !== view
            !scoped
        }

        assertTrue(runtime.gestures.handleSwipe(session, x = 60f, y = 0f))
        assertEquals(listOf(hidden), host.swipedViews)
        assertFalse(session.interaction.gesture.allows(runtime.key(hidden)))

        // During resetSwipe, swipePreview must remain set until host.resetSwipe(preview) finishes.
        assertTrue(runtime.gestures.resetSwipe(session))
        assertEquals(listOf(hidden), host.resetViews)
        assertNull(session.interaction.swipePreview)
        assertNull(session.interaction.summaryTracking)
    }

    @Test
    fun resetSwipeWithExpandedCardCleansStalePreviewWithoutBlockingNativeExpandedReset() {
        val host = FakeHost()
        val expanded = Any()
        val extra = Any()
        host.keys[expanded] = "expanded"
        host.keys[extra] = "extra"
        host.kinds[expanded] = IslandStateKind.OTHER
        host.kinds[extra] = IslandStateKind.HIDDEN
        host.slots[IslandSlot.EXPANDED] = expanded

        val (runtime, session) = newRuntime(host)
        session.slot.extras = listOf(extra)
        session.scene.layout = ThreeIslandLayout(420, 600, 300, 1040, false, 1440)
        session.interaction.gesture.begin("expanded", expanded = true)
        session.interaction.swipePreview = extra
        session.interaction.summaryTracking = true

        // Mirror TouchRoutingBinder.kt:71-75 so preview reset must not be swallowed either.
        host.resetSwipeGate = { view ->
            val scoped = runtime.enabled(session) && session.scene.layout != null &&
                !session.interaction.gesture.allows(runtime.key(view)) &&
                session.interaction.swipePreview !== view
            !scoped
        }

        // Must clean stale preview, yet return false so native expanded card resetSwipe still runs.
        assertFalse(runtime.gestures.resetSwipe(session))
        assertEquals(listOf(extra), host.resetViews)
        assertNull(session.interaction.swipePreview)
        assertNull(session.interaction.summaryTracking)
    }
}
