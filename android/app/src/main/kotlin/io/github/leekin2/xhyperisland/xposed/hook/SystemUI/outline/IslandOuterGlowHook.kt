package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.view.View
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.corner.IslandCornerHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.WeakMemberCache
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

object IslandOuterGlowHook : BaseHook() {

    private const val TAG = "HyperIsland[IslandOuterGlow]"

    private const val FEATURE_CONFIG_CLASS = "miui.systemui.dynamicisland.DynamicFeatureConfig"
    private const val ANIMATION_CONTROLLER_CLASS = "miui.systemui.dynamicisland.anim.DynamicIslandAnimationController"
    private const val GLOW_VIEW_CLASS = "miui.systemui.dynamicisland.view.DynamicGlowEffectView"
    private const val FOCUS_CONTROLLER_CLASS = "miui.systemui.notification.focus.FocusNotificationController"
    private const val AVOID_BURN_IN_HELPER_CLASS = "miui.systemui.dynamicisland.display.AvoidScreenBurnInHelper"
    private const val ABS_SHADER_CLASS = "com.mi.widget.core.AbsShader"
    private const val DEFAULT_TEXTURE_BASE_COLOR = "vec3 currentColor = vec3(0.0, 0.5884, 1.0);"
    private const val BIG_VIEW_MARKER = "DynamicIslandBigIslandView"
    private const val EXPANDED_VIEW_MARKER = "DynamicIslandExpandedView"
    private const val RECENT_TTL_MS = 2500L
    private const val MAX_RUNNING_GLOW_VIEWS = 128


    // Cache reflection per runtime; animation callbacks must not scan methods/fields.
    private class SharedGlowAccess(clazz: Class<*>) {
        val glowClass = clazz
        val enabled = clazz.getDeclaredField("enabledGlowEffect").apply { isAccessible = true }
        val alpha = clazz.getDeclaredField("alphaOfGlowEffect").apply { isAccessible = true }
        val upperContainer = clazz.getDeclaredField("mGlowEffectUpperContainer").apply { isAccessible = true }
        val bottomContainer = clazz.getDeclaredField("mGlowEffectBottomContainer").apply { isAccessible = true }
        val upperEffect = clazz.getDeclaredField("mGlowEffectUpperView").apply { isAccessible = true }
        val bottomEffect = clazz.getDeclaredField("mGlowEffectBottomView").apply { isAccessible = true }
        val contentClass = clazz.classLoader!!.loadClass(
            "miui.systemui.dynamicisland.window.content.DynamicIslandContentView",
        )
        val state = contentClass.getMethod("getState")
        val bigIsland = contentClass.getMethod("getBigIslandView")
        val expanded = contentClass.getMethod("getExpandedView")
    }

