package io.github.leekin2.xhyperisland.xposed.hook.SystemUI

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.view.View
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandBackgroundHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandBlurHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.IslandMaterialTransitionPolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.MediaCardBackgroundPolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.UpdateBackgroundMethod
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.IslandBlurRuntime
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.lifecycle.IslandStateResolver
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.model.IslandType
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.SoftGlass.SoftGlassController
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/** Keeps custom island visuals visible while SystemUI animates its fake transition views. */
object IslandTransitionVisualHook : BaseHook() {
    private const val TAG = "HyperIsland[TransitionVisual]"
    private const val FAKE_VIEW_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandContentFakeView"
    private const val ANIMATION_DELEGATE_CLASS =
        "miui.systemui.dynamicisland.anim.DynamicIslandAnimationDelegate"
    private const val SELF_BLUR_COMPANION_CLASS =
        "miui.systemui.dynamicisland.anim.DynamicIslandAnimationController\$Companion"
    private const val NO_FAKE_SLOT = "HIDDEN"
    private const val MAX_FAKE_SELECTIONS = 128
    private val FAKE_VIEW_ANIMATOR_CLASSES = arrayOf(
        "miui.systemui.dynamicisland.anim.ui.animator.FakeViewAnimator",
        "miui.systemui.dynamicisland.anim.p110ui.animator.FakeViewAnimator",
        "miui.systemui.dynamicisland.anim.p120ui.animator.FakeViewAnimator",
    )

