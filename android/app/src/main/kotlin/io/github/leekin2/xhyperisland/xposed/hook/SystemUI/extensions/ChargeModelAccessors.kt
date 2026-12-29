package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

/** Reads and copies the model of HyperOS's charging island (`DeviceNotificationModel`), an immutable Kotlin data class. */
internal class ChargeModelAccessors(
    val getLeft: Method,
    val getRight: Method,
    /** Missing on HyperOS 3 for Android 15, where the charging island has no glow. */
    val getGlowEffect: Method?,
    private val copy: Method,
    private val sideAccessorsByClass: ConcurrentMap<Class<*>, SideAccessors> = ConcurrentHashMap(),
    private val textAccessorsByClass: ConcurrentMap<Class<*>, TextAccessors> = ConcurrentHashMap(),
    private val glowAccessorsByClass: ConcurrentMap<Class<*>, GlowAccessors> = ConcurrentHashMap(),
) {
    // 动画期间会每帧刷新电量，反射 Method 只按类缓存一次。
    fun sideAccessors(clazz: Class<*>): SideAccessors =
        sideAccessorsByClass.getOrPut(clazz) { SideAccessors.from(clazz) }

    fun textAccessors(clazz: Class<*>): TextAccessors =
        textAccessorsByClass.getOrPut(clazz) { TextAccessors.from(clazz) }

    fun glowAccessors(clazz: Class<*>): GlowAccessors =
        glowAccessorsByClass.getOrPut(clazz) { GlowAccessors.from(clazz) }

    fun copy(model: Any, left: Any?, right: Any?, glowEffect: Any?): Any =
        (if (getGlowEffect == null) copy.invoke(model, left, right) else copy.invoke(model, left, right, glowEffect))
            ?: model

    fun createGlowEffect(enable: Boolean): Any? = runCatching {
        copy.parameterTypes[2].getConstructor(Boolean::class.javaPrimitiveType).newInstance(enable)
    }.getOrNull()

    companion object {
        fun from(clazz: Class<*>): ChargeModelAccessors {
            val getGlowEffect = runCatching { clazz.publicMethod("getGlowEffect") }.getOrNull()
            return ChargeModelAccessors(
                getLeft = clazz.publicMethod("getLeft"),
                getRight = clazz.publicMethod("getRight"),
                getGlowEffect = getGlowEffect,
                copy = clazz.copyMethod(if (getGlowEffect == null) 2 else 3),
            )
        }
    }
}

internal class SideAccessors(
    val getTextParams: Method,
    val getIconParams: Method,
    val copy: Method,
) {
    companion object {
        fun from(clazz: Class<*>): SideAccessors = SideAccessors(
            getTextParams = clazz.publicMethod("getTextParams"),
            getIconParams = clazz.publicMethod("getIconParams"),
            copy = clazz.copyMethod(2),
        )
    }
}

internal class TextAccessors(
    val getText: Method,
    val getTextColor: Method,
    val getTurnAnim: Method,
    val copy: Method,
) {
    companion object {
        fun from(clazz: Class<*>): TextAccessors = TextAccessors(
            getText = clazz.publicMethod("getText"),
            getTextColor = clazz.publicMethod("getTextColor"),
            getTurnAnim = clazz.publicMethod("getTurnAnim"),
            copy = clazz.copyMethod(3),
        )
    }
}

internal class GlowAccessors(val copy: Method) {
    companion object {
        fun from(clazz: Class<*>): GlowAccessors = GlowAccessors(
            copy = clazz.copyMethod(1),
        )
    }
}

private fun Class<*>.publicMethod(name: String): Method =
    getMethod(name).apply { isAccessible = true }

private fun Class<*>.copyMethod(parameterCount: Int): Method =
    declaredMethods
        .first { it.name == "copy" && it.parameterTypes.size == parameterCount }
        .apply { isAccessible = true }
