package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.BackGround

import android.view.View
import java.lang.reflect.Method

/**
 * `updateBackgroundBg(View, boolean)` of the island content view, the place where HyperOS sets the colour and blur
 * behind each part of the island. The HyperOS 3 plugin for Android 15 only knows `updateBackgroundBg(View)`.
 */
internal object UpdateBackgroundMethod {
    private const val NAME = "updateBackgroundBg"

    /** Looks in [type] and its superclasses. */
    fun find(type: Class<*>): Method {
        val candidates = generateSequence(type) { it.superclass }.flatMap { it.declaredMethods.asSequence() }
            .filter { it.name == NAME && it.parameterTypes.firstOrNull() == View::class.java }
            .toList()
        val method = candidates.firstOrNull { it.parameterTypes.contentEquals(arrayOf(View::class.java, Boolean::class.javaPrimitiveType)) }
            ?: candidates.firstOrNull { it.parameterCount == 1 }
            ?: throw NoSuchMethodException("${type.name}.$NAME")
        return method.apply { isAccessible = true }
    }

    /** Asks HyperOS to set the standard background of [view] again. */
    fun invoke(owner: Any, view: View) {
        val method = find(owner.javaClass)
        if (method.parameterCount == 2) method.invoke(owner, view, false) else method.invoke(owner, view)
    }
}
