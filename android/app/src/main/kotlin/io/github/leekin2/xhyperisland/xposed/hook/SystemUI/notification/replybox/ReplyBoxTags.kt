// Based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.replybox

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Shared view tags (same keys as XApps so both modules apply once) and pure decision helpers. */
internal object ReplyBoxTags {
    const val TAG_GAP = 0x7f0f_5ee1
    const val TAG_MATCH_LISTENER = 0x7f0f_5ee2
    const val TAG_STYLE_TASK = 0x7f0f_5ee3
    const val TAG_REPLY_GAP = 0x7f0f_5ee4
    const val TAG_APPLIED_SIZE = 0x7f0f_5ee5
    const val TAG_STRIP = 0x7f0f_5ee6
    const val TAG_STRIP_WATCH = 0x7f0f_5ee7
    const val TAG_SWAPPED_INPUT = 0x7f0f_5ee8
    const val TAG_LAYOUT_WATCH = 0x7f0f_5ee9
    const val TAG_APPLIED_CHIP_SIG = 0x7f0f_5eea

    /** Xiaomi's send blue (notification_reply_send_bg_enabled). */
    const val SEND_BLUE = 0xFF0D84FF.toInt()

    /** Delay after XApps' 1500 ms so XApps goes first when both are enabled. */
    const val SENT_REPLY_RECOVERY_DELAY_MS = 1_900L

    val CHIP_STEPS: Array<IntArray> = arrayOf(
        intArrayOf(14, 10),
        intArrayOf(12, 8),
        intArrayOf(10, 8),
        intArrayOf(9, 6),
        intArrayOf(8, 6),
        intArrayOf(7, 5),
        intArrayOf(6, 4),
        intArrayOf(4, 4),
    )

    fun sizeKey(width: Int, height: Int): Long =
        (width.toLong() shl 32) or (height.toLong() and 0xffffffffL)

    /** Picks the widest (horizontalDp, gapDp) chip step that fits [availablePx]. */
    fun chooseChipStep(
        textWidthPx: Float,
        buttonCount: Int,
        availablePx: Int,
        density: Float,
    ): Pair<Int, Int> {
        var horizontal = Math.round(14f * density)
        var gap = Math.round(10f * density)
        for (step in CHIP_STEPS) {
            horizontal = Math.round(step[0] * density)
            gap = Math.round(step[1] * density)
            val used = Math.round(textWidthPx) +
                buttonCount * 2 * horizontal +
                maxOf(0, buttonCount - 1) * gap
            if (availablePx <= 0 || used < availablePx) break
        }
        return horizontal to gap
    }

    /**
     * Strict decision for re-inserting a sent reply after [SENT_REPLY_RECOVERY_DELAY_MS].
     * Returns true ONLY when every shield confirms neither the app nor XApps already handled it:
     * 1. Setting is still enabled.
     * 2. Spinner token in `RemoteInputController.mSpinning[key]` is still the exact token from send.
     * 3. The entry still holds the very notification that was answered. Apps that share one
     *    notification between chats may have put another chat into it in the meantime.
     * 4. `entry.remoteInputs` history list could be verified and neither grew nor already starts with
     *    this reply text (nor does the notification extras history start with this reply text).
     * When uncertain, returns false: a lingering spinner is acceptable; a duplicate reply is never.
     */
    fun shouldRecoverSentReply(
        enabled: Boolean,
        spinnerReadOk: Boolean,
        spinnerMatchesToken: Boolean,
        sameNotification: Boolean,
        historyReadOk: Boolean,
        historyCountAtSend: Int,
        currentHistoryCount: Int,
        headHistoryText: String?,
        extrasHeadHistoryText: String?,
        sentText: String,
    ): Boolean {
        if (!enabled) return false
        if (!spinnerReadOk || !spinnerMatchesToken) return false
        if (!sameNotification) return false
        if (!historyReadOk) return false
        if (currentHistoryCount > historyCountAtSend) return false
        if (headHistoryText != null && headHistoryText == sentText) return false
        if (extrasHeadHistoryText != null && extrasHeadHistoryText == sentText) return false
        return true
    }

    /**
     * Resolves the live `RemoteInputCoordinator` from `RemoteInputController.mCallbacks` by matching
     * field types instead of brittle `$2` synthetic inner-class names.
     */
    fun resolveCoordinatorFromController(
        controller: Any?,
        managerClass: Class<*>,
        coordinatorClass: Class<*>,
    ): Any? {
        if (controller == null) return null
        val callbacks = readIterableFieldByNameOrType(controller, "mCallbacks") ?: return null
        for (callback in callbacks) {
            if (callback == null) continue
            val manager = findInstanceFieldValueByType(callback, managerClass) ?: continue
            val coordinator = findInstanceFieldValueByType(manager, coordinatorClass)
            if (coordinator != null) return coordinator
        }
        return null
    }

