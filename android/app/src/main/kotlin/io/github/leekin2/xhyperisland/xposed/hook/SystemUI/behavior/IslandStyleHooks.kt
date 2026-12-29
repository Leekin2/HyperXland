package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior

import android.os.SystemClock
import android.view.View
import android.view.inspector.WindowInspector
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.utils.IslandBehaviorConfig
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely

/** Serializes the handoff between styles on the same thread as the native island state machine. */
internal object IslandStyleHooks {
    private const val TAG = "HyperIsland[IslandStyle]"
    const val WINDOW_CLASS = "miui.systemui.dynamicisland.window.DynamicIslandWindowView"
    private const val ANIMATION_WAIT_MS = 900L
    private const val RETRY_MS = 32L
    private val main by lazy { SafeHandler(TAG) }
    private val reconcile = Runnable { safely(TAG) { applyStyle() } }
    private var applied = IslandBehaviorConfig.DEFAULT
    private var waitingFor: String? = null
    private var waitUntil = 0L

    fun onConfigChanged() {
        main.removeCallbacks(reconcile)
        main.post(reconcile)
    }

    fun windows(): List<View> = runCatching { WindowInspector.getGlobalWindowViews() }
        .getOrDefault(emptyList()).filter { it.javaClass.name == WINDOW_CLASS }

    internal fun transition(
        next: String,
        setSingle: (Boolean) -> Unit,
        setThree: (Boolean) -> Unit,
    ) {
        if (next != IslandBehaviorConfig.SINGLE) setSingle(false)
        if (next != IslandBehaviorConfig.THREE) setThree(false)
        if (next == IslandBehaviorConfig.SINGLE) setSingle(true)
        if (next == IslandBehaviorConfig.THREE) setThree(true)
    }

    private fun applyStyle() {
        val next = IslandBehaviorConfig.effectiveStyle(
            ConfigManager.getString(IslandBehaviorConfig.STYLE_KEY, IslandBehaviorConfig.DEFAULT),
            HyperOsVersionUtil.hasModernIslandRuntime(),
        )
        if (applied != next && (applied == IslandBehaviorConfig.SINGLE || next == IslandBehaviorConfig.SINGLE)) {
            val now = SystemClock.uptimeMillis()
            if (waitingFor != next) {
                waitingFor = next
                waitUntil = now + ANIMATION_WAIT_MS
            }
            if (now < waitUntil && SingleIslandDispatchHook.hasWindowAnimation()) {
                main.postDelayed(reconcile, RETRY_MS)
                return
            }
        }
        waitingFor = null
        applied = next
        transition(next, SingleIslandDispatchHook::setEnabled, ThreeIslandStyleHook::setEnabled)
    }
}
