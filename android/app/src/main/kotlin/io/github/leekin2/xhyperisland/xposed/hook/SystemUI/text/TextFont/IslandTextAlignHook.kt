package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround.Blur.SystemUiReflection.findMethod
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 超级岛左右文本排列（靠左 / 居中 / 靠右）。**只移动文字，图标原位。**
 *
 * 结构（`dynamic_big_island_template_standard.xml`）：
 *
 * ```
 * big_container(LinearLayout)
 * ├── area_left (FrameLayout, weight=1)
 * ├── area_cutout (30dp, 摄像头挖空)
 * └── area_right (FrameLayout, weight=1)
 * ```
 * 每个区域挂一个模块根视图，根视图里可能是：
 * - 纯文本：`right_text` / `text` → [FrameLayout → FadeLinearLayout → TextView…]
 * - 图标+文字：`image_text_1..4` → [FrameLayout →(icon, 文字容器 → FadeLinearLayout → TextView…)]
 *
 * 做法（参考 HyperLyric 的 `setFillParentWidthForInjection` + `MaxWidthFrameLayout`）：
 * 1. 模块根视图 `layout_width = MATCH_PARENT`，让根视图拿到整个区域宽度。
 *    岛宽预测量走 `calculateBigIslandWidth()` 的 `measure(AT_MOST(screenWidth/2))`，
 *    而 `MATCH_PARENT` 在 `AT_MOST` 父级下仍按内容宽测量，只有最终布局（区域宽度被设成
 *    具体像素 → `EXACTLY`）才铺满 —— 所以岛宽、摄像头挖空、另一侧位置都不变。
 * 2. 文字容器（根视图里含 TextView 的那个直接子视图）用 `translationX` 排列：
 *    以「图标与该侧内边缘之间」的空档为范围，取左/中/右。
 * 3. 图标是文字容器的**兄弟节点**，从不平移、也不改它的任何参数 → 图标原位。
 * 4. 位移每次布局按当前宽度重算，区域宽度是 Folme 动画出来的也能跟随。
 */
object IslandTextAlignHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandAlign]"

    private const val KEY_LEFT_ALIGN = "pref_island_left_text_gravity"
    private const val KEY_RIGHT_ALIGN = "pref_island_right_text_gravity"

    private const val ALIGN_DEFAULT = "default"
    private const val ALIGN_CENTER = "center"
    private const val ALIGN_LEFT = "left"
    private const val ALIGN_RIGHT = "right"

    private const val SIDE_LEFT = 1
    private const val SIDE_RIGHT = 2

    /** 大岛所有模块 Holder：只从中取「根视图在 area_* 下」的那些。 */
    private val HOLDER_CLASSES = arrayOf(
        "miui.systemui.dynamicisland.module.IslandIconViewHolder",
        "miui.systemui.dynamicisland.module.IslandImageTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandImageTextView2Holder",
        "miui.systemui.dynamicisland.module.IslandImageTextView3Holder",
        "miui.systemui.dynamicisland.module.IslandImageTextView4Holder",
        "miui.systemui.dynamicisland.module.IslandProgressTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandRightTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandFixedWidthDigitViewHolder",
        "miui.systemui.dynamicisland.module.IslandSameWidthDigitViewHolder",
        "miui.systemui.dynamicisland.module.IslandCombineImageViewHolder",
        "miui.systemui.dynamicisland.module.IslandIconFixedWidthTextHolder",
        "miui.systemui.dynamicisland.module.IslandTextOverIconHolder",
        "miui.systemui.dynamicisland.module.IslandTextViewHolder",
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )

    private val detachListener: View.OnAttachStateChangeListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {}

        override fun onViewDetachedFromWindow(view: View) {
            safely(TAG) { slotRegistry.release(view) }
        }
    }

    /** 根视图 -> 槽位（弱 key；Entry 仅持弱引用，不反向强引用 key，避免 WeakHashMap 与监听器泄漏）。 */
    private val slotRegistry = TextAlignSlotRegistry<View, View, View, View.OnLayoutChangeListener>(
        addLayout = { area, listener -> area.addOnLayoutChangeListener(listener) },
        removeLayout = { area, listener -> area.removeOnLayoutChangeListener(listener) },
        addAttach = { root -> root.addOnAttachStateChangeListener(detachListener) },
        removeAttach = { root -> root.removeOnAttachStateChangeListener(detachListener) },
        resetHost = { host -> if (host.translationX != 0f) host.translationX = 0f },
    )
    private val originalWidths = Collections.synchronizedMap(
        WeakHashMap<View, Int>()
    )

    @Volatile private var leftAlign = ALIGN_DEFAULT
    @Volatile private var rightAlign = ALIGN_DEFAULT

    @Volatile private var logModule: XposedModule? = null

    private val mainHandler: SafeHandler by lazy { SafeHandler(TAG) }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        logModule = module
        refreshAlign()
        HOLDER_CLASSES.forEach { className ->
            hookClass(module, param.defaultClassLoader, className)
        }
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { loader ->
            HOLDER_CLASSES.forEach { className -> hookClass(module, loader, className) }
        }
    }

    override fun onConfigChanged() {
        val nextLeft = ConfigManager.getString(KEY_LEFT_ALIGN, ALIGN_DEFAULT)
        val nextRight = ConfigManager.getString(KEY_RIGHT_ALIGN, ALIGN_DEFAULT)
        if (nextLeft == leftAlign && nextRight == rightAlign) return
        leftAlign = nextLeft
        rightAlign = nextRight

        val snapshot = slotRegistry.snapshot()
        if (snapshot.isEmpty()) return
        runOnMain {
            snapshot.forEach { (root, slot) ->
                runCatching {
                    if (slotRegistry.get(root) === slot) {
                        applySlot(root, slot)
                        root.requestLayout()
                    }
                }
            }
        }
    }

    private fun refreshAlign() {
        leftAlign = ConfigManager.getString(KEY_LEFT_ALIGN, ALIGN_DEFAULT)
        rightAlign = ConfigManager.getString(KEY_RIGHT_ALIGN, ALIGN_DEFAULT)
    }

    private fun hookClass(module: XposedModule, loader: ClassLoader, className: String) {
        runCatching {
            val clazz = loader.loadClass(className)
            if (hookedClasses.add(clazz)) hookMethods(module, clazz)
        }.onFailure { error ->
            if (error !is ClassNotFoundException) {
                logError(module, "failed to hook $className: ${error.brief()}")
            }
        }
    }

    private fun hookMethods(module: XposedModule, clazz: Class<*>) {
        clazz.declaredMethods
            .filter { method ->
                when (method.name) {
                    "bind", "updatePartial" -> method.parameterTypes.size == 2
                    "updateWidth" -> method.parameterTypes.size == 1 &&
                        method.parameterTypes[0] == Int::class.javaPrimitiveType
                    else -> false
                }
            }
            .forEach { method ->
                method.isAccessible = true
                module.profiledHook("IslandTextAlignHook", method).intercept { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val holder = chain.thisObject ?: return@runCatching
                        onHolderUpdated(holder)
                    }.onFailure { error ->
                        logError(module, "failed to align island text: ${error.brief()}")
                    }
                    result
                }
                log(module) { "hooked ${clazz.name}#${method.name}" }
            }
    }

    private fun onHolderUpdated(holder: Any) {
        val root = holderView(holder) ?: return
        val side = islandAreaSide(root) ?: return
        val area = root.parent as? View ?: return
        val existing = slotRegistry.get(root)
        val existingHost = existing?.textHostRef?.get()
        if (existing != null && existingHost != null && existingHost.parent === root &&
            existing.areaRef.get() === area && existing.side == side
        ) {
            applySlot(root, existing)
            return
        }
        if (modeOf(side) == ALIGN_DEFAULT) {
            dropAlignment(root)
            return
        }
        val textHost = findTextChild(root)
        if (textHost == null) {
            dropAlignment(root)
            logModule?.let { module ->
                logFailureOnce(module, "align-no-text") {
                    "align skipped: no text child, view=${root.javaClass.simpleName} " +
                        "children=${(root as? ViewGroup)?.childCount}"
                }
            }
            return
        }
        val newSlot = slotRegistry.bind(root, textHost, area, side) {
            newListener(WeakReference(root), WeakReference(textHost), WeakReference(area), side)
        }
        applySlot(root, newSlot)
        logModule?.let { module ->
            log(module) {
                "align attached: side=$side " +
                    "root=${root.javaClass.simpleName} host=${textHost.javaClass.simpleName}"
            }
        }
    }

    /** Puts a root that is no longer aligned back to the width and text position HyperOS gave it. */
    private fun dropAlignment(root: View) {
        slotRegistry.release(root, reset = true)
        if (!synchronized(originalWidths) { originalWidths.containsKey(root) }) return
        restoreFill(root)
        findTextChild(root)?.let { if (it.translationX != 0f) it.translationX = 0f }
    }

    /**
     * 区域宽度是 Folme 动画出来的，监听区域布局，用当前宽度重算文字位移。
     * 这里只写 translationX，不触发布局，因此没有递归风险；仅持弱引用，避免反链 key。
     */
    private fun newListener(
        rootRef: WeakReference<View>,
        hostRef: WeakReference<View>,
        areaRef: WeakReference<View>,
        side: Int,
    ): View.OnLayoutChangeListener = object : View.OnLayoutChangeListener {
        override fun onLayoutChange(
            v: View, left: Int, top: Int, right: Int, bottom: Int,
            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
        ) {
            safely(TAG) {
                val r = rootRef.get()
                val h = hostRef.get()
                if (r == null || h == null) {
                    v.removeOnLayoutChangeListener(this)
                    return@safely
                }
                areaRef.get()?.let { applyOffset(r, h, it, side) }
            }
        }
    }

    private fun applySlot(root: View, slot: TextAlignSlotRegistry.Entry<View, View, View.OnLayoutChangeListener>) {
        val textHost = slot.textHostRef.get() ?: return
        val area = slot.areaRef.get() ?: return
        val mode = modeOf(slot.side)
        if (mode == ALIGN_DEFAULT) {
            restoreFill(root)
            if (textHost.translationX != 0f) textHost.translationX = 0f
            return
        }
        if (!ensureFill(root)) return
        applyOffset(root, textHost, area, slot.side)
    }

    private fun applyOffset(root: View, textHost: View, area: View, side: Int) {
        if (root.width <= 0 || textHost.width <= 0) return
        val mode = modeOf(side)

        // 文字可用的横向范围：根视图内容区，扣掉同一层里的其它视图（图标）。
        var spanLeft = root.paddingLeft.toFloat()
        var spanRight = (root.width - root.paddingRight).toFloat()
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                val sibling = root.getChildAt(index)
                if (sibling === textHost) continue
                if (sibling.visibility != View.VISIBLE || sibling.width <= 0) continue
                if (sibling.right <= textHost.left) {
                    if (sibling.right > spanLeft) spanLeft = sibling.right.toFloat()
                } else if (sibling.left >= textHost.right) {
                    if (sibling.left < spanRight) spanRight = sibling.left.toFloat()
                }
            }
        }

        val room = spanRight - spanLeft
        val hostWidth = textHost.width.toFloat()
        val target: Float
        if (mode == ALIGN_DEFAULT || room <= hostWidth) {
            target = textHost.left.toFloat()
        } else {
            target = when (mode) {
                ALIGN_LEFT -> spanLeft
                ALIGN_RIGHT -> spanRight - hostWidth
                else -> spanLeft + (room - hostWidth) / 2f
            }
        }
        val offset = target - textHost.left
        if (textHost.translationX != offset) {
            textHost.translationX = offset
            logModule?.let { module ->
                log(module) {
                    "align offset=${offset.toInt()} mode=$mode room=${room.toInt()} " +
                        "host=${textHost.javaClass.simpleName} root=${root.javaClass.simpleName}"
                }
            }
        }
    }

    private fun modeOf(side: Int): String = if (side == SIDE_LEFT) leftAlign else rightAlign

    /** 根视图在区域里的水平 gravity 决定“铺满后图标是否还在原位”。 */
    private fun ensureFill(root: View): Boolean {
        val params = root.layoutParams as? FrameLayout.LayoutParams ?: return false
        val absolute = Gravity.getAbsoluteGravity(params.gravity, root.layoutDirection) and
            Gravity.HORIZONTAL_GRAVITY_MASK
        // 居中摆放的模块铺满后位置会变，直接跳过；start/end/未指定都等于“贴外侧”。
        if (absolute == Gravity.CENTER) {
            logModule?.let { module ->
                logFailureOnce(module, "align-root-gravity") {
                    "align skipped: centered root gravity=0x${params.gravity.toString(16)} " +
                        "view=${root.javaClass.simpleName}"
                }
            }
            return false
        }
        synchronized(originalWidths) { originalWidths.getOrPut(root) { params.width } }
        if (params.width != ViewGroup.LayoutParams.MATCH_PARENT) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            root.layoutParams = params
        }
        return true
    }

    private fun restoreFill(root: View) {
        val original = synchronized(originalWidths) { originalWidths.remove(root) } ?: return
        val params = root.layoutParams ?: return
        if (params.width == original) return
        params.width = original
        root.layoutParams = params
    }

    /**
     * 找根视图里「含 TextView」的直接子视图 —— 就是文字容器。图标是另一个子视图，不会被选中。
     * 纯文本模块（只有 FadeLinearLayout）也能命中。
     */
    private fun findTextChild(root: View): View? {
        val group = root as? ViewGroup ?: return null
        var best: View? = null
        var bestCount = 0
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            val count = countTextViews(child, 0)
            if (count > bestCount) {
                bestCount = count
                best = child
            }
        }
        return best
    }

    private fun countTextViews(view: View, depth: Int): Int {
        if (depth > 4) return 0
        if (view is TextView) return 1
        if (view !is ViewGroup) return 0
        var count = 0
        for (index in 0 until view.childCount) {
            count += countTextViews(view.getChildAt(index), depth + 1)
        }
        return count
    }

    /**
     * 只认大岛区域，纯结构判断（系统插件做了资源名混淆，不能依赖 `area_left` 这类名字）：
     * 父级是 `big_container` / `fake_big_container` 的第 0 或第 2 个子视图，
     * 中间那个是空的 FrameLayout（摄像头挖空）。
     */
    private fun islandAreaSide(root: View): Int? {
        val parent = root.parent as? FrameLayout ?: return null
        val container = parent.parent as? LinearLayout ?: return null
        if (container.childCount != 3) return null
        val cutout = container.getChildAt(1)
        if (cutout !is FrameLayout || cutout.childCount != 0) return null
        return when (container.indexOfChild(parent)) {
            0 -> SIDE_LEFT
            2 -> SIDE_RIGHT
            else -> null
        }
    }

    private fun holderView(holder: Any): View? = runCatching {
        findMethod(holder.javaClass, "getView")?.invoke(holder) as? View
    }.getOrNull()

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { runCatching(block) }
        }
    }
}