    fun findInstanceFieldByType(owner: Class<*>, targetType: Class<*>): Field? {
        var c: Class<*>? = owner
        while (c != null) {
            var match: Field? = null
            for (f in c.declaredFields) {
                if (Modifier.isStatic(f.modifiers)) continue
                if (!targetType.isAssignableFrom(f.type)) continue
                if (match != null) return null
                match = f
            }
            if (match != null) {
                match.isAccessible = true
                return match
            }
            c = c.superclass
        }
        return null
    }

    fun findInstanceFieldValueByType(instance: Any, targetType: Class<*>): Any? {
        var c: Class<*>? = instance.javaClass
        while (c != null) {
            for (f in c.declaredFields) {
                if (Modifier.isStatic(f.modifiers)) continue
                if (!targetType.isAssignableFrom(f.type)) continue
                f.isAccessible = true
                val value = runCatching { f.get(instance) }.getOrNull()
                if (value != null && targetType.isInstance(value)) return value
            }
            c = c.superclass
        }
        return null
    }

    private fun readIterableFieldByNameOrType(instance: Any, preferredName: String): Iterable<*>? {
        val preferred = findFieldOrNull(instance.javaClass, preferredName)
        if (preferred != null) {
            val value = runCatching { preferred.get(instance) }.getOrNull()
            if (value is Iterable<*>) return value
        }
        return null
    }

    fun findFieldOrNull(owner: Class<*>, name: String): Field? {
        var c: Class<*>? = owner
        while (c != null) {
            try {
                val f = c.getDeclaredField(name)
                f.isAccessible = true
                return f
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return null
    }

    fun findMethodOrNull(owner: Class<*>, name: String, paramCount: Int): Method? {
        var fallback: Method? = null
        var c: Class<*>? = owner
        while (c != null) {
            for (m in c.declaredMethods) {
                if (m.name != name) continue
                if (m.parameterCount == paramCount) {
                    m.isAccessible = true
                    return m
                }
                if (fallback == null) fallback = m
            }
            c = c.superclass
        }
        return fallback?.apply { isAccessible = true }
    }

    fun findNoArgBoolMethod(owner: Class<*>, vararg names: String): Method? {
        for (name in names) {
            try {
                val m = owner.getMethod(name)
                if (m.parameterCount == 0 &&
                    (m.returnType == Boolean::class.javaPrimitiveType || m.returnType == Boolean::class.javaObjectType)
                ) {
                    m.isAccessible = true
                    return m
                }
            } catch (_: Throwable) {
            }
            var c: Class<*>? = owner
            while (c != null) {
                try {
                    val m = c.getDeclaredMethod(name)
                    if (m.returnType == Boolean::class.javaPrimitiveType ||
                        m.returnType == Boolean::class.javaObjectType
                    ) {
                        m.isAccessible = true
                        return m
                    }
                } catch (_: NoSuchMethodException) {
                }
                c = c.superclass
            }
        }
        return null
    }

    internal data class FadeOutListenerTarget(
        val listenerClass: Class<*>,
        val onAnimationEndMethods: List<Method>,
        val ownerField: Field,
    )

    /**
     * Locates the anonymous AnimatorListener on Android 15 RemoteInputView by its `val$fadeOutView` field
     * rather than a fixed `$4` synthetic class number that can shift across ROM builds.
     */
    fun findFadeOutListener(
        remoteInputView: Class<*>,
        candidates: Iterable<Class<*>>,
    ): FadeOutListenerTarget? {
        for (candidate in candidates) {
            if (findFieldOrNull(candidate, "val\$fadeOutView") == null) continue
            val methods = candidate.declaredMethods.filter {
                it.name.startsWith("onAnimationEnd") && !Modifier.isAbstract(it.modifiers) && !Modifier.isNative(it.modifiers)
            }
            if (methods.isEmpty()) continue
            val ownerField = findFieldOrNull(candidate, "this\$0")
                ?.takeIf { remoteInputView.isAssignableFrom(it.type) }
                ?: findInstanceFieldByType(candidate, remoteInputView)
                ?: continue
            methods.forEach { it.isAccessible = true }
            return FadeOutListenerTarget(candidate, methods, ownerField)
        }
        return null
    }

    fun formatStatusSummary(loaded: Boolean, enabled: Boolean, missingParts: Collection<String>): String {
        val missing = if (missingParts.isEmpty()) "none" else missingParts.sorted().joinToString(",")
        return "loaded=$loaded enabled=$enabled missing=$missing"
    }
}
