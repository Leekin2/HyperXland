// SPDX-License-Identifier: GPL-3.0-only
// Adapted from HyperTweak (TakeKazeX and contributors) for HyperIsland, 2026-12-05.
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.hooks

import android.view.MotionEvent
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.NativeIslandAccess

/** Resolve and validate every target before mutating, then install in one fixed order. */
internal class IslandHookPlan(private val context: IslandHookContext) {
    private val access = context.access

    fun validate() = validate(access)

    fun install() {
        TemplatePublicationBinder.install(context)
        TransactionBinder.install(context)
        ConfigurationBinder.install(context)
        TemplateBindingBinder.install(context)
        MeasurementBinder.install(context)
        CoordinatesBinder.install(context)
        RegionBinder.install(context)
        TouchRoutingBinder.install(context)
        SummaryGestureBinder.install(context)
        PresentationBinder.install(context)
    }

    companion object {
        /** Validates every contract and binder member before any hook is installed. */
        fun validate(access: NativeIslandAccess) {
            fun verify(condition: Boolean, detail: String) {
                check(condition) { "IslandHookPlan.validate failed: $detail" }
            }
            val handle = access.method(access.coordinator, "handleEvent")
            verify(handle.parameterTypes.toList() == listOf(access.event, access.content), "handleEvent params")
            verify(access.method(access.handler, "stop").parameterCount == 0, "handler.stop")
            verify(access.method(access.handler, "addState").parameterCount == 2, "handler.addState")
            verify(access.method(access.window, "onConfigChanged").parameterCount == 1, "window.onConfigChanged")
            verify(access.windowAttached.parameterCount == 0, "window.onAttachedToWindow")
            verify(access.method(access.window, "dispatchTouchEvent").parameterTypes.first() == MotionEvent::class.java, "window.dispatchTouchEvent")
            verify(access.method(access.window, "collapse").parameterTypes.first() == String::class.java, "window.collapse")
            verify(access.method(access.content, "initBigIslandView").parameterCount == 0, "content.initBigIslandView")
            verify(access.method(access.fake, "setFakeSecondLayout").parameterCount == 1, "fake.setFakeSecondLayout")
            verify(access.method(access.touch, "onInterceptTouchEvent").parameterTypes.first() == MotionEvent::class.java, "touch.onInterceptTouchEvent")
            verify(access.method(access.touch, "performClick").parameterCount == 0, "touch.performClick")
            verify(access.method(access.content, "calculateBigIslandWidth").parameterCount == 0, "content.calculateBigIslandWidth")
            verify(access.method(access.helper, "calculateBigIslandWidth").parameterCount == 1, "helper.calculateBigIslandWidth")
            verify(access.method(access.content, "getSmallIslandViewWidth").parameterCount == 0, "content.getSmallIslandViewWidth")
            verify(access.method(access.fake, "getSmallIslandViewWidth").parameterCount == 0, "fake.getSmallIslandViewWidth")
            verify(access.method(access.content, "getSmallIslandViewWidth").returnType == Int::class.javaPrimitiveType, "content.getSmallIslandViewWidth return")
            verify(access.method(access.content, "getSmallIslandRect").parameterCount == 1, "content.getSmallIslandRect")
            verify(access.method(access.content, "onIslandClick").parameterCount == 0, "content.onIslandClick")
            verify(access.method(access.content, "onSwipe").parameterCount == 5, "content.onSwipe")
            verify(access.method(access.content, "resetSwipe").parameterCount == 1, "content.resetSwipe")
            verify(access.method(access.content, "doBigIslandAnim").parameterCount > 8, "content.doBigIslandAnim")
            verify(access.method(access.content, "getFixedCutoutWidth").parameterCount == 0, "content.getFixedCutoutWidth")
            verify(access.method(access.content, "getState").parameterCount == 0, "content.getState")
            verify(access.method(access.content, "getLastState").parameterCount == 0, "content.getLastState")
            verify(access.method(access.content, "getCurrentBigIslandX").parameterCount == 1, "content.getCurrentBigIslandX")
            verify(access.method(access.content, "getCurrentBigIslandWidth").parameterCount == 1, "content.getCurrentBigIslandWidth")
            verify(access.method(access.coords, "getSmallIslandX").parameterCount == 0, "coords.getSmallIslandX")
            verify(access.method(access.anim, "getSmallIslandX").parameterCount == 0, "anim.getSmallIslandX")
            verify(access.method(access.anim, "onStateChange").parameterCount == 1, "anim.onStateChange")
            verify(access.method(access.coordinator, "getSmallBigIslandRegion").parameterCount == 0, "coordinator.getSmallBigIslandRegion")
            verify(access.method(access.coordinator, "computeIslandRegion").parameterCount == 0, "coordinator.computeIslandRegion")
            verify(access.method(access.coordinator, "hasIsland").parameterCount == 1, "coordinator.hasIsland")
            verify(access.method(access.coordinator, "getBigIsLandAndSmallIsLandList").parameterCount == 0, "coordinator.getBigIsLandAndSmallIsLandList")
            verify(access.method(access.coordinator, "isBigOrSmallIsland").parameterCount == 1, "coordinator.isBigOrSmallIsland")
            verify(access.method(access.coordinator, "dispatchSwipe").parameterCount == 3, "coordinator.dispatchSwipe")
            verify(access.method(access.coordinator, "setShadow").parameterCount == 0, "coordinator.setShadow")
            verify(access.method(access.swipe, "handleAppEvent").parameterCount == 3, "swipe.handleAppEvent")
            verify(access.method(access.swipe, "handleSwipe").parameterCount == 4, "swipe.handleSwipe")
            verify(access.method(access.swipe, "resetSwipe").parameterCount == 3, "swipe.resetSwipe")
            verify(access.method(access.gestureAnimator, "onPressSmallIsland").parameterCount == 1, "gestureAnimator.onPressSmallIsland")
            verify(access.method(access.gestureAnimator, "resetPressSmallIsland").parameterCount == 0, "gestureAnimator.resetPressSmallIsland")
            verify(access.method(access.resolver, "resolve").parameterCount == 3, "resolver.resolve")
            verify(access.widthSetTo.returnType == access.widthTween.returnType, "widthSetTo return")
            verify(access.delegateLifecycle.declaringClass == access.delegate, "delegateLifecycle declaringClass")
            verify(access.statusWidths.declaringClass == access.base, "statusWidths declaringClass")
            verify(access.templateSideWidths.values.distinct().size == 2, "templateSideWidths distinct")
        }
    }
}