/**
 * Weak-keyed slot lifecycle for [IslandTextAlignHook]: ensures values never strongly reference
 * the key, old layout listeners are removed on replacement, and attach listeners never stack.
 */
internal class TextAlignSlotRegistry<R : Any, H : Any, A : Any, L : Any>(
    private val addLayout: (A, L) -> Unit,
    private val removeLayout: (A, L) -> Unit,
    private val addAttach: (R) -> Unit,
    private val removeAttach: (R) -> Unit,
    private val resetHost: (H) -> Unit,
) {
    class Entry<H : Any, A : Any, L : Any>(
        textHost: H,
        area: A,
        val side: Int,
        val listener: L,
    ) {
        val textHostRef = WeakReference(textHost)
        val areaRef = WeakReference(area)
    }

    private val slots = WeakHashMap<R, Entry<H, A, L>>()

    @Synchronized
    fun get(root: R): Entry<H, A, L>? = slots[root]

    @Synchronized
    fun snapshot(): List<Pair<R, Entry<H, A, L>>> = slots.entries.map { it.key to it.value }

    @Synchronized
    fun bind(root: R, textHost: H, area: A, side: Int, createListener: () -> L): Entry<H, A, L> {
        val previous = slots[root]
        if (previous != null && previous.textHostRef.get() === textHost &&
            previous.areaRef.get() === area && previous.side == side
        ) {
            return previous
        }
        if (previous != null) {
            slots.remove(root)
            previous.areaRef.get()?.let { removeLayout(it, previous.listener) }
            previous.textHostRef.get()?.takeIf { it !== textHost }?.let(resetHost)
            removeAttach(root)
        }
        val listener = createListener()
        val entry = Entry(textHost, area, side, listener)
        slots[root] = entry
        addLayout(area, listener)
        addAttach(root)
        return entry
    }

    /** A root that only left its window keeps its look ([reset] false): it can come back without a new bind. */
    @Synchronized
    fun release(root: R, reset: Boolean = false) {
        removeAttach(root)
        slots.remove(root)?.let { bound ->
            bound.areaRef.get()?.let { removeLayout(it, bound.listener) }
            if (reset) bound.textHostRef.get()?.let(resetHost)
        }
    }
}