    private val mainHandler = SafeHandler(TAG)
    // Tracking reset hides fake BEFORE making real visible, unlike the window-animation handoff.
    private val trackingHandoff = ThreadLocal<View>()
    private val hookedFakeClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val hookedDelegateClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val hookedAnimatorClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val hookedSelfBlurClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val fakeViews = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    )
    private val targets = Collections.synchronizedMap(
        WeakHashMap<View, TransitionTarget>()
    )
    private val fakeSlotTypes = Collections.synchronizedMap(
        WeakHashMap<View, String>()
    )
    private val activeFakeTypes = Collections.synchronizedMap(
        WeakHashMap<Any, String>()
    )
    private val fakeTransitionEpochs = Collections.synchronizedMap(
        WeakHashMap<Any, Long>()
    )
    private var nextTransitionEpoch = 0L
    private val fakeLayerTargets = Collections.synchronizedMap(
        WeakHashMap<Any, FakeLayerTarget>()
    )
    private val opaqueHandoffBackgrounds = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    )

    private fun beginFakeTransition(fakeView: Any): Long = synchronized(fakeTransitionEpochs) {
        nextTransitionEpoch++
        fakeTransitionEpochs[fakeView] = nextTransitionEpoch
        nextTransitionEpoch
    }

    private fun currentFakeTransitionEpoch(fakeView: Any): Long = synchronized(fakeTransitionEpochs) {
        fakeTransitionEpochs[fakeView] ?: 0L
    }
    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        hookPlugin(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { classLoader ->
            hookPlugin(module, classLoader)
        }
    }

    override fun onConfigChanged() {
        // IslandBlurHook is registered first and owns the single shared snapshot reload.
        // Reloading it again here increments the revision twice and resubmits every fake slot.
        mainHandler.post { safely(TAG) { refreshImageBackgrounds() } }
    }

    internal fun refreshImageBackgrounds() {
        synchronized(fakeViews) { fakeViews.toList() }.forEach { fakeView ->
            refreshFakeView(fakeView)
        }
    }

    private fun hookPlugin(module: XposedModule, classLoader: ClassLoader) {
        val fakeClass = runCatching {
            Class.forName(FAKE_VIEW_CLASS, false, classLoader)
        }.getOrNull() ?: return
        val access = fakeAccess(fakeClass)
        if (!hookedFakeClasses.add(fakeClass)) {
            hookAnimationClasses(module, classLoader, access)
            return
        }
        hookDeclaredRefreshAfter(module, fakeClass, "onFinishInflate") { owner ->
            fakeViews.add(owner)
            refreshFakeView(owner, access)
            if ((owner as? View)?.visibility == View.VISIBLE) {
                armRealBackgroundHandoff(owner, access)
            }
        }
        hookDeclaredRefreshAfter(
            module,
            fakeClass,
            "updateLiveUpdateExpandedView",
            Boolean::class.javaPrimitiveType!!,
        ) { owner ->
            refreshFakeView(owner, access)
        }
        hookFakeVisibility(module, fakeClass, access)
        hookTrackingHandoff(module, fakeClass, access)
        hookRestoreFakeBackground(module, fakeClass, access)
        hookSelfBlurSource(module, classLoader)
        hookDeclaredRefreshAfter(module, fakeClass, "onDetachedFromWindow") { owner ->
            releaseFakeView(owner, access)
        }

        hookAnimationClasses(module, classLoader, access)
        log(module) { "fake island transition visuals hooked" }
    }

    private fun hookAnimationClasses(
        module: XposedModule,
        classLoader: ClassLoader,
        access: FakeViewAccess,
    ) {
        hookAnimationDelegate(module, classLoader, access)
        hookFakeViewAnimator(module, classLoader, access)
    }

    private fun hookAnimationDelegate(
        module: XposedModule,
        classLoader: ClassLoader,
        access: FakeViewAccess,
    ) {
        val delegateClass = runCatching {
            Class.forName(ANIMATION_DELEGATE_CLASS, false, classLoader)
        }.getOrNull() ?: return
        if (!hookedDelegateClasses.add(delegateClass)) return
        val backgroundClass = runCatching {
            Class.forName(
                "miui.systemui.dynamicisland.DynamicIslandBackgroundView",
                false,
                classLoader,
            )
        }.getOrNull()
        if (backgroundClass != null) hookHandoffBackgroundAlpha(module, backgroundClass)
        val getFakeView = findMethod(delegateClass, "getFakeView") ?: return
        val hasDedicatedFakeAnimator = findMethod(delegateClass, "getFakeViewAnimator") != null ||
            findFirstClass(classLoader, FAKE_VIEW_ANIMATOR_CLASSES) != null
        val refreshMethods = if (hasDedicatedFakeAnimator) {
            emptySequence<String>()
        } else {
            sequenceOf("updateFakeViewAnimState", "containerScheduleUpdate", "scheduleUpdate")
        }
        refreshMethods.forEach { name ->
            val method = delegateClass.declaredMethods.firstOrNull {
                it.name == name && it.parameterCount == 0
            } ?: return@forEach
            runCatching {
                hookRefreshAfter(module, method) { delegate ->
                    val fakeView = runCatching { getFakeView.invoke(delegate) }.getOrNull()
                        ?: return@hookRefreshAfter
                    if (fakeView is View && fakeView.visibility != View.VISIBLE) {
                        return@hookRefreshAfter
                    }
                    fakeViews.add(fakeView)
                    armRealBackgroundHandoff(fakeView, access)
                    refreshFakeView(fakeView, access)
                }
            }.onFailure { error ->
                logError(module, "failed to hook ${delegateClass.name}.$name: ${error.brief()}")
            }
        }
    }

    /**
     * FakeViewAnimator and IslandPropertyUpdater converge here before View.setMiSelfBlur().
     * Skipping either caller can leave an earlier 40/100 value on a reused RenderNode, so clear
     * the actual property at this single source while leaving alpha/geometry animation intact.
     */
    private fun hookSelfBlurSource(module: XposedModule, classLoader: ClassLoader) {
        val companionClass = runCatching {
            Class.forName(SELF_BLUR_COMPANION_CLASS, false, classLoader)
        }.getOrNull() ?: return
        if (!hookedSelfBlurClasses.add(companionClass)) return
        companionClass.declaredMethods
            .filter { method ->
                method.name == "setMiSelfBlurCompat" &&
                    method.parameterCount == 2 &&
                    View::class.java.isAssignableFrom(method.parameterTypes[0])
            }
            .forEach { method ->
                runCatching {
                    method.isAccessible = true
                    module.profiledHook("IslandTransitionVisualHook", method).intercept { chain ->
                        if (chain.args.getOrNull(1) == 0) return@intercept chain.proceed()
                        val view = chain.args.getOrNull(0) as? View
                        if (view != null && ownsSoftGlass(view)) {
                            // Keep SystemUI's own reflection/error handling and change only the
                            // conflicting value. Calling the source with zero also clears a value
                            // left before this View acquired SOFT ownership.
                            return@intercept chain.proceed(arrayOf(view, 0))
                        }
                        chain.proceed()
                    }
                }.onFailure { error ->
                    logError(module, "failed to hook ${companionClass.name}.${method.name}: ${error.brief()}")
                }
            }
    }

    private fun ownsSoftGlass(view: View): Boolean {
        // A View can still own SOFT while a configuration change is clearing its material.
        if (!IslandBlurRuntime.configStore.anySoftGlass && !SoftGlassController.isManaged(view)) return false
        // OS3 uses the Gaussian fallback for the same SOFT config. Its self-blur animation is
        // stock behavior and must not be affected by the OS4 Bionics-only source interception.
        if (!SoftGlassController.isSystemBionicsActive(view)) return false
        val typeName = fakeSlotTypes[view]
            ?: IslandStateResolver.forView(view)?.name
        if (MediaCardBackgroundPolicy.usesSystemBackground(typeName, MediaCardBackgroundPolicy.contentOwner(view))) {
            return false
        }
        if (SoftGlassController.isManaged(view)) return true
        typeName ?: return false
        return IslandBlurRuntime.transitionBlurController.isSoftGlass(typeName)
    }

    /** Keeps fake geometry and mask ownership aligned with the system animator. */
    private fun hookFakeViewAnimator(
        module: XposedModule,
        classLoader: ClassLoader,
        access: FakeViewAccess,
    ) {
        val delegateClass = runCatching { classLoader.loadClass(ANIMATION_DELEGATE_CLASS) }.getOrNull()
        val animatorClass = delegateClass?.let { findMethod(it, "getFakeViewAnimator")?.returnType }
            ?: findFirstClass(classLoader, FAKE_VIEW_ANIMATOR_CLASSES) ?: return
        val getFakeView = findMethod(animatorClass, "getFakeView") ?: return
        if (!hookedAnimatorClasses.add(animatorClass)) return
        log(module) { "fake animator source hooked class=${animatorClass.name}" }

        animatorClass.declaredMethods.forEach { method ->
            val targetType = when (method.name) {
                "fakeViewToExpanded", "fakeViewToNormalExpanded" -> "EXPAND"
                "fakeViewToBigIsland" -> "BIG"
                "fakeViewToSmallIsland" -> "SMALL"
                "fakeViewToHidden", "fakeViewToDeleted" -> NO_FAKE_SLOT
                else -> return@forEach
            }
            runCatching {
                method.isAccessible = true
                module.profiledHook("IslandTransitionVisualHook", method).intercept { chain ->
                    val fakeView = runCatching { getFakeView.invoke(chain.thisObject) as? View }.getOrNull()
                        ?: return@intercept chain.proceed()
                    synchronized(activeFakeTypes) {
                        if (fakeView in activeFakeTypes || activeFakeTypes.size < MAX_FAKE_SELECTIONS) {
                            activeFakeTypes[fakeView] = targetType
                        }
                    }
                    beginFakeTransition(fakeView)
                    val result = chain.proceed()
                    fakeViews.add(fakeView)
                    refreshFakeView(fakeView, access)
                    result
                }
            }.onFailure { error ->
                logError(module, "failed to hook ${animatorClass.name}.${method.name}: ${error.brief()}")
            }
        }

        animatorClass.declaredMethods
            .firstOrNull { it.name == "updateFakeViewAnimState" && it.parameterCount == 0 }
            ?.let { method ->
                runCatching {
                    hookRefreshAfter(module, method) { animator ->
                        val fakeView = runCatching { getFakeView.invoke(animator) }.getOrNull()
                            ?: return@hookRefreshAfter
                        updateFakeFrame(fakeView, access)
                    }
                }.onFailure { error ->
                    logError(module, "failed to hook ${animatorClass.name}.${method.name}: ${error.brief()}")
                }
            }
    }

    private fun hookDeclaredRefreshAfter(
        module: XposedModule,
        clazz: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
        refresh: (Any) -> Unit,
    ) {
        val method = runCatching {
            clazz.getDeclaredMethod(name, *parameterTypes)
        }.getOrNull() ?: return
        runCatching {
            hookRefreshAfter(module, method, refresh)
        }.onFailure { error ->
            logError(module, "failed to hook ${clazz.name}.$name: ${error.brief()}")
        }
    }

    private fun hookRefreshAfter(
        module: XposedModule,
        method: Method,
        refresh: (Any) -> Unit,
    ) {
        method.isAccessible = true
        module.profiledHook("IslandTransitionVisualHook", method).intercept { chain ->
            val result = chain.proceed()
            chain.thisObject?.let { owner ->
                runCatching { refresh(owner) }.onFailure { error ->
                    logError(module, "${method.declaringClass.name}.${method.name} refresh failed: ${error.brief()}")
                }
            }
            result
        }
    }

    private fun refreshFakeView(fakeView: Any) {
        refreshFakeView(fakeView, fakeAccess(fakeView.javaClass))
    }

    internal fun refreshThreeIslandSoftGlass(fake: View) {
        if (fake.javaClass !in hookedFakeClasses || !fake.isShown) return
        val access = fakeAccess(fake.javaClass)
        val type = renderedFakeType(fake, access) ?: return
        if (!IslandBlurRuntime.transitionBlurController.isSoftGlass(type)) return
        refreshFakeView(fake, access)
        access.viewFor(fake, type)?.invalidateOutline()
    }

    private fun fakeAccess(clazz: Class<*>) = FakeViewAccess(
        small = findMethod(clazz, "getFakeSmallIsland"),
        big = findMethod(clazz, "getFakeBigIsland"),
        expand = findMethod(clazz, "getFakeExpandedView"),
        container = findMethod(clazz, "getFakeContainer"),
        mask = findMethod(clazz, "getFakeMask"),
        realView = findMethod(clazz, "getRealView"),
        state = findMethod(clazz, "getState"),
    )

    /** The animator owns fake Bionics slots even when updateExpandedViewMaterial refreshes all of them. */
    internal fun handleFakeSoftBackground(owner: View, target: View, typeName: String): Boolean {
        if (owner.javaClass !in hookedFakeClasses) return false
        if (!owner.isShown || target.visibility != View.VISIBLE) return true
        val access = fakeAccess(owner.javaClass)
        if (renderedFakeType(owner, access) == typeName && access.viewFor(owner, typeName) === target) {
            targets[target]?.materialRevision = -1
            refreshFakeView(owner, access)
        }
        return true
    }

    private fun hookFakeVisibility(
        module: XposedModule,
        fakeClass: Class<*>,
        access: FakeViewAccess,
    ) {
        val method = runCatching {
            fakeClass.getDeclaredMethod("setVisibility", Int::class.javaPrimitiveType!!)
        }.getOrNull() ?: return
        runCatching {
            method.isAccessible = true
            module.profiledHook("IslandTransitionVisualHook", method).intercept { chain ->
                val owner = chain.thisObject as? View ?: return@intercept chain.proceed()
                val nextVisibility = chain.args.getOrNull(0) as? Int
                val leaving = owner.visibility == View.VISIBLE && nextVisibility != View.VISIBLE
                val entering = owner.visibility != View.VISIBLE && nextVisibility == View.VISIBLE
                if (leaving && nextVisibility == View.INVISIBLE) {
                    prepareRealBackground(owner, access)
                }
                val result = chain.proceed()
                if (leaving) {
                    // Commit the real target exposed by SystemUI before releasing the fake lease.
                    prepareRealSoftGlass(owner, access)
                    if (access.realStateType(owner) == null) {
                        realBackground(owner, access)?.let(opaqueHandoffBackgrounds::remove)
                    }
                    // Always clear the previous slot selection when the fake view hides, including
                    // NO_FAKE_SLOT, so the next transition starts from the real destination state.
                    activeFakeTypes.remove(owner)
                    beginFakeTransition(owner)
                } else if (entering) {
                    beginFakeTransition(owner)
                }
                if (trackingHandoff.get() !== owner) refreshFakeView(owner, access)
                result
            }
        }.onFailure { error ->
            logError(module, "failed to hook ${fakeClass.name}.setVisibility: ${error.brief()}")
        }
    }

    private fun hookTrackingHandoff(
        module: XposedModule,
        fakeClass: Class<*>,
        access: FakeViewAccess,
    ) {
        hookDeclaredRefreshAfter(module, fakeClass, "onTrackingFakeViewStart") { owner ->
            synchronized(activeFakeTypes) {
                if (owner in activeFakeTypes || activeFakeTypes.size < MAX_FAKE_SELECTIONS) {
                    activeFakeTypes[owner] = "EXPAND"
                }
            }
            beginFakeTransition(owner)
            refreshFakeView(owner, access)
        }
        val reset = findMethod(fakeClass, "updateExpandedFakeViewToReal") ?: return
        module.profiledHook("IslandTransitionVisualHook", reset).intercept { chain ->
            val owner = chain.thisObject as? View ?: return@intercept chain.proceed()
            val previous = trackingHandoff.get()
            trackingHandoff.set(owner)
            try {
                chain.proceed()
            } finally {
                // Native reset has now exposed real and its background. Acquire its material
                // and sampler before refreshFakeView releases the outgoing fake slot.
                runCatching { prepareRealSoftGlass(owner, access) }.onFailure {
                    logError(module, "tracking handoff failed: ${it.brief()}")
                }
                if (previous == null) trackingHandoff.remove() else trackingHandoff.set(previous)
                runCatching { refreshFakeView(owner, access) }.onFailure {
                    logError(module, "tracking fake cleanup failed: ${it.brief()}")
                }
            }
        }
    }

    private fun armRealBackgroundHandoff(fakeView: Any, access: FakeViewAccess) {
        val background = realBackground(fakeView, access) ?: return
        val typeName = access.realStateType(fakeView)
        if (typeName == null || MediaCardBackgroundPolicy.usesSystemBackground(typeName, access.realView(fakeView)) ||
            IslandBlurRuntime.transitionBlurController.isEnabled(typeName)
        ) {
            opaqueHandoffBackgrounds.remove(background)
        } else {
            opaqueHandoffBackgrounds.add(background)
        }
    }

    private fun prepareRealBackground(fakeView: Any, access: FakeViewAccess) {
        val typeName = access.realStateType(fakeView) ?: return
        val backgroundView = realBackground(fakeView, access) ?: return
        if (MediaCardBackgroundPolicy.usesSystemBackground(typeName, access.realView(fakeView)) ||
            IslandBlurRuntime.transitionBlurController.isEnabled(typeName)
        ) {
            opaqueHandoffBackgrounds.remove(backgroundView)
            return
        }
        val alphaField = findField(backgroundView.javaClass, "backgroundAlpha") ?: return
        opaqueHandoffBackgrounds.add(backgroundView)
        runCatching {
            alphaField.setFloat(backgroundView, 1f)
            findMethod(backgroundView.javaClass, "scheduleUpdate")?.invoke(backgroundView)
            backgroundView.invalidate()
        }
        backgroundView.post { safely(TAG) { opaqueHandoffBackgrounds.remove(backgroundView) } }
    }

    private fun prepareRealSoftGlass(fakeView: Any, access: FakeViewAccess) {
        val realView = access.realView(fakeView) ?: return
        val typeName = access.realStateType(fakeView) ?: return
        if (MediaCardBackgroundPolicy.usesSystemBackground(typeName, realView)) return
        val getterName = when (typeName) {
            "SMALL" -> "getSmallIslandView"
            "BIG" -> "getBigIslandView"
            "EXPAND" -> "getExpandedView"
            else -> return
        }
        val target = findMethod(realView.javaClass, getterName)
            ?.let { runCatching { it.invoke(realView) as? View }.getOrNull() }
            ?: return
        val controller = IslandBlurRuntime.transitionBlurController
        if (!controller.isSoftGlass(typeName) || !target.isShown) return
        if (!controller.isApplied(target, typeName) && !controller.apply(target, typeName)) return
        SoftGlassController.beginRendering(target)
        IslandBlurHook.clearSoftGlassOuter(realView, "fake-to-real")
        IslandBackgroundHook.clearCommittedSoftLayers(realView, typeName)
    }

    private fun realBackground(fakeView: Any, access: FakeViewAccess): View? {
        val realView = access.realView(fakeView) ?: return null
        return findMethod(realView.javaClass, "getBackgroundView")
            ?.let { runCatching { it.invoke(realView) as? View }.getOrNull() }
    }

    private fun hookHandoffBackgroundAlpha(module: XposedModule, backgroundClass: Class<*>) {
        val method = runCatching {
            backgroundClass.getDeclaredMethod(
                "alphaAnimation",
                Float::class.javaPrimitiveType!!,
            )
        }.getOrNull() ?: return
        val alphaField = findField(backgroundClass, "backgroundAlpha") ?: return
        val scheduleUpdate = findMethod(backgroundClass, "scheduleUpdate")
        runCatching {
            method.isAccessible = true
            module.profiledHook("IslandTransitionVisualHook", method).intercept { chain ->
                val backgroundView = chain.thisObject
                if (!opaqueHandoffBackgrounds.contains(backgroundView) ||
                    IslandBackgroundHook.usesSystemBackground(backgroundView as? View)
                ) {
                    return@intercept chain.proceed()
                }
                alphaField.setFloat(backgroundView, 1f)
                scheduleUpdate?.invoke(backgroundView)
                (backgroundView as? View)?.invalidate()
                null
            }
        }.onFailure { error ->
            logError(module, "failed to hook ${backgroundClass.name}.alphaAnimation: ${error.brief()}")
        }
    }

    private fun refreshFakeView(
        fakeView: Any,
        access: FakeViewAccess,
    ) {
        val rootVisible = (fakeView as? View)?.isShown == true
        val type = if (rootVisible) renderedFakeType(fakeView, access) else null
        if (rootVisible) armRealBackgroundHandoff(fakeView, access)
        val activeView = type?.let { access.viewFor(fakeView, it) }
            ?.takeIf { it.visibility == View.VISIBLE }
        val stockMedia = MediaCardBackgroundPolicy.usesSystemBackground("EXPAND", fakeView)
        if (type != null && activeView != null && !(stockMedia && type == "EXPAND")) {
            // Acquire the destination before a previous slot can release the last window lease.
            fakeSlotTypes[activeView] = type
            applyFakeVisual(fakeView, activeView, type)
            if (SoftGlassController.isManaged(activeView)) releaseHiddenRealSoftGlass(fakeView, access)
        }
        val activeSlotHasSoftGlass = activeView != null && SoftGlassController.isManaged(activeView)
        access.forEach(fakeView) { typeName, view ->
            fakeSlotTypes[view] = typeName
            if (stockMedia && typeName == "EXPAND") {
                restoreMediaFakeBackground(fakeView, view)
            } else if (IslandBlurRuntime.transitionBlurController.isManaged(view) &&
                IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                    rootVisible = rootVisible,
                    isActiveSlot = view === activeView,
                    slotVisible = view.visibility == View.VISIBLE,
                    slotAlpha = view.alpha,
                    isSoftGlassSlot = SoftGlassController.isManaged(view),
                    activeSlotHasSoftGlass = activeSlotHasSoftGlass,
                )
            ) {
                IslandBlurRuntime.transitionBlurController.suspend(view)
                targets[view]?.managedVisual = false
            }
        }
        updateFakeLayerMask(fakeView, access, type)
    }

    internal fun hasActiveVisual(view: View): Boolean {
        val target = targets[view] ?: return false
        return target.managedVisual &&
            (view.background != null || IslandBlurRuntime.transitionBlurController.hasManagedSoftGlass(view))
    }

    private fun restoreMediaFakeBackground(owner: Any, view: View) {
        val target = targets.remove(view) ?: return
        val custom = target.customDrawable
        IslandBlurRuntime.transitionBlurController.release(view, preserveSystemSampling = true)
        if (custom != null && view.background === custom) restoreStockBackground(view, target)
        if (target.managedVisual || custom != null) {
            runCatching { UpdateBackgroundMethod.invoke(owner, view) }
        }
    }

    private fun applyFakeVisual(fakeView: Any, view: View, type: String) {
        val controller = IslandBlurRuntime.transitionBlurController
        val target = synchronized(targets) {
            targets.getOrPut(view) { TransitionTarget(view.background) }
        }
        val revision = IslandBlurRuntime.configStore.revision
        val epoch = currentFakeTransitionEpoch(fakeView)
        if (controller.isEnabled(type)) {
            if (target.customDrawable != null) restoreStockBackground(view, target)
            if (target.materialRevision == revision && controller.isApplied(view, type)) {
                target.managedVisual = true
                target.clearFailure()
            } else if (target.hasFailedAttempt(type, revision, epoch)) {
                target.managedVisual = false
            } else {
                val applied = controller.apply(view, type)
                target.managedVisual = applied
                if (applied) {
                    target.materialRevision = revision
                    target.clearFailure()
                    if (controller.isSoftGlass(type)) SoftGlassController.beginRendering(view)
                } else if (view.isAttachedToWindow) {
                    target.recordFailure(type, revision, epoch)
                }
            }
            return
        }
        controller.release(view)
        target.clearFailure()
        val drawable = IslandBackgroundHook.createTransitionBackground(view, type)
        if (drawable != null) {
            if (view.background !== target.customDrawable ||
                !IslandBackgroundHook.sameBackground(target.customDrawable, drawable)
            ) {
                target.customDrawable?.callback = null
                target.customDrawable = drawable
                view.background = drawable
            }
            target.managedVisual = true
        } else {
            restoreStockBackground(view, target)
        }
        target.materialRevision = revision
    }

    private fun updateFakeFrame(fakeView: Any, access: FakeViewAccess) {
        if ((fakeView as? View)?.isShown != true) return
        val type = renderedFakeType(fakeView, access)
        val target = type?.let { access.viewFor(fakeView, it) }
        val controller = IslandBlurRuntime.transitionBlurController
        val systemMedia = target != null && MediaCardBackgroundPolicy.usesSystemBackground(type, fakeView)
        if (systemMedia) {
            restoreMediaFakeBackground(fakeView, target)
            updateFakeLayerMask(fakeView, access, type)
            return
        }
        val activeSlotHasSoftGlass = target != null &&
            target.visibility == View.VISIBLE &&
            SoftGlassController.isManaged(target)
        access.forEach(fakeView) { _, view ->
            if (controller.isManaged(view) &&
                IslandMaterialTransitionPolicy.shouldReleaseInactiveFakeSlot(
                    rootVisible = true,
                    isActiveSlot = view === target && view.visibility == View.VISIBLE,
                    slotVisible = view.visibility == View.VISIBLE,
                    slotAlpha = view.alpha,
                    isSoftGlassSlot = SoftGlassController.isManaged(view),
                    activeSlotHasSoftGlass = activeSlotHasSoftGlass,
                )
            ) {
                controller.suspend(view)
                targets[view]?.managedVisual = false
            }
        }
        val blurEnabled = type != null && controller.isEnabled(type)
        val blurApplied = target != null && blurEnabled && controller.isApplied(target, type)
        val hasTransitionImage = type != null && !blurEnabled && IslandBackgroundHook.hasTransitionBackground(type)
        val targetState = target?.let(targets::get)
        val imageApplied = target != null && targetState?.managedVisual == true &&
            targetState.customDrawable != null && target.background === targetState.customDrawable
        val revision = IslandBlurRuntime.configStore.revision
        val epoch = currentFakeTransitionEpoch(fakeView)
        val materialAttemptFailed = type != null && targetState?.hasFailedAttempt(type, revision, epoch) == true
        if (IslandMaterialTransitionPolicy.shouldRefreshFakeTarget(
                type = type,
                targetVisible = target?.visibility == View.VISIBLE,
                targetAttached = target?.isAttachedToWindow == true,
                usesSystemBackground = false,
                blurEnabled = blurEnabled,
                blurApplied = blurApplied,
                hasTransitionImage = hasTransitionImage,
                imageApplied = imageApplied,
                materialAttemptFailed = materialAttemptFailed,
            )
        ) {
            // Folme's onBegin makes the fake slot visible after fakeViewTo* has returned.
            // Commit any material (Gaussian, Highlight, Liquid, SOFT, or custom image) here
            // so the transition island does not lose its background for the rest of the motion.
            refreshFakeView(fakeView, access)
        } else {
            updateFakeLayerMask(fakeView, access, type)
        }
    }

    /** Prevents restoreFakeViewBackground() from ever installing its two opaque drawables. */
    private fun hookRestoreFakeBackground(
        module: XposedModule,
        fakeClass: Class<*>,
        access: FakeViewAccess,
    ) {
        val method = fakeClass.declaredMethods.firstOrNull {
            it.name == "restoreFakeViewBackground" && it.parameterCount == 0
        } ?: return
        method.isAccessible = true
        module.profiledHook("IslandTransitionVisualHook", method).intercept { chain ->
            val owner = chain.thisObject as? View ?: return@intercept chain.proceed()
            val typeName = renderedFakeType(owner, access)
            val target = typeName?.let { access.viewFor(owner, it) }
            val managed = owner.isShown && target != null &&
                target.visibility == View.VISIBLE &&
                !MediaCardBackgroundPolicy.usesSystemBackground(typeName, owner) &&
                IslandBlurRuntime.transitionBlurController.isSoftGlass(typeName) &&
                SoftGlassController.isManaged(target)
            val result = if (managed) {
                clearSharedFakeLayers(owner, access)
                null
            } else {
                chain.proceed()
            }
            refreshFakeView(owner, access)
            result
        }
    }

    private fun releaseHiddenRealSoftGlass(fakeView: Any, access: FakeViewAccess) {
        val real = access.realView(fakeView) as? View ?: return
        if (real.isShown) return
        IslandType.entries.forEach { type ->
            IslandStateResolver.concreteView(real, type)?.let(SoftGlassController::suspend)
        }
    }

    private fun clearSharedFakeLayers(fakeView: Any, access: FakeViewAccess) {
        val root = fakeView as? View ?: return
        val container = access.container(fakeView)
        val mask = access.mask(fakeView)
        synchronized(fakeLayerTargets) {
            val existing = fakeLayerTargets[fakeView]
            if (existing == null) {
                fakeLayerTargets[fakeView] = FakeLayerTarget(root.background, container?.background, mask?.background)
            } else {
                existing.capture(root.background, container?.background, mask?.background)
            }
        }
        IslandBackgroundHook.clearManagedVisualMask(root)
        if (container !== root && container != null) {
            IslandBackgroundHook.clearManagedVisualMask(container)
        }
        if (mask != null) IslandBackgroundHook.clearManagedVisualMask(mask)
    }

    private fun updateFakeLayerMask(fakeView: Any, access: FakeViewAccess, activeType: String?) {
        val root = fakeView as? View ?: return
        val activeView = activeType?.let { access.viewFor(fakeView, it) }
        val activeVisible = activeView?.visibility == View.VISIBLE
        val hasManagedActiveVisual = activeView != null && activeVisible && hasActiveVisual(activeView)
        var hasVisibleOutgoingManagedVisual = false
        if (root.isShown) {
            access.forEach(fakeView) { _, view ->
                if (view !== activeView && view.visibility == View.VISIBLE && view.alpha > 0.01f &&
                    hasActiveVisual(view)
                ) {
                    hasVisibleOutgoingManagedVisual = true
                }
            }
        }
        val expectsManagedVisual = activeType != null &&
            !MediaCardBackgroundPolicy.usesSystemBackground(activeType, fakeView) &&
            (IslandBlurRuntime.transitionBlurController.isEnabled(activeType) ||
                IslandBackgroundHook.hasTransitionBackground(activeType))
        if (root.isShown && (hasManagedActiveVisual || hasVisibleOutgoingManagedVisual)) {
            clearSharedFakeLayers(fakeView, access)
        } else if (IslandMaterialTransitionPolicy.shouldRestoreSharedFakeLayers(
                rootShown = root.isShown,
                activeType = activeType,
                activeViewVisible = activeVisible,
                hasManagedActiveVisual = hasManagedActiveVisual,
                expectsManagedVisual = expectsManagedVisual,
                hasVisibleOutgoingManagedVisual = hasVisibleOutgoingManagedVisual,
            )
        ) {
            restoreSharedFakeLayers(fakeView, root, access)
        }
    }

    private fun restoreSharedFakeLayers(fakeView: Any, root: View, access: FakeViewAccess) {
        val target = fakeLayerTargets.remove(fakeView) ?: return
        val container = access.container(fakeView)
        val mask = access.mask(fakeView)
        if (root.background == null) root.background = target.rootBackground.restore(root.resources)
        if (container !== root && container != null && container.background == null) {
            container.background = target.containerBackground.restore(container.resources)
        }
        if (mask != null && mask.background == null) {
            mask.background = target.maskBackground.restore(mask.resources)
        }
    }

    private fun renderedFakeType(fakeView: Any, access: FakeViewAccess): String? {
        val destination = activeFakeTypes[fakeView] ?: access.stateType(fakeView) ?: return null
        if (destination == NO_FAKE_SLOT) return null
        if (MediaCardBackgroundPolicy.usesSystemBackground(destination, fakeView)) return destination
        if (!IslandBlurRuntime.transitionBlurController.isSoftGlass(destination)) return destination
        val destinationView = access.viewFor(fakeView, destination)
        if (destinationView != null && destinationView.visibility == View.VISIBLE &&
            SoftGlassController.isManaged(destinationView)
        ) return destination
        var rendered = destination
        var alpha = destinationView?.takeIf { it.visibility == View.VISIBLE }?.alpha ?: 0f
        // The stock animation can keep both children VISIBLE during its alpha crossover. Keep
        // the outgoing material until the destination draws more strongly, then switch once.
        access.forEach(fakeView) { type, view ->
            if (view.visibility == View.VISIBLE && view.alpha > alpha && SoftGlassController.isManaged(view) &&
                !MediaCardBackgroundPolicy.usesSystemBackground(type, fakeView)
            ) {
                rendered = type
                alpha = view.alpha
            }
        }
        return rendered
    }

    private fun releaseFakeView(fakeView: Any, access: FakeViewAccess) {
        fakeViews.remove(fakeView)
        activeFakeTypes.remove(fakeView)
        fakeTransitionEpochs.remove(fakeView)
        fakeLayerTargets.remove(fakeView)
        realBackground(fakeView, access)?.let(opaqueHandoffBackgrounds::remove)
        access.forEach(fakeView) { _, view ->
            IslandBlurRuntime.transitionBlurController.release(view)
            fakeSlotTypes.remove(view)
            targets.remove(view)?.customDrawable?.callback = null
        }
    }

    private fun restoreStockBackground(view: View, target: TransitionTarget) {
        target.customDrawable?.callback = null
        target.customDrawable = null
        val stock = target.stockDrawable.restore(view.resources)
        if (view.background !== stock) view.background = stock
        target.managedVisual = false
    }

    private fun findMethod(
        clazz: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>,
    ): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            runCatching {
                return current.getDeclaredMethod(name, *parameterTypes).apply { isAccessible = true }
            }
            current = current.superclass
        }
        return null
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            runCatching {
                return current.getDeclaredField(name).apply { isAccessible = true }
            }
            current = current.superclass
        }
        return null
    }

    private fun findFirstClass(classLoader: ClassLoader, names: Array<String>): Class<*>? {
        return names.firstNotNullOfOrNull { name ->
            runCatching { Class.forName(name, false, classLoader) }.getOrNull()
        }
    }

    private class FakeViewAccess(
        private val small: Method?,
        private val big: Method?,
        private val expand: Method?,
        private val container: Method?,
        private val mask: Method?,
        private val realView: Method?,
        private val state: Method?,
    ) {
        fun container(owner: Any): View? = invokeView(owner, container)

        fun mask(owner: Any): View? = invokeView(owner, mask)

        fun realView(owner: Any): Any? = runCatching { realView?.invoke(owner) }.getOrNull()

        fun realStateType(owner: Any): String? {
            val real = realView(owner) ?: return null
            val name = stateName(real)
            // AppExpanded and MiniWindowExpanded are window animation states, not real slots.
            if (name.contains("AppExpanded") || name.contains("MiniWindowExpanded")) return null
            return typeForState(name)
        }

        fun stateType(owner: Any): String? {
            // The fake object can retain its previous state during a handoff. SystemUI makes
            // the destination decision from DynamicIslandContentView, so prefer that state
            // and only fall back to the fake object's inherited field.
            val name = realView(owner)?.let(::stateName).orEmpty().ifEmpty { stateName(owner) }
            return typeForState(name)
        }

        private fun stateName(owner: Any): String =
            runCatching { state?.invoke(owner)?.javaClass?.simpleName }.getOrNull().orEmpty()

        private fun typeForState(name: String): String? = when {
            name.contains("SmallIsland") -> "SMALL"
            name.contains("BigIsland") -> "BIG"
            name.contains("Expanded") -> "EXPAND"
            else -> null
        }

        fun viewFor(owner: Any, typeName: String): View? = when (typeName) {
            "SMALL" -> invokeView(owner, small)
            "BIG" -> invokeView(owner, big)
            "EXPAND" -> invokeView(owner, expand)
            else -> null
        }

        fun forEach(owner: Any, action: (String, View) -> Unit) {
            apply(owner, "SMALL", small, action)
            apply(owner, "BIG", big, action)
            apply(owner, "EXPAND", expand, action)
        }

        private fun apply(
            owner: Any,
            typeName: String,
            getter: Method?,
            action: (String, View) -> Unit,
        ) {
            val view = invokeView(owner, getter) ?: return
            action(typeName, view)
        }

        private fun invokeView(owner: Any, getter: Method?): View? {
            return runCatching { getter?.invoke(owner) as? View }.getOrNull()
        }

    }

    /** Retains a weak live reference and a leak-free mutated ConstantState fallback across GC cycles. */
    internal class SavedDrawable(drawable: Drawable?) {
        private val ref = WeakReference(drawable)
        private val state: Drawable.ConstantState? = drawable?.constantState

        fun restore(resources: Resources?): Drawable? {
            ref.get()?.let { return it }
            val savedState = state ?: return null
            return runCatching {
                val created = if (resources != null) savedState.newDrawable(resources) else savedState.newDrawable()
                created.mutate()
            }.getOrNull()
        }
    }

    internal class FakeLayerTarget(
        rootBackground: Drawable?,
        containerBackground: Drawable?,
        maskBackground: Drawable?,
    ) {
        var rootBackground = SavedDrawable(rootBackground)
            private set
        var containerBackground = SavedDrawable(containerBackground)
            private set
        var maskBackground = SavedDrawable(maskBackground)
            private set

        fun capture(root: Drawable?, container: Drawable?, mask: Drawable?) {
            if (root != null) rootBackground = SavedDrawable(root)
            if (container != null) containerBackground = SavedDrawable(container)
            if (mask != null) maskBackground = SavedDrawable(mask)
        }
    }

    private class TransitionTarget(stockDrawable: Drawable?) {
        val stockDrawable = SavedDrawable(stockDrawable)
        var customDrawable: Drawable? = null
        var managedVisual = false
        var materialRevision = -1
        var failedType: String? = null
        var failedMaterialRevision = -1
        var failedTransitionEpoch = -1L

        fun hasFailedAttempt(type: String, revision: Int, epoch: Long): Boolean =
            failedType == type && failedMaterialRevision == revision && failedTransitionEpoch == epoch

        fun recordFailure(type: String, revision: Int, epoch: Long) {
            failedType = type
            failedMaterialRevision = revision
            failedTransitionEpoch = epoch
        }

        fun clearFailure() {
            failedType = null
            failedMaterialRevision = -1
            failedTransitionEpoch = -1L
        }
    }

}
