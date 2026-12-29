package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.corner

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.IslandBlurRuntime
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.SystemUiReflection.findMethod
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.lifecycle.IslandStateResolver
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.model.IslandType
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.model.MaterialType
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.UpdateBackgroundMethod
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.SoftGlass.SoftGlassController
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.IslandStyleHooks
import io.github.leekin2.xhyperisland.xposed.utils.ClassLoaderAttemptGate
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Clips stock material hosts and restores their providers and clipping when disabled. */
object IslandOfficialMaterialCornerHook : BaseHook() {
    private const val TAG = "HyperIsland[OfficialMaterialCorner]"
    private const val BACKGROUND = "miui.systemui.dynamicisland.DynamicIslandBackgroundView"
    private const val CONTENT = "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
    private const val MAX_PLUGIN_HOOKS = 32
    private const val MAX_CLIP_VIEWS = 64
    private val main = SafeHandler(TAG)
    private val reconcile = Runnable { safely(TAG) { reconcileHooks() } }
    private var module: XposedModule? = null
    private var baseLoader: WeakReference<ClassLoader>? = null
    @Volatile private var active: Binding? = null

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        this.module = module
        baseLoader = WeakReference(param.defaultClassLoader)
        IslandCornerHook.onConfigChanged()
        onConfigChanged()
    }

    override fun onConfigChanged() {
        if (active == null && !IslandCornerHook.hasConfiguredRadius()) return
        main.removeCallbacks(reconcile)
        main.post(reconcile)
    }

    private fun reconcileHooks() {
        val module = module ?: return
        val previous = active
        if (!IslandCornerHook.hasConfiguredRadius()) {
            active = null
            previous?.close()
            return
        }
        if (previous != null) {
            runCatching { previous.refresh() }.onFailure {
                logFailureOnce(module, "material-corner-refresh") { "material corner refresh failed: ${it.brief()}" }
            }
            return
        }
        val binding = Binding(module)
        active = binding
        runCatching { binding.start() }.onFailure {
            active = null
            binding.close()
            logWarn(module, "material corner install failed: ${it.brief()}")
        }
    }

    internal fun stockClipToOutline(view: View): Boolean =
        if (active?.ownsClipping(view) == true) false else view.clipToOutline

    private fun radius(view: View, type: IslandType): Float? {
        val radius = IslandCornerHook.configuredPx(view, type == IslandType.EXPAND) ?: return null
        if (IslandBlurRuntime.configStore.materialFor(type).type != MaterialType.DEFAULT) return null
        return radius
    }

    private class BackgroundDrawAccess(
        val getState: Method,
        val getDrawable: Method,
        val getStokeWidth: Method,
        val getActualLeft: Method,
        val getActualTop: Method,
        val getActualWidth: Method,
        val getActualHeight: Method,
    )

    private class Binding(private val module: XposedModule) : AutoCloseable {
        private val pluginHooks = linkedMapOf<Class<*>, HookHandle>()
        private val loaderAttempts = ClassLoaderAttemptGate()
        private val forcedClipping = WeakHashMap<View, Unit>()
        private val clipRect = RectF()
        private val clipPath = Path()
        private var outlineRadius = 0f
        private var stopObserving: (() -> Unit)? = null
        private var smallSetter: HookHandle? = null
        @Volatile private var smallOutlines: CornerOutlineOverrides? = null
        private val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {}
            override fun onViewDetachedFromWindow(view: View) {
                safely(TAG) { restoreClipping(view) }
            }
        }

        fun start() {
            stopObserving = HookUtils.observeIslandLoaders { loader ->
                if (active === this) {
                    main.postAtTime({ safely(TAG) { if (active === this) hookPlugin(loader) } }, this, SystemClock.uptimeMillis())
                }
            }
            baseLoader?.get()?.let(::hookPlugin)
            IslandStyleHooks.windows().forEach { it.javaClass.classLoader?.let(::hookPlugin) }
            refresh()
        }

        fun refresh() {
            configureSmallSetter()
            synchronized(forcedClipping) { forcedClipping.keys.toList() }.forEach { view ->
                val type = IslandStateResolver.forView(view)
                if (type == null || radius(view, type) == null) restoreClipping(view)
            }
            CornerOutlineOverrides.islandViews().forEach { view ->
                if (view.javaClass.name == BACKGROUND) view.invalidate()
                val type = IslandStateResolver.forView(view) ?: return@forEach
                prepareMaterialHost(view, type)
            }
        }

        private fun configureSmallSetter() {
            if (!IslandCornerHook.hasConfiguredIslandRadius()) {
                closeSmallSetter()
                return
            }
            if (smallSetter != null) return
            val outlines = CornerOutlineOverrides { view -> radius(view, IslandType.SMALL) }
            val result = runCatching {
                val setter = View::class.java.getDeclaredMethod("setOutlineProvider", ViewOutlineProvider::class.java)
                module.profiledHook("IslandOfficialMaterialCornerHook", setter).intercept { chain ->
                    val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                    val provider = chain.args.firstOrNull() as? ViewOutlineProvider ?: return@intercept chain.proceed()
                    if (active !== this || !isSmallHost(view) ||
                        radius(view, IslandType.SMALL) == null
                    ) return@intercept chain.proceed()
                    val wrapped = outlines.wrap(view, provider)
                    if (wrapped === provider) chain.proceed() else chain.proceed(arrayOf(wrapped))
                }
            }
            result.onSuccess {
                smallSetter = it
                smallOutlines = outlines
            }.onFailure {
                outlines.close()
                logFailureOnce(module, "small-corner-setter") { "small material corner hook unavailable: ${it.brief()}" }
            }
        }

        private fun isSmallHost(view: View): Boolean = runCatching {
            if (view.id == View.NO_ID || view.resources.getResourceEntryName(view.id) != "small_island_view") {
                return@runCatching false
            }
            generateSequence(view.parent as? View) { it.parent as? View }.take(4)
                .any { it.javaClass.name.startsWith("miui.systemui.dynamicisland.") }
        }.getOrDefault(false)

        fun ownsClipping(view: View): Boolean = synchronized(forcedClipping) { forcedClipping.containsKey(view) }

        private fun restoreClipping(view: View) {
            synchronized(forcedClipping) { forcedClipping.remove(view) } ?: return
            view.removeOnAttachStateChangeListener(detachListener)
            if (!SoftGlassController.isManaged(view)) view.clipToOutline = false
            view.invalidateOutline()
        }

        private fun prepareMaterialHost(view: View, type: IslandType) {
            if (radius(view, type) == null) {
                restoreClipping(view)
                return
            }
            if (type == IslandType.SMALL) smallOutlines?.apply(view)
            if (!view.clipToOutline) {
                synchronized(forcedClipping) {
                    if (!forcedClipping.containsKey(view)) {
                        if (forcedClipping.size >= MAX_CLIP_VIEWS) return
                        forcedClipping[view] = Unit
                        view.addOnAttachStateChangeListener(detachListener)
                    }
                    view.clipToOutline = true
                }
            }
            view.invalidateOutline()
        }

        private fun hookPlugin(loader: ClassLoader) {
            if (active !== this || !HookUtils.isIslandLoaderReady(loader) || !loaderAttempts.enter(loader)) return
            installPluginHook(loader, BACKGROUND, "background-corner") { clazz ->
                val draw = clazz.getDeclaredMethod("onDraw", Canvas::class.java)
                val contentClass = loader.loadClass(CONTENT)
                val drawAccess = BackgroundDrawAccess(
                    getState = findMethod(contentClass, "getState") ?: error("Missing getState"),
                    getDrawable = findMethod(clazz, "getDrawable") ?: error("Missing getDrawable"),
                    getStokeWidth = findMethod(clazz, "getStokeWidth") ?: error("Missing getStokeWidth"),
                    getActualLeft = findMethod(clazz, "getActualLeft") ?: error("Missing getActualLeft"),
                    getActualTop = findMethod(clazz, "getActualTop") ?: error("Missing getActualTop"),
                    getActualWidth = findMethod(clazz, "getActualWidth") ?: error("Missing getActualWidth"),
                    getActualHeight = findMethod(clazz, "getActualHeight") ?: error("Missing getActualHeight"),
                )
                module.profiledHook("IslandOfficialMaterialCornerHook", draw).intercept { chain ->
                    val host = chain.thisObject as? ViewGroup ?: return@intercept chain.proceed()
                    val canvas = chain.args.firstOrNull() as? Canvas ?: return@intercept chain.proceed()
                    if (active !== this) return@intercept chain.proceed()
                    val clip = runCatching { outlinePath(host, drawAccess) }.getOrNull() ?: return@intercept chain.proceed()
                    val shape = runCatching { drawAccess.getDrawable.invoke(host) as? GradientDrawable }.getOrNull()
                    if (shape != null && shape.cornerRadii == null) {
                        // Clipping would keep the system's own curve and break the outline at the corners.
                        val systemRadius = shape.cornerRadius
                        shape.cornerRadius = outlineRadius
                        return@intercept try {
                            chain.proceed()
                        } finally {
                            shape.cornerRadius = systemRadius
                        }
                    }
                    val save = canvas.save()
                    try {
                        canvas.clipPath(clip)
                        chain.proceed()
                    } finally {
                        canvas.restoreToCount(save)
                    }
                }
            }
            installPluginHook(loader, CONTENT, "material-corner") { clazz ->
                val update = UpdateBackgroundMethod.find(clazz)
                module.profiledHook("IslandOfficialMaterialCornerHook", update).intercept { chain ->
                    val result = chain.proceed()
                    if (active === this) runCatching {
                        val view = chain.args.firstOrNull() as? View ?: return@runCatching
                        val type = IslandStateResolver.forView(view) ?: return@runCatching
                        prepareMaterialHost(view, type)
                    }
                    result
                }
            }
        }

        private fun installPluginHook(
            loader: ClassLoader,
            name: String,
            logKey: String,
            install: (Class<*>) -> HookHandle,
        ) {
            if (pluginHooks.size >= MAX_PLUGIN_HOOKS) return
            runCatching {
                val clazz = loader.loadClass(name)
                if (clazz in pluginHooks) return@runCatching
                pluginHooks[clazz] = install(clazz)
            }.onFailure { error ->
                logFailureOnce(module, logKey) { "$logKey hook unavailable: ${error.brief()}" }
            }
        }

        private fun outlinePath(host: ViewGroup, access: BackgroundDrawAccess): Path? {
            var content: View? = null
            for (index in 0 until host.childCount) {
                val child = host.getChildAt(index)
                if (child.javaClass.name.contains("DynamicIslandContentView")) {
                    content = child
                    break
                }
            }
            content ?: return null
            val state = access.getState.invoke(content)
            val type = IslandStateResolver.fromState(state) ?: return null
            val radius = radius(host, type) ?: return null
            val stroke = (access.getStokeWidth.invoke(host) as? Number)?.toFloat() ?: return null
            val left = (access.getActualLeft.invoke(host) as? Number)?.toFloat() ?: return null
            val top = (access.getActualTop.invoke(host) as? Number)?.toFloat() ?: return null
            val right = (access.getActualWidth.invoke(host) as? Number)?.toFloat() ?: return null
            val bottom = (access.getActualHeight.invoke(host) as? Number)?.toFloat() ?: return null
            clipRect.set(left - stroke, top - stroke, right + stroke, bottom + stroke)
            if (clipRect.isEmpty) return null
            val outerRadius = (radius + stroke).coerceIn(0f, minOf(clipRect.width(), clipRect.height()) / 2f)
            outlineRadius = (radius + stroke / 2f).coerceAtMost(outerRadius)
            clipPath.rewind()
            clipPath.addRoundRect(clipRect, outerRadius, outerRadius, Path.Direction.CW)
            return clipPath
        }

        private fun unhook(handle: HookHandle) {
            runCatching { handle.unhook() }
                .onFailure { logWarn(module, "material corner unload failed: ${it.brief()}") }
        }

        private fun closeSmallSetter() {
            smallSetter?.let(::unhook)
            smallSetter = null
            smallOutlines?.close()
            smallOutlines = null
        }

        override fun close() {
            stopObserving?.invoke()
            stopObserving = null
            main.removeCallbacksAndMessages(this)
            pluginHooks.values.toList().asReversed().forEach(::unhook)
            pluginHooks.clear()
            closeSmallSetter()
            synchronized(forcedClipping) { forcedClipping.keys.toList() }.forEach(::restoreClipping)
            CornerOutlineOverrides.islandViews().filter { it.javaClass.name == BACKGROUND }.forEach(View::invalidate)
        }
    }
}
