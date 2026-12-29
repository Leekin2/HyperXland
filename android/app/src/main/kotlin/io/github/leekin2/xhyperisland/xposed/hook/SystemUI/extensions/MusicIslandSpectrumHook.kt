// Partly based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.content.Context
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.ArtworkPalette
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.MusicSpectrum
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.SpectrumPolicy
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.SpectrumView
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.MainRefresh
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.describeError
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

object MusicIslandSpectrumHook : BaseHook() {
    internal const val PREF_ENABLED = "pref_music_island_spectrum"
    private const val TAG = "HyperIsland[MusicSpectrum]"
    private const val HOLDER = "miui.systemui.dynamicisland.module.IslandIconViewHolder"
    private const val HOLDER_COMPANION = "$HOLDER\$Companion"
    private val hooked = Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    private val main = SafeHandler(TAG)
    private val configRefresh = MainRefresh(TAG) {
        if (!enabled()) MusicSpectrum.disable()
    }

    override fun getTag() = TAG

    override val configChangeKey: String = PREF_ENABLED

    override fun onConfigChanged() {
        configRefresh.schedule()
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        MusicSpectrum.reporter = { message, failure ->
            if (failure == null) log(module) { message }
            else logWarn(module, "$message: ${describeError(failure)}")
        }
        install(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { install(module, it) }
    }

    private fun install(module: XposedModule, loader: ClassLoader) {
        installClass(module, "music island controller", { MediaIslandController.find(loader) }, ::hookMedia)
        installClass(module, HOLDER, { Class.forName(HOLDER, false, loader) }, ::hookHolder)
    }

    private fun installClass(
        module: XposedModule,
        name: String,
        find: () -> Class<*>,
        hook: (XposedModule, Class<*>) -> Unit,
    ) {
        runCatching {
            val type = find()
            synchronized(hooked) {
                if (hooked.add(type)) hook(module, type)
            }
        }.onFailure {
            if (it !is ClassNotFoundException) logWarn(module, "$name: ${it.brief()}")
        }
    }

    private fun hookMedia(module: XposedModule, type: Class<*>) {
        val methods = type.declaredMethods
        val updates = methods.filter {
            it.parameterCount == 3 && when (it.name) {
                "addDynamicIslandView" -> it.parameterTypes[2].simpleName == "MediaData"
                "generateRightImage" -> it.parameterTypes[1].simpleName == "MediaData"
                else -> false
            }
        }
        if (updates.isEmpty()) return
        val castDevice = type.field("castDeviceType")
        val context = type.field("context")
        for (method in updates) {
            val mediaIndex = if (method.name == "generateRightImage") 1 else 2
            val media = method.parameterTypes[mediaIndex]
            val pkg = media.field("packageName") ?: continue
            val user = media.field("userId") ?: continue
            val key = media.field("notificationKey")
            val playing = media.field("isPlaying")
            val token = media.field("token")
            val artwork = media.field("artwork")
            val mediaId = media.field("mediaId")
            module.profiledHook("MusicIslandSpectrumHook", method).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    val controller = chain.thisObject
                    val data = chain.args[mediaIndex] ?: return@runCatching
                    if (!enabled()) {
                        (key?.get(data) as? String)?.let { onMain { MusicSpectrum.removed(it) } }
                        return@runCatching
                    }
                    val ctx = SpectrumPolicy.resolveHostContext(context?.get(controller) as? Context)
                        ?: return@runCatching
                    val name = pkg.get(data) as? String ?: return@runCatching
                    val userId = user.getInt(data)
                    val notificationKey = (key?.get(data) as? String)?.takeIf { it.isNotEmpty() } ?: "$name|$userId"
                    val isPlaying = playing?.get(data) as? Boolean
                    val route = castDevice?.get(controller)?.toString().orEmpty()
                    val session = token?.get(data) as? MediaSession.Token
                    val cover = artwork?.get(data) as? Icon
                    val coverTrack = "$name|$userId|$notificationKey|${mediaId?.get(data)}"
                    onMain {
                        if (MusicSpectrum.media(ctx, notificationKey, name, userId, isPlaying, route, session)) {
                            ArtworkPalette.update(ctx, coverTrack, cover)
                        }
                    }
                }
                result
            }
        }
        methods.filter {
            it.name.startsWith("removeDynamicIslandView") &&
                it.parameterTypes.contentEquals(arrayOf(String::class.java, Boolean::class.javaPrimitiveType))
        }.forEach { method ->
            module.profiledHook("MusicIslandSpectrumHook", method).intercept { chain ->
                val result = chain.proceed()
                (chain.args.firstOrNull() as? String)?.let { key -> onMain { MusicSpectrum.removed(key) } }
                result
            }
        }
        deoptimizeByName(module, type, "onCastInfoChanged", "reInflateView\$2")
    }

    private fun hookHolder(module: XposedModule, type: Class<*>) {
        val containerField = type.field("iconContainer") ?: return
        val lottieField = type.field("lottieView") ?: return
        val fixedField = type.field("fixIcon")
        val picInfo = type.field("picInfo")
        val getPicInfo = type.methods.firstOrNull { it.name == "getPicInfo" && it.parameterCount == 0 }
        val top = type.field("gradientTopColor")
        val bottom = type.field("gradientBottomColor")
        val topFallback = type.field("colorTertiary")
        val bottomFallback = type.field("colorPrimary")

        for (method in type.declaredMethods) {
            val event = method.name
            val bind = (event == "bind" || event == "updatePartial") && method.parameterCount == 2
            val lifecycle = method.parameterCount == 0 &&
                event in setOf("onShow", "onHidden", "onDetach", "playAnimation", "registerLottieCallback")
            if (!bind && !lifecycle) continue
            module.profiledHook("MusicIslandSpectrumHook", method).intercept { chain ->
                val result = chain.proceed()
                val holder = chain.thisObject?.let(::WeakReference)
                onMain {
                    runCatching {
                        val instance = holder?.get() ?: return@runCatching
                        val container = containerField.get(instance) as? FrameLayout ?: return@runCatching
                        val existing = (0 until container.childCount).firstNotNullOfOrNull {
                            container.getChildAt(it) as? SpectrumView
                        }
                        when (event) {
                            "onDetach" -> existing?.dispose()
                            "onHidden" -> existing?.allow(false)
                            "playAnimation", "registerLottieCallback" -> existing?.suppressOriginal()
                            else -> {
                                val info = getPicInfo?.invoke(instance) ?: picInfo?.get(instance)
                                val pic = info?.javaClass?.getMethod("getPic")?.invoke(info) as? String
                                val wired = pic == "miui_music_cast_others" && MusicSpectrum.wired
                                val waveform = pic == "musicWave" || pic == "musicPause"
                                if (!enabled() || (!wired && !waveform)) {
                                    existing?.dispose()
                                    return@runCatching
                                }
                                val original = (if (wired) fixedField else lottieField)?.get(instance) as? View
                                if (original?.parent !== container) {
                                    existing?.dispose()
                                    return@runCatching
                                }
                                val layout = original.layoutParams as? FrameLayout.LayoutParams ?: return@runCatching
                                val view = existing ?: SpectrumView(container.context) {
                                    val owner = holder.get()
                                    SpectrumView.CoverColors(
                                        coverColor(top, topFallback, 217, owner),
                                        coverColor(bottom, bottomFallback, 179, owner),
                                    )
                                }
                                view.bind(original, pic == "musicWave", wired)
                                if (view.parent == null) container.addView(view, FrameLayout.LayoutParams(layout))
                                if (event == "onShow") view.allow(true)
                            }
                        }
                    }.onFailure { MusicSpectrum.reportOnce("holder_$event", it) }
                }
                result
            }
        }

        // Repaint paused/muted bars immediately when async album-art gradient colors arrive.
        for (m in type.declaredMethods) {
            if (m.name.startsWith("setLottieColor") &&
                !Modifier.isAbstract(m.modifiers) &&
                !Modifier.isNative(m.modifiers)
            ) {
                module.profiledHook("MusicIslandSpectrumHook", m).intercept { chain ->
                    val result = chain.proceed()
                    if (enabled()) onMain { MusicSpectrum.notifyPaletteChanged() }
                    result
                }
                runCatching { module.deoptimize(m) }
            }
        }
        runCatching {
            val companion = Class.forName(HOLDER_COMPANION, false, type.classLoader)
            val setterNames = setOf(
                "setGradientTopColor",
                "setGradientBottomColor",
                "setColorTertiary",
                "setColorPrimary",
            )
            for (setterName in setterNames) {
                runCatching {
                    val setter = companion.getDeclaredMethod(setterName, Int::class.javaPrimitiveType)
                    module.profiledHook("MusicIslandSpectrumHook", setter).intercept { chain ->
                        val result = chain.proceed()
                        if (enabled()) onMain { MusicSpectrum.notifyPaletteChanged() }
                        result
                    }
                    runCatching { module.deoptimize(setter) }
                }
            }
            for (cm in companion.declaredMethods) {
                if (!Modifier.isAbstract(cm.modifiers) && !Modifier.isNative(cm.modifiers) &&
                    cm.name !in setterNames
                ) {
                    runCatching { module.deoptimize(cm) }
                }
            }
        }

        // Prevent Android 16/17 ART from inlining hooked private/final methods into their callers.
        deoptimizeByName(module, type, "setSmallIcon", "setFixIcon", "setIcon", "bind", "updatePartial", "onShow")
        for (m in type.declaredMethods) {
            if (m.name.startsWith("playAnimation\$") || m.name.contains("Gradient") || m.name.contains("Color")) {
                runCatching { module.deoptimize(m) }
            }
        }
    }

    private fun deoptimizeByName(module: XposedModule, owner: Class<*>, vararg names: String) {
        val set = names.toSet()
        for (m in owner.declaredMethods) {
            if (m.name in set && !Modifier.isAbstract(m.modifiers) && !Modifier.isNative(m.modifiers)) {
                runCatching { module.deoptimize(m) }
            }
        }
    }

    private fun enabled() = ConfigManager.getBoolean(PREF_ENABLED, false)

    private fun coverColor(primary: Field?, fallback: Field?, fallbackAlpha: Int, holder: Any?): Int {
        val value = primary.color(holder)
        if (value != -1) return value
        val raw = fallback.color(holder)
        return if (raw == -1) -1 else (raw and 0x00FFFFFF) or (fallbackAlpha shl 24)
    }

    private fun Field?.color(holder: Any?): Int =
        runCatching { this?.getInt(holder) ?: -1 }.getOrDefault(-1)

    private fun Class<*>.field(name: String): Field? {
        var owner: Class<*>? = this
        while (owner != null) {
            val field = runCatching { owner.getDeclaredField(name) }.getOrNull()
            if (field != null) return field.apply { isAccessible = true }
            owner = owner.superclass
        }
        return null
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == main.looper) safely(TAG) { action() }
        else main.post { safely(TAG) { action() } }
    }
}
