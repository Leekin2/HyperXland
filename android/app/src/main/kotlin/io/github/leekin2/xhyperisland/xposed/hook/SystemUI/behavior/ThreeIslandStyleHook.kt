package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import android.view.View
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.DebugLog
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.ThreeIslandPreferences
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.hooks.IslandHookContext
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.hooks.IslandHookPlan
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.hooks.IslandHookRegistrar
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.NativeIslandAccess
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.NativeIslandDiscovery
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.host.NativeIslandHost
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.model.IslandSession
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.session.IslandRuntime
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.template.IslandCameraSeat
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland.template.IslandTemplateCutout
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors

internal object ThreeIslandStyleHook : BaseHook() {
    private const val OWNER = "ThreeIslandStyleHook"
    private const val TAG = "HyperIsland[$OWNER]"
    private const val MAX_BINDINGS = 8
    private val main = SafeHandler(TAG)
    private var module: XposedModule? = null
    private var baseLoader: WeakReference<ClassLoader>? = null
    private var active: Generation? = null

    override val configChangeKey = IslandBehaviorConfig.STYLE_KEY
    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        this.module = module
        baseLoader = WeakReference(param.defaultClassLoader)
        onConfigChanged()
    }

    override fun onConfigChanged() {
        IslandStyleHooks.onConfigChanged()
    }

    internal fun setEnabled(enabled: Boolean) {
        if (enabled && !HyperOsVersionUtil.isThreeIslandSupported()) {
            DebugLog.w(OWNER, "three-island skipped: HyperOS 4 required")
            return
        }
        if (enabled == (active != null)) return
        if (enabled) {
            val generation = Generation(module ?: return)
            active = generation
            generation.start()
        } else {
            val generation = active ?: return
            active = null
            generation.close()
        }
    }

    private class Generation(private val module: XposedModule) : AutoCloseable {
        private val candidates = WeakHashMap<Class<*>, Unit>()
        private val bindings = mutableListOf<Binding>()
        private val discovery = Executors.newSingleThreadExecutor { task ->
            Thread(task, "HyperIsland-ThreeIsland").apply { isDaemon = true }
        }
        private var stopObserving: (() -> Unit)? = null

        fun start() {
            stopObserving = HookUtils.observeIslandLoaders { loader ->
                main.post { safely(TAG) { bind(loader) } }
            }
            IslandStyleHooks.windows().forEach { it.javaClass.classLoader?.let(::bind) }
            baseLoader?.get()?.let(::bind)
        }

        private fun bind(loader: ClassLoader) {
            if (active !== this || candidates.size >= MAX_BINDINGS) return
            val window = runCatching { Class.forName(IslandStyleHooks.WINDOW_CLASS, false, loader) }
                .getOrNull() ?: return
            if (candidates.put(window, Unit) != null) return
            val pluginLoader = window.classLoader ?: return
            discovery.execute {
                safely(TAG) {
                    val contract = runCatching { NativeIslandAccess(NativeIslandDiscovery.resolve(pluginLoader)) }
                    main.post {
                        safely(TAG) {
                            if (active !== this) return@safely
                            contract.onSuccess { access ->
                                val binding = Binding(module, access)
                                runCatching { binding.install() }
                                    .onSuccess {
                                        bindings += binding
                                        IslandStyleHooks.windows().filter(access.window::isInstance).forEach(binding::attach)
                                        DebugLog.i(OWNER) { "installed for ${window.classLoader}" }
                                    }
                                    .onFailure {
                                        binding.close()
                                        DebugLog.w(OWNER, "three-island install failed", it)
                                    }
                            }.onFailure { DebugLog.w(OWNER, "three-island contract unavailable", it) }
                        }
                    }
                }
            }
        }

        override fun close() {
            stopObserving?.invoke()
            stopObserving = null
            discovery.shutdownNow()
            bindings.asReversed().forEach(Binding::close)
            bindings.clear()
            candidates.clear()
            IslandCameraSeat.clear()
            IslandTemplateCutout.clear()
        }
    }

    private class Binding(module: XposedModule, private val access: NativeIslandAccess) : AutoCloseable,
        View.OnAttachStateChangeListener {
        private val registrar = IslandHookRegistrar(module)
        private val host = NativeIslandHost(access, ThreeIslandPreferences)
        @Volatile private var retiring = false
        private val runtime = IslandRuntime(host, ThreeIslandPreferences, { retiring }, null, null)
        private val observedWindows = WeakHashMap<View, Unit>()
        private val refresh = Runnable {
            safely(TAG) {
                if (!retiring) runtime.sessions.snapshot().forEach { session ->
                    session.health.reset()
                    runtime.relayout.request(session)
                }
            }
        }

        fun install() {
            val plan = IslandHookPlan(IslandHookContext(access, host, runtime, registrar, ::refreshSettings))
            plan.validate()
            plan.install()
            registrar.after(access.windowAttached, "three_islands_window_attached") { param ->
                attach(param.thisObject as View)
            }
        }

        fun attach(window: View) {
            if (retiring || observedWindows.put(window, Unit) != null) return
            val owner = runCatching { host.windowCoordinator(window) }
                .onFailure { DebugLog.w(OWNER, "resolve attached window coordinator", it) }
                .getOrNull()
            if (owner == null || runtime.sessions.getOrCreate(owner) == null) {
                observedWindows.remove(window)
                return
            }
            window.addOnAttachStateChangeListener(this)
            refreshSettings()
        }

        override fun onViewAttachedToWindow(view: View) {}

        override fun onViewDetachedFromWindow(view: View) {
            safely(TAG) {
                view.removeOnAttachStateChangeListener(this)
                observedWindows.remove(view)
                val owner = runCatching { host.windowCoordinator(view) }.getOrNull() ?: return@safely
                runtime.sessions[owner]?.let(::restore)
                runtime.sessions.remove(owner)
            }
        }

        private fun refreshSettings() {
            main.removeCallbacks(refresh)
            main.post(refresh)
        }

        private fun restore(session: IslandSession) {
            session.template.relayout?.retire()
            session.template.relayout = null
            runCatching { runtime.settlement.restore(session) }
                .onFailure { DebugLog.e(OWNER, "restore native slots", it) }
        }

        override fun close() {
            if (retiring) return
            retiring = true
            main.removeCallbacks(refresh)
            registrar.close()
            observedWindows.keys.toList().forEach { it.removeOnAttachStateChangeListener(this) }
            observedWindows.clear()
            runtime.sessions.snapshot().forEach(::restore)
            runtime.sessions.clear()
        }
    }
}