    private val hookedGlowClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val hookedAnimationClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val hookedFeatureClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val hookedFocusClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val hookedAvoidBurnInClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val hookedShaderSourceClassLoaders = ConcurrentHashMap.newKeySet<Int>()
    private val hookedGeometryClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>()),
    )
    private val glowTargets = WeakHashMap<Any, OwnedGlowTarget>()
    private val runningGlowViews = WeakHashMap<Any, Boolean>()
    private val geometryMethods = WeakMemberCache<Method> { type, name ->
        type.methods.firstOrNull { it.name.substringBefore('$') == name && it.parameterCount == 5 }
    }

    @Volatile private var recentOwnedTarget: OwnedGlowTarget? = null

    fun recordMediaGlowRequest(
        pkg: String,
        notificationKey: String?,
        islandEnabled: Boolean,
        focusEnabled: Boolean,
        islandColor: String?,
        focusColor: String?,
        module: XposedModule,
    ) {
        rememberMediaGlowRequest(pkg, notificationKey, islandEnabled, focusEnabled, islandColor, focusColor)
    }

    fun removeMediaGlowRequest(pkg: String, notificationKey: String?) {
        forgetMediaGlowRequest(pkg, notificationKey)
    }

    private val shader = IslandGlowShader { module, message -> log(module, message) }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        hookDynamicClassLoaders(module)
        hookFocusExtrasBridge(module, param.defaultClassLoader)
        hookPluginGlowSuite(module, param.defaultClassLoader)
        SmallIslandOuterGlow.onConfigChanged()
    }

    override fun onConfigChanged() {
        shader.clearDefaults()
        SmallIslandOuterGlow.onConfigChanged()
    }

    private fun hookDynamicClassLoaders(module: XposedModule) {
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { cl ->
            hookFocusExtrasBridge(module, cl)
            hookPluginGlowSuite(module, cl)
        }
    }

    /** Installs outer-glow hooks for a plugin loader only when its cleanup/handoff hooks are available. */
    private fun hookPluginGlowSuite(module: XposedModule, cl: ClassLoader) {
        if (!hookGlowView(module, cl)) return
        hookFeatureConfig(module, cl)
        hookAnimationController(module, cl)
        hookAvoidBurnInHelper(module, cl)
        hookShaderSource(module, cl)
        hookGlowGeometry(module, cl)
        hookSmallIslandGlow(module, cl)
    }

    private fun hookSmallIslandGlow(module: XposedModule, loader: ClassLoader) {
        if (!HookUtils.isIslandLoaderReady(loader)) return
        runCatching {
            SmallIslandOuterGlow.install(module, loader, ::resolveSmallIslandGlowStyle, { lightBg, style, stockRange ->
                if (style.color != null || style.baseColor != null) {
                    shader.applyGlowPalette(lightBg, style.color, style.singleColor, style.baseColor)
                }
                shader.applyGlowRange(lightBg, module, style.range, stockRange)
            }) { error ->
                logFailureOnce(module, "small-island-glow") { "small island glow failed: ${error.brief()}" }
            }
        }.onFailure { error ->
            logFailureOnce(module, "small-island-glow-install") { "small island glow unavailable: ${error.brief()}" }
        }
    }

    private fun resolveSmallIslandGlowStyle(owner: View): SmallIslandGlowStyle? {
        val extras = extractExtrasFromAnimationState(owner) ?: return null
        val pkg = resolveSourcePkg(extras).orEmpty()
        val channel = resolveSourceChannelId(extras).orEmpty()
        val isMedia = channel == "media" || extras.containsKey("miui.focus.param.media")
        val nativeRequest = extras.getString(BIG_EFFECT_KEY) == EFFECT_VALUE
        val color = extras.getString("hyperisland_island_outer_glow_color")
        val media = mediaGlowRequest(pkg)?.takeIf { request ->
            isMedia || request.notificationKey?.let { key ->
                key == extras.getString("miui.key") || key == resolveStatusBarNotification(extras)?.key
            } == true
        }
        if (media?.islandEnabled == false) return null
        if ((isMedia || media != null) && pkg.isNotBlank() &&
            ConfigManager.getString("pref_media_island_outer_glow_$pkg", "default") == "off"
        ) return null
        val target = when {
            nativeRequest && hasOwnedGlowRequest(extras, GLOW_MODE_STATUS) &&
                pkg.isNotBlank() && channel.isNotBlank() -> OwnedGlowTarget(
                pkg, channel, GLOW_MODE_STATUS, false, true, null, color, createdAt = System.currentTimeMillis(),
            )
            media?.islandEnabled == true -> OwnedGlowTarget(
                pkg, "media", GLOW_MODE_STATUS, false, true, null, media.islandColor, createdAt = media.updatedAt,
            )
            else -> resolveForcedGlobalGlowTarget(extras, GLOW_MODE_STATUS)
        }
        val config = target?.let { resolveGlowColorConfig(GLOW_MODE_STATUS, it) }
            ?: GlowConfig(nativeRequest, parseArgbColor(color))
        if (!config.effectEnabled) return null
        val singleColor = ConfigManager.getBoolean("pref_outer_glow_single_color", false)
        val baseColor = parseArgbColor(ConfigManager.getString("pref_outer_glow_base_color", ""))
        return SmallIslandGlowStyle(
            color = outerGlowColor(config.colorArgb, singleColor, baseColor),
            range = ConfigManager.getInt("pref_outer_glow_range", 0).coerceIn(0, 100),
            singleColor = singleColor,
            baseColor = baseColor,
        )
    }

    private fun hookGlowGeometry(module: XposedModule, loader: ClassLoader) {
        if (!HookUtils.isIslandLoaderReady(loader)) return
        runCatching {
            val delegate = loader.loadClass("miui.systemui.dynamicisland.anim.DynamicIslandAnimationDelegate")
            if (hookedGeometryClasses.contains(delegate)) return@runCatching
            val update = delegate.getDeclaredMethod("containerScheduleUpdate")
            val snapshot = delegate.getDeclaredMethod("snapshotProperties").apply { isAccessible = true }
            val viewField = delegate.getDeclaredField("view").apply { isAccessible = true }
            val updaterField = delegate.getDeclaredField("propertyUpdater").apply { isAccessible = true }
            val updater = updaterField.type
            val radiusMethod = updater.getDeclaredMethod("containerClipRadius", Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType).apply { isAccessible = true }
            val returnType = snapshot.returnType
            val getContainerX = returnType.getMethod("getContainerX")
            val getContainerTransY = returnType.getMethod("getContainerTransY")
            val getContainerClipStart = returnType.getMethod("getContainerClipStart")
            val getContainerClipTop = returnType.getMethod("getContainerClipTop")
            val getContainerClipEnd = returnType.getMethod("getContainerClipEnd")
            val getContainerClipBottom = returnType.getMethod("getContainerClipBottom")
            if (!hookedGeometryClasses.add(delegate)) return@runCatching
            module.profiledHook("IslandOuterGlowHook", update).intercept { chain ->
                val result = chain.proceed()
                // Gesture/clip-only frames bypass updateBigIsland/updateExpanded,
                // where the official glow normally receives its new aperture.
                runCatching {
                    val owner = viewField.get(chain.thisObject) ?: return@runCatching
                    val state = invokeNoArg(owner, "getState")?.javaClass?.simpleName
                    val glow = when (state) {
                        "Expanded" -> invokeNoArg(owner, "getExpandedView")
                        "BigIsland", "ShowOnceBigIsland" -> invokeNoArg(owner, "getBigIslandView")
                        else -> null
                    } ?: return@runCatching
                    val value = snapshot.invoke(chain.thisObject)
                    val cx = (getContainerX.invoke(value) as Number).toFloat()
                    val cy = (getContainerTransY.invoke(value) as Number).toFloat()
                    val clipStart = (getContainerClipStart.invoke(value) as Number).toFloat()
                    val clipTop = (getContainerClipTop.invoke(value) as Number).toFloat()
                    val clipEnd = (getContainerClipEnd.invoke(value) as Number).toFloat()
                    val clipBottom = (getContainerClipBottom.invoke(value) as Number).toFloat()
                    val radius = radiusMethod.invoke(updaterField.get(chain.thisObject), clipTop, clipBottom)
                    val position = geometryMethods.get(glow.javaClass, "updateGlowEffectAnim") ?: return@runCatching
                    position.invoke(glow, cx + clipStart, cy + clipTop, cx + clipEnd, cy + clipBottom, radius)
                }
                result
            }
        }.onFailure { error ->
            logFailureOnce(module, "glow-geometry") { "glow geometry hook unavailable: ${error.brief()}" }
        }
    }

    private fun hookShaderSource(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedShaderSourceClassLoaders.add(clId)) return
        try {
            val clazz = classLoader.loadClass(ABS_SHADER_CLASS)
            val method = clazz.declaredMethods.firstOrNull {
                it.name == "readRawString" && it.parameterCount == 1
            } ?: return
            module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                val result = chain.proceed()
                val source = result as? String ?: return@intercept result
                if (SmallIslandOuterGlow.enabled && "uGlareWidth" in source) {
                    val view = invokeNoArg(chain.thisObject, "getView") as? SmallIslandGlowBackgroundView
                    if (view != null) return@intercept view.maskAperture(source)
                }
                if (!source.contains("uniform vec3 uLightColors[11]") ||
                    !source.contains(DEFAULT_TEXTURE_BASE_COLOR)
                ) {
                    return@intercept source
                }
                source
                    .replaceFirst(
                        "uniform vec2 uResolution;",
                        "uniform vec2 uResolution;\nuniform vec3 uBaseColor;\nuniform float uUseBaseColor;",
                    )
                    .replaceFirst(
                        DEFAULT_TEXTURE_BASE_COLOR,
                        "vec3 currentColor = mix(vec3(0.0, 0.5884, 1.0), uBaseColor, uUseBaseColor);",
                    )
            }
        } catch (_: Throwable) {
            hookedShaderSourceClassLoaders.remove(clId)
        }
    }

    private fun hookAvoidBurnInHelper(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedAvoidBurnInClassLoaders.add(clId)) return
        try {
            val clazz = classLoader.loadClass(AVOID_BURN_IN_HELPER_CLASS)
            val methods = clazz.declaredMethods.filter {
                it.name == "updateViewForAvoidingScreenBurnIn" && it.parameterCount == 2
            }
            methods.forEach { method ->
                module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                    val owner = chain.args.getOrNull(0) as? View
                        ?: return@intercept chain.proceed()
                    val x = owner.translationX
                    val y = owner.translationY
                    // Always run the official guard, including reset/fade strategies.
                    val result = chain.proceed()
                    runCatching {
                        // Reset dispatches normal state/animation updates; those already
                        // pass through setGlowEffectPosition. Do not apply that delta twice.
                        val direction = (chain.args.getOrNull(1) as? Number)?.toInt()
                        if (direction == null || direction !in 0..3) return@runCatching
                        val dx = owner.translationX - x
                        val dy = owner.translationY - y
                        if (dx != 0f || dy != 0f) {
                            val glow = invokeNoArg(owner, "getBigIslandView")
                            for (getter in listOf("getMGlowEffectUpperView", "getMGlowEffectBottomView")) {
                                val effect = glow?.let { invokeNoArg(it, getter) } as? View ?: continue
                                // Older layouts may already inherit the owner's translation.
                                if (isDescendantOf(effect, owner)) continue
                                effect.translationX += dx
                                effect.translationY += dy
                            }
                        }
                    }
                    result
                }
            }
            if (methods.isNotEmpty()) log(module) { "hooked glow follow for dynamic island avoid-screen-burn-in on ${clazz.name}" }
        } catch (_: Throwable) {
        }
    }

    private fun hookFeatureConfig(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedFeatureClassLoaders.add(clId)) return
        try {
            val clazz = classLoader.loadClass(FEATURE_CONFIG_CLASS)
            val method = clazz.declaredMethods.firstOrNull {
                it.name == "getFEATURE_DYNAMIC_ISLAND_SHADER" && it.parameterCount == 0
            } ?: return
            module.profiledHook("IslandOuterGlowHook", method).intercept { true }
            log(module) { "hooked shader feature flag on ${clazz.name}" }
        } catch (_: Throwable) {
        }
    }

    private fun hookAnimationController(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedAnimationClassLoaders.add(clId)) return
        try {
            val clazz = classLoader.loadClass(ANIMATION_CONTROLLER_CLASS)
            val methods = clazz.declaredMethods.filter { it.name == "onStateChange" && it.parameterCount >= 1 }
            methods.forEach { method ->
                module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                    val stateObj = chain.args.getOrNull(0)
                    val mode = resolveStrictGlowMode(stateObj)
                    val extras = extractExtrasFromAnimationState(stateObj)
                    val channelForLog = extras?.getString("hyperisland_channel_id")
                        ?: extras?.getString("hyperisland_source_channel")
//                    if (mode == GLOW_MODE_STATUS || channelForLog == "media") {
//                        log(
//                            module,
//                            "big island state probe: mode=$mode state=${readStateText(stateObj)} data=${extractDynamicData(stateObj)?.javaClass?.name} extrasKeys=${formatBundleKeys(extras)} owner=${extras?.getString(OWNER_KEY)} channel=$channelForLog miuiPkg=${extras?.getString("miui.pkg.name")} miuiKey=${extras?.getString("miui.key")} mediaFocus=${extras?.containsKey("miui.focus.param.media")} big=${extras?.getString(BIG_EFFECT_KEY)} effect=${extras?.getString(EFFECT_KEY)} color=${extras?.getString("hyperisland_island_outer_glow_color")}",
//                        )
//                    }
                    val hasOwnedRequest = mode != GLOW_MODE_AUTO && hasOwnedGlowRequest(extras, mode)
                    var ownedTarget: OwnedGlowTarget? = null
                    if (hasOwnedRequest && extras != null) {
                        val pkg = extras.getString("hyperisland_source_pkg")
                        val channelId = extras.getString("hyperisland_channel_id")
                            ?: extras.getString("hyperisland_source_channel")
                        if (!pkg.isNullOrBlank() && !channelId.isNullOrBlank()) {
                            ownedTarget = OwnedGlowTarget(
                                pkg = pkg,
                                channelId = channelId,
                                mode = mode,
                                focusGlowEnabled = extras.getString(EFFECT_KEY) == EFFECT_VALUE,
                                islandGlowEnabled = extras.getString(BIG_EFFECT_KEY) == EFFECT_VALUE,
                                focusOutEffectColor = extras.getString("hyperisland_focus_out_effect_color"),
                                islandOuterGlowColor = extras.getString("hyperisland_island_outer_glow_color"),
                                createdAt = System.currentTimeMillis(),
                            )
                            recentOwnedTarget = ownedTarget
//                            if (channelId == "media") {
//                                log(
//                                    module,
//                                    "media glow target matched: mode=$mode pkg=$pkg islandGlow=${extras.getString(BIG_EFFECT_KEY)} color=${extras.getString("hyperisland_island_outer_glow_color")}",
//                                )
//                            }
                        }
                    }
                    val mediaFocusTarget = if (mode == GLOW_MODE_EXPAND && !hasOwnedRequest) {
                        resolveMediaFocusGlowTarget(extras, classLoader)
                    } else {
                        null
                    }
                    val forcedTarget = if (mode != GLOW_MODE_AUTO && !hasOwnedRequest && mediaFocusTarget == null) {
                        resolveForcedGlobalGlowTarget(extras, mode)
                    } else {
                        null
                    }
                    if (mediaFocusTarget != null) {
                        recentOwnedTarget = mediaFocusTarget
                    } else if (forcedTarget != null) {
                        recentOwnedTarget = forcedTarget
                    }
                    val mediaRequest = if (isStateTag(stateObj, "BigIsland")) {
                        resolveMediaGlowRequest(extras)
                    } else {
                        null
                    }
                    val usesDefaultGlow = mode != GLOW_MODE_AUTO &&
                            ownedTarget == null &&
                            mediaFocusTarget == null &&
                            forcedTarget == null &&
                            mediaRequest == null
                    if (usesDefaultGlow) {
                        recentOwnedTarget = null
                        stateObj?.let { resolveGlowView(it, mode) }?.let { glowView ->
                            synchronized(glowTargets) { glowTargets.remove(glowView) }
                            shader.restoreDefaultGlowColor(glowView)
                        }
                    }
                    if (mode == GLOW_MODE_EXPAND && (channelForLog == "media" || mediaFocusTarget != null)) {
                        log(module) { "media focus state: owned=$hasOwnedRequest cached=${mediaFocusTarget != null} forced=${forcedTarget != null} effect=${extras?.getString(EFFECT_KEY)} focusColor=${extras?.getString("hyperisland_focus_out_effect_color")} dynamicColor=${extras?.getString("hyperisland_dynamic_glow_color")}" }
                    }

                    // Bind before the native start: with several islands the shared "recent" target
                    // already belongs to whichever island changed last.
                    val target = ownedTarget ?: mediaFocusTarget ?: forcedTarget
                    if (target != null) {
                        stateObj?.let { resolveGlowView(it, mode) }?.let { view ->
                            synchronized(glowTargets) { glowTargets[view] = target }
                        }
                    }

                    val result = chain.proceed()

                    val glowView = resolveGlowView(stateObj ?: return@intercept result, mode)
                    target?.let {
                        if (glowView != null) synchronized(glowTargets) { glowTargets[glowView] = target }
                    }
                    if (usesDefaultGlow && glowView != null) {
                        synchronized(glowTargets) { glowTargets.remove(glowView) }
                        shader.restoreDefaultGlowColor(glowView)
                    }
                    when {
                        isStateTag(stateObj, "BigIsland") && hasOwnedGlowRequest(extras, GLOW_MODE_STATUS) -> {
                            invokeGlowEffectMethod(glowView, "startGlowEffect")
                        }
                        isStateTag(stateObj, "BigIsland") && mediaRequest != null -> {
                            recentOwnedTarget = OwnedGlowTarget(
                                pkg = mediaRequest.pkg,
                                channelId = "media",
                                mode = GLOW_MODE_STATUS,
                                focusGlowEnabled = mediaRequest.focusEnabled,
                                islandGlowEnabled = mediaRequest.islandEnabled,
                                focusOutEffectColor = mediaRequest.focusColor,
                                islandOuterGlowColor = mediaRequest.islandColor,
                                createdAt = System.currentTimeMillis(),
                            )
                            if (glowView != null) synchronized(glowTargets) {
                                glowTargets[glowView] = recentOwnedTarget!!
                            }
                            log(module) { "media glow forced start: pkg=${mediaRequest.pkg} island=${mediaRequest.islandEnabled} color=${mediaRequest.islandColor}" }
                            invokeGlowEffectMethod(glowView, "startGlowEffect")
                        }
                        mode == GLOW_MODE_EXPAND && hasOwnedRequest -> {
                            log(module) { "focus glow start: channel=$channelForLog view=${glowView?.javaClass?.name}" }
                            invokeGlowEffectMethod(glowView, "startGlowEffect")
                        }
                        mediaFocusTarget != null -> {
                            log(module) { "media focus cached start: pkg=${mediaFocusTarget.pkg} color=${mediaFocusTarget.focusOutEffectColor} view=${glowView?.javaClass?.name}" }
                            invokeGlowEffectMethod(glowView, "startGlowEffect")
                        }
                        forcedTarget != null -> {
                            invokeGlowEffectMethod(glowView, "startGlowEffect")
                        }
                        isStateTag(stateObj, "Deleted") -> {
                            invokeGlowEffectMethod(invokeNoArg(stateObj, "getBigIslandView"), "stopGlowEffect")
                        }
                    }
                    result
                }
            }
            if (methods.isNotEmpty()) log(module) { "hooked animation controller on ${clazz.name}" }
        } catch (_: Throwable) {
        }
    }

    private data class SharedGlowHandoffTargets(
        val access: SharedGlowAccess,
        val alphaMethods: List<Method>,
        val visibilityMethod: Method,
    )

    private fun resolveSharedGlowHandoff(clazz: Class<*>): SharedGlowHandoffTargets? = runCatching {
        val access = SharedGlowAccess(clazz)
        val alphaMethods = clazz.declaredMethods.filter {
            it.name.substringBefore('$') == "setAlphaOfGlowEffect" &&
                it.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType))
        }
        val lightClass = clazz.getMethod("getMContainer").returnType
        val visibility = lightClass.getDeclaredMethod(
            "onVisibilityChanged", View::class.java, Int::class.javaPrimitiveType,
        )
        if (alphaMethods.isEmpty()) return@runCatching null
        SharedGlowHandoffTargets(access, alphaMethods, visibility)
    }.getOrNull()

    private fun hookGlowView(module: XposedModule, classLoader: ClassLoader): Boolean {
        val clId = System.identityHashCode(classLoader)
        if (!hookedGlowClassLoaders.add(clId)) return false
        return try {
            val clazz = classLoader.loadClass(GLOW_VIEW_CLASS)
            val usesOs4SharedGlowContainers = clazz.declaredMethods.any {
                (it.name == "stopGlowEffect" ||
                        it.name == "stopGlowEffect\$miui_dynamicisland_release") &&
                        it.parameterCount == 1 &&
                        it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }
            val startMethods = clazz.declaredMethods.filter {
                (it.name == "startGlowEffect" ||
                    it.name == "startGlowEffect\$miui_dynamicisland_release") &&
                    it.parameterCount == 0
            }
            val stopMethods = clazz.declaredMethods.filter {
                (it.name == "stopGlowEffect" ||
                    it.name == "stopGlowEffect\$miui_dynamicisland_release") &&
                    (it.parameterCount == 0 ||
                        (it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType))
            }
            val detachMethods = if (usesOs4SharedGlowContainers) {
                clazz.declaredMethods.filter { it.name == "onDetachedFromWindow" && it.parameterCount == 0 }
            } else {
                emptyList()
            }
            val sharedHandoff = if (usesOs4SharedGlowContainers) {
                resolveSharedGlowHandoff(clazz)
            } else {
                null
            }
            // Do not start outer glow when its cleanup/handoff hooks are missing on this plugin.
            if (startMethods.isEmpty() || stopMethods.isEmpty() ||
                (usesOs4SharedGlowContainers && (detachMethods.isEmpty() || sharedHandoff == null))
            ) {
                logFailureOnce(module, "glow-cleanup-missing") {
                    "skipping IslandOuterGlowHook: required cleanup/handoff hooks missing on ${clazz.name}"
                }
                return false
            }

            hookGlowCornerRadius(module, clazz)
            hookGlowCentre(module, clazz)
            sharedHandoff?.let { hookSharedGlowHandoff(module, clazz, it) }
            val sharedAccess = sharedHandoff?.access
            val methods = startMethods + stopMethods + detachMethods
            methods.forEach { method ->
                module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                    val mode = resolveGlowModeFromGlowView(chain.thisObject)
                    val isStart = method.name.startsWith("startGlowEffect")
                    val isStop = method.name.startsWith("stopGlowEffect")
                    val isDetach = method.name == "onDetachedFromWindow"
                    if (isStart) {
                        shader.applyGlowAppearance(chain.thisObject, module)
                        applyOwnedGlowColor(chain.thisObject, mode, module)
                    }

                    if (!usesOs4SharedGlowContainers) {
                        return@intercept chain.proceed()
                    }

                    val result = chain.proceed()
                    if (isStart) {
                        if (readFieldValue(chain.thisObject, "enabledGlowEffect") == true) {
                            synchronized(runningGlowViews) {
                                if (runningGlowViews.size < MAX_RUNNING_GLOW_VIEWS) {
                                    runningGlowViews[chain.thisObject] = true
                                }
                            }
                        }
                        // A repeated start returns early in 18.3 even if another slot
                        // has hidden the shared containers since the original start.
                        sharedAccess?.let { restoreSharedGlowContainers(chain.thisObject, it, module) }
                    } else if (isStop || isDetach) {
                        synchronized(runningGlowViews) {
                            runningGlowViews.remove(chain.thisObject)
                        }
                        sharedAccess?.let {
                            restoreSharedGlowContainersIfAnotherEffectIsRunning(chain.thisObject, it, module)
                        }
                    }
                    result
                }
            }
            log(module) { "hooked glow view on ${clazz.name}" }
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun hookSharedGlowHandoff(
        module: XposedModule,
        clazz: Class<*>,
        handoff: SharedGlowHandoffTargets,
    ) {
        val access = handoff.access
        handoff.alphaMethods.forEach { method ->
            module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                val result = chain.proceed()
                // The native updater writes the host alpha before the effect alpha.
                // Retry here when BIG becomes visible after EXPAND stopped at alpha=0.
                if ((chain.args[0] as Number).toFloat() > 0f) {
                    restoreSharedGlowContainers(chain.thisObject, access, module)
                }
                result
            }
        }
        // The fake layer can hide the real content until after the final alpha write.
        // LightBgView already observes ancestor visibility to resume its shader; use
        // that same handoff, without posting retries or restarting the animation.
        module.profiledHook("IslandOuterGlowHook", handoff.visibilityMethod).intercept { chain ->
            val result = chain.proceed()
            val parent = (chain.thisObject as? View)?.parent
            if (parent != null && clazz.isInstance(parent)) {
                restoreSharedGlowContainers(parent, access, module)
            }
            result
        }
    }

    private fun restoreSharedGlowContainers(glowView: Any, access: SharedGlowAccess, module: XposedModule) {
        runCatching {
            if (!access.glowClass.isInstance(glowView) || !access.enabled.getBoolean(glowView)) return@runCatching
            val host = glowView as? View ?: return@runCatching
            val alpha = access.alpha.getFloat(glowView)
            if (!alpha.isFinite() || alpha <= 0f || !host.isShown || host.alpha <= 0f) return@runCatching
            val upper = access.upperContainer.get(glowView) as? View ?: return@runCatching
            val bottom = access.bottomContainer.get(glowView) as? View ?: return@runCatching
            val upperEffect = access.upperEffect.get(glowView) as? View ?: return@runCatching
            val bottomEffect = access.bottomEffect.get(glowView) as? View ?: return@runCatching
            if (upper.visibility == View.VISIBLE && bottom.visibility == View.VISIBLE &&
                upperEffect.visibility == View.VISIBLE && bottomEffect.visibility == View.VISIBLE &&
                upperEffect.alpha == alpha && bottomEffect.alpha == alpha) return@runCatching
            var owner = host.parent
            while (owner is View && !access.contentClass.isInstance(owner)) owner = owner.parent
            if (!access.contentClass.isInstance(owner)) return@runCatching
            val activeSlot = when (access.state.invoke(owner)?.javaClass?.simpleName) {
                "BigIsland", "ShowOnceBigIsland" -> access.bigIsland.invoke(owner)
                "Expanded" -> access.expanded.invoke(owner)
                else -> null
            }
            if (activeSlot !== glowView) return@runCatching
            // Interrupted app animations may temporarily reparent the effect views.
            if (upperEffect.parent !== upper || bottomEffect.parent !== bottom) return@runCatching
            upper.visibility = View.VISIBLE
            bottom.visibility = View.VISIBLE
            upperEffect.visibility = View.VISIBLE
            bottomEffect.visibility = View.VISIBLE
            upperEffect.alpha = alpha
            bottomEffect.alpha = alpha
            upperEffect.invalidate()
            bottomEffect.invalidate()
            log(module) { "restored active shared glow: slot=${host.javaClass.simpleName} alpha=$alpha" }
        }.onFailure { error ->
            logFailureOnce(module, "glow-handoff-restore") { "glow handoff restore failed: ${error.brief()}" }
        }
    }

    private data class GlowTranslationAccess(
        val content: Class<*>,
        val delegate: Method,
        val snapshot: Method,
        val x: Method,
        val y: Method,
    )

    private fun hookGlowCornerRadius(module: XposedModule, clazz: Class<*>) {
        val translation = resolveGlowTranslation(module, clazz)
        val methods = clazz.declaredMethods.filter {
            it.name.substringBefore('$') == "setGlowEffectPosition" && it.parameterCount == 5 &&
                it.parameterTypes.all { type -> type == Float::class.javaPrimitiveType }
        }
        methods.forEach { method ->
            // Both transforms share one interceptor and at most one argument array. Native
            // coordinates are still updated when disabled; only our extra work is skipped.
            module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                if (canSkipGlowGeometry(view)) return@intercept chain.proceed()
                var args = translation?.let { translatedGlowArgs(view, chain.args, it) }
                val radius = runCatching {
                    val expanded = when {
                        view.javaClass.name.contains(EXPANDED_VIEW_MARKER) -> true
                        view.javaClass.name.contains(BIG_VIEW_MARKER) -> false
                        else -> return@runCatching null
                    }
                    val configured = IslandCornerHook.configuredPx(view, expanded) ?: return@runCatching null
                    val width = (chain.args[2] as Number).toFloat() - (chain.args[0] as Number).toFloat()
                    val height = (chain.args[3] as Number).toFloat() - (chain.args[1] as Number).toFloat()
                    if (!width.isFinite() || !height.isFinite() || width < 0f || height < 0f) return@runCatching null
                    configured.coerceAtMost(minOf(width, height) / 2f)
                }.getOrNull()
                if (radius != null && radius != (chain.args[4] as? Number)?.toFloat()) {
                    if (args == null) args = chain.args.toTypedArray()
                    args[4] = radius
                }
                if (args == null) chain.proceed() else chain.proceed(args)
            }
        }
    }

    /**
     * The system places the glow with `centre - width / 2`, using the width of that moment, and
     * resizes the glow view afterwards. Without a second position call the ring stays off centre.
     */
    private fun hookGlowCentre(module: XposedModule, clazz: Class<*>) {
        clazz.declaredMethods.filter {
            it.name.substringBefore('$') == "initGlowEffect" && it.parameterCount == 2
        }.forEach { method ->
            module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    for (getter in listOf("getMGlowEffectUpperView", "getMGlowEffectBottomView")) {
                        val effect = invokeNoArg(chain.thisObject, getter) as? View ?: continue
                        // Remove first: a second init on the same view must not correct twice.
                        effect.removeOnLayoutChangeListener(keepGlowCentre)
                        effect.addOnLayoutChangeListener(keepGlowCentre)
                    }
                }
                result
            }
        }
    }

    private val keepGlowCentre = View.OnLayoutChangeListener { view, left, top, right, bottom,
        oldLeft, oldTop, oldRight, oldBottom ->
        safely(TAG) {
            val dx = glowCentreShift(oldLeft, oldRight, left, right)
            val dy = glowCentreShift(oldTop, oldBottom, top, bottom)
            if (dx != 0f) view.translationX += dx
            if (dy != 0f) view.translationY += dy
        }
    }

    private fun resolveGlowTranslation(module: XposedModule, clazz: Class<*>): GlowTranslationAccess? =
        runCatching {
            val content = clazz.classLoader!!.loadClass(
                "miui.systemui.dynamicisland.window.content.DynamicIslandContentView",
            )
            val delegate = content.getMethod("getAnimatorDelegate")
            val snapshot = delegate.returnType.getDeclaredMethod("snapshotProperties").apply { isAccessible = true }
            GlowTranslationAccess(content, delegate, snapshot,
                snapshot.returnType.getMethod("getContainerX"), snapshot.returnType.getMethod("getContainerTransY"))
        }.onFailure { error ->
            logFailureOnce(module, "glow-translation") { "glow translation hook unavailable: ${error.brief()}" }
        }.getOrNull()

    private fun translatedGlowArgs(
        glow: View,
        source: List<Any?>,
        access: GlowTranslationAccess,
    ): Array<Any?>? = runCatching {
        var ancestor = glow.parent
        while (ancestor is View && !access.content.isInstance(ancestor)) ancestor = ancestor.parent
        val owner = ancestor as? View ?: return@runCatching null
        if (!access.content.isInstance(owner)) return@runCatching null
        val upper = invokeNoArg(glow, "getMGlowEffectUpperView") as? View
        val bottom = invokeNoArg(glow, "getMGlowEffectBottomView") as? View
        if ((upper != null && isDescendantOf(upper, owner)) ||
            (bottom != null && isDescendantOf(bottom, owner))) return@runCatching null
        val delegate = access.delegate.invoke(owner) ?: return@runCatching null
        val props = access.snapshot.invoke(delegate)
        val dx = owner.translationX - (access.x.invoke(props) as Number).toFloat()
        val dy = owner.translationY - (access.y.invoke(props) as Number).toFloat()
        if (!dx.isFinite() || !dy.isFinite() || (dx == 0f && dy == 0f)) return@runCatching null
        source.toTypedArray().also {
            it[0] = (it[0] as Number).toFloat() + dx
            it[1] = (it[1] as Number).toFloat() + dy
            it[2] = (it[2] as Number).toFloat() + dx
            it[3] = (it[3] as Number).toFloat() + dy
        }
    }.getOrNull()

    private fun isDescendantOf(view: View, owner: View): Boolean {
        var parent = view.parent
        while (parent is View) {
            if (parent === owner) return true
            parent = parent.parent
        }
        return false
    }

    private fun canSkipGlowGeometry(view: Any?): Boolean {
        if (view == null || readFieldValue(view, "enabledGlowEffect") != false) return false
        // An owned request is assigned before native start, so first-frame preparation survives.
        if (shouldApplyOwnedGlowForMode(GLOW_MODE_STATUS) || shouldApplyOwnedGlowForMode(GLOW_MODE_EXPAND)) return false
        return synchronized(glowTargets) { !glowTargets.containsKey(view) }
    }

    private fun hookFocusExtrasBridge(module: XposedModule, classLoader: ClassLoader) {
        val clId = System.identityHashCode(classLoader)
        if (!hookedFocusClassLoaders.add(clId)) return
        try {
            val clazz = classLoader.loadClass(FOCUS_CONTROLLER_CLASS)
            val methods = clazz.declaredMethods.filter {
                it.name == "setUpDynamicIslandDataBundle" &&
                        it.parameterCount == 1 &&
                        it.parameterTypes.firstOrNull()?.name == "android.service.notification.StatusBarNotification"
            }
            methods.forEach { method ->
                module.profiledHook("IslandOuterGlowHook", method).intercept { chain ->
                    val result = chain.proceed()
                    val sbn = chain.args.firstOrNull() as? StatusBarNotification
                        ?: return@intercept result
                    val sourceExtras = sbn.notification?.extras ?: return@intercept result
                    val targetBundle = result as? Bundle ?: return@intercept result
                    bridgeEffectExtras(sourceExtras, targetBundle)
                    bridgeDynamicGlowColor(sbn, targetBundle, classLoader)
                    val channelId = targetBundle.getString("hyperisland_channel_id")
                        ?: targetBundle.getString("hyperisland_source_channel")
                    if (sourceExtras.containsKey("miui.focus.param.media") || channelId == "media") {
                        log(module) { "media glow bridge: pkg=${sbn.packageName} channel=$channelId big=${targetBundle.getString(BIG_EFFECT_KEY)} effect=${targetBundle.getString(EFFECT_KEY)} islandColor=${targetBundle.getString("hyperisland_island_outer_glow_color")} focusColor=${targetBundle.getString("hyperisland_focus_out_effect_color")} dynamicColor=${targetBundle.getString("hyperisland_dynamic_glow_color")}" }
                    }
                    result
                }
            }
            if (methods.isNotEmpty()) log(module) { "hooked focus extras bridge on ${clazz.name}" }
        } catch (_: Throwable) {
        }
    }


    private fun applyOwnedGlowColor(glowView: Any?, mode: Int, module: XposedModule) {
        if (glowView == null) return
        if (mode == GLOW_MODE_AUTO) return
        // The view's own target stays valid until its island changes; it may restart much later.
        val target = synchronized(glowTargets) { glowTargets[glowView] }?.takeIf { it.mode == mode }
            ?: recentOwnedTarget?.takeIf { shouldApplyOwnedGlowForMode(mode) }
            ?: return

        val cfg = resolveGlowColorConfig(mode, target)
        val singleColorEnabled = ConfigManager.getBoolean("pref_outer_glow_single_color", false)
        val baseColor = parseArgbColor(ConfigManager.getString("pref_outer_glow_base_color", ""))
        val color = outerGlowColor(cfg.colorArgb, singleColorEnabled, baseColor).takeIf { cfg.effectEnabled }
        val lightBg = invokeNoArg(glowView, "getMContainer") ?: return
        val applied = shader.applyGlowPalette(lightBg, color, singleColorEnabled, baseColor, glowView) ?: return
        if (mode == GLOW_MODE_EXPAND || target.channelId == "media") {
            log(module) { "glow color apply: mode=$mode target=${target.pkg}/${target.channelId} forced=${target.forcedGlobal} enabled=${cfg.effectEnabled} single=$singleColorEnabled color=${cfg.colorArgb?.let { String.format("#%08X", it) }} shaderApplied=$applied" }
        }
    }


    private fun formatBundleKeys(bundle: Bundle?): String {
        if (bundle == null) return "null"
        return bundle.keySet().joinToString(prefix = "[", postfix = "]", limit = 40, truncated = "...")
    }

    private fun logGlowViewProbe(module: XposedModule, glowView: Any?, mode: Int) {
        if (glowView == null) return
        val target = recentOwnedTarget
        log(module) { "glow view probe: mode=$mode class=${glowView.javaClass.name} target=${target?.pkg}/${target?.channelId} targetMode=${target?.mode}" }
        logObjectShape(module, "glowView", glowView)
        invokeNoArg(glowView, "getMContainer")?.let { container ->
            logObjectShape(module, "glowContainer", container)
            shader.resolveLightBgShader(glowView)?.let { shader ->
                logObjectShape(module, "glowShader", shader)
                this.shader.resolveRuntimeShader(shader)?.let { runtimeShader ->
                    logObjectShape(module, "runtimeShader", runtimeShader)
                }
            }
        }
    }

    private fun logObjectShape(module: XposedModule, label: String, obj: Any) {
        val cls = obj.javaClass
        val fields = cls.declaredFields.joinToString(limit = 24, truncated = "...") { field ->
            "${field.name}:${field.type.simpleName}"
        }
        val methods = cls.declaredMethods
            .filter { it.parameterCount == 0 }
            .joinToString(limit = 24, truncated = "...") { method ->
                "${method.name}():${method.returnType.simpleName}"
            }
        log(module) { "$label shape: class=${cls.name} fields=[$fields] noArgMethods=[$methods]" }
    }

    private fun shouldApplyOwnedGlowForMode(mode: Int): Boolean {
        if (mode == GLOW_MODE_AUTO) return false
        val target = recentOwnedTarget ?: return false
        if (System.currentTimeMillis() - target.createdAt > RECENT_TTL_MS) return false
        return target.mode == mode
    }

    private fun restoreSharedGlowContainersIfAnotherEffectIsRunning(
        stoppedView: Any,
        access: SharedGlowAccess,
        module: XposedModule,
    ) {
        synchronized(runningGlowViews) {
            val iterator = runningGlowViews.keys.iterator()
            while (iterator.hasNext()) {
                val glowView = iterator.next()
                if (glowView === stoppedView) {
                    iterator.remove()
                    continue
                }
                if (readFieldValue(glowView, "enabledGlowEffect") != true) {
                    iterator.remove()
                    continue
                }
                // Keep transiently invisible consumers registered. The native alpha/
                // visibility callbacks retry when their real content becomes visible.
                if (!access.glowClass.isInstance(glowView)) continue
                runCatching {
                    if (access.upperContainer.get(glowView) === access.upperContainer.get(stoppedView) &&
                        access.bottomContainer.get(glowView) === access.bottomContainer.get(stoppedView)) {
                        restoreSharedGlowContainers(glowView, access, module)
                    }
                }
            }
        }
    }

    private fun isStateTag(stateObj: Any?, tag: String): Boolean =
        readStateText(stateObj)?.contains(tag) == true

    private fun resolveStrictGlowMode(stateObj: Any?): Int {
        val state = invokeNoArg(stateObj ?: return GLOW_MODE_AUTO, "getState") ?: return GLOW_MODE_AUTO
        return when {
            state.javaClass.simpleName == "Expanded" -> GLOW_MODE_EXPAND
            // ShowOnceBigIsland is a stable, status-sized island without an
            // expanded state. Treat it like BigIsland so the global "force"
            // matching path can apply the island glow as well.
            state.javaClass.simpleName == "BigIsland" ||
                    state.javaClass.simpleName == "ShowOnceBigIsland" -> GLOW_MODE_STATUS
            else -> GLOW_MODE_AUTO
        }
    }

    private fun resolveGlowView(contentView: Any, mode: Int): Any? {
        return when (mode) {
            GLOW_MODE_STATUS -> invokeNoArg(contentView, "getBigIslandView")
            GLOW_MODE_EXPAND -> invokeNoArg(contentView, "getExpandedView")
            else -> null
        }
    }

    private fun resolveGlowModeFromGlowView(glowView: Any): Int {
        val cls = glowView.javaClass.name
        return when {
            cls.contains(EXPANDED_VIEW_MARKER) -> GLOW_MODE_EXPAND
            cls.contains(BIG_VIEW_MARKER) -> GLOW_MODE_STATUS
            shouldApplyOwnedGlowForMode(GLOW_MODE_STATUS) -> GLOW_MODE_STATUS
            shouldApplyOwnedGlowForMode(GLOW_MODE_EXPAND) -> GLOW_MODE_EXPAND
            else -> GLOW_MODE_AUTO
        }
    }

    private fun extractExtrasFromAnimationState(stateObj: Any?): Bundle? {
        val dataObj = extractDynamicData(stateObj) ?: return null
        invokeNoArg(dataObj, "getExtras")?.let { if (it is Bundle) return it }
        readFieldValue(dataObj, "extras")?.let { if (it is Bundle) return it }
        readFieldValue(dataObj, "mExtras")?.let { if (it is Bundle) return it }
        return null
    }

    private fun extractDynamicData(stateObj: Any?): Any? {
        if (stateObj == null) return null
        listOf("getCurrentIslandData", "getIslandData", "getData").forEach { name ->
            invokeNoArg(stateObj, name)?.let { return it }
        }
        return null
    }

    private fun readStateText(stateObj: Any?): String? {
        return invokeNoArg(stateObj ?: return null, "getState")?.toString()
    }

    private fun invokeGlowEffectMethod(view: Any?, baseMethodName: String) {
        if (view == null) return
        findNoArgMethod(view.javaClass, baseMethodName)?.let {
            runCatching {
                it.isAccessible = true
                it.invoke(view)
            }
            return
        }
        findNoArgMethod(view.javaClass, "$baseMethodName\$miui_dynamicisland_release")?.let {
            runCatching {
                it.isAccessible = true
                it.invoke(view)
            }
            return
        }
        invokeNoArg(view, "getGlowEffectView")?.let {
            invokeGlowEffectMethod(it, baseMethodName)
            return
        }
    }

}

/** HyperOS' own first glow color. */
internal const val DEFAULT_GLOW_COLOR = 0xFF0096FF.toInt()

/** One color needs a color: without a chosen one HyperOS would keep all of its own. The base color stands in. */
internal fun outerGlowColor(chosen: Int?, singleColor: Boolean, baseColor: Int?): Int? =
    chosen ?: if (singleColor) baseColor ?: DEFAULT_GLOW_COLOR else null

/** Translation that keeps the centre of a view still when its edges move from old to new. */
internal fun glowCentreShift(oldStart: Int, oldEnd: Int, start: Int, end: Int): Float =
    ((oldStart + oldEnd) - (start + end)) / 2f
