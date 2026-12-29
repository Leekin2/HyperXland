package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.LiqudGlass

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.View
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.logWarn
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import java.lang.ref.WeakReference
import java.lang.reflect.Method

internal class RefractiveScreenCapture(
    host: View,
    private val prepareFrame: (Bitmap) -> Bitmap,
    private val onFrame: (Bitmap, Float, Float, Float, Float) -> Unit,
    private val canResume: () -> Boolean,
) {
    companion object {
        private const val TAG = "HyperIsland[TrueRefraction]"
        private const val HIDDEN_POLL_MS = 250L
        private const val HIDDEN_LONG_POLL_MS = 1_000L
        private const val HIDDEN_LONG_MS = 10_000L
    }

    private val host = WeakReference(host)
    private val mainHandler = SafeHandler(TAG)
    @Volatile
    private var worker: Handler? = null
    @Volatile
    private var generation = 0
    @Volatile
    private var paused = false
    @Volatile
    private var pausedAt = 0L
    @Volatile
    private var captureAccess: CaptureAccess? = null
    private var captureFps = 20
    private var captureScale = 0.3f
    private val location = IntArray(2)
    @Volatile
    private var viewSnapshot = ViewSnapshot.EMPTY
    @Volatile
    private var captureRegion: Rect? = null
    @Volatile
    var hasFrame = false
        private set

    @Volatile
    var screenX = 0f
        private set

    @Volatile
    var screenY = 0f
        private set

    fun updateSettings(fps: Int, scale: Float) {
        val nextFps = fps.coerceIn(1, 90)
        val nextScale = scale.coerceIn(0.1f, 1f)
        if (captureFps == nextFps && captureScale == nextScale) return
        if (worker != null) stop()
        captureFps = nextFps
        captureScale = nextScale
    }

    fun start() {
        if (worker != null) {
            paused = false
            return
        }
        val snapshot = viewSnapshot
        if (!snapshot.canCapture) return
        val captureWorker = GlassCaptureManager.acquire()
        worker = captureWorker
        paused = false
        generation++
        val token = generation
        captureWorker.post { safely(TAG) { initializeCapture(token, snapshot.displayId) } }
    }

    private fun initializeCapture(token: Int, displayId: Int) {
        if (token != generation) return
        if (!viewSnapshot.canCapture) {
            mainHandler.post { safely(TAG) { if (token == generation) stop() } }
            return
        }
        val access = runCatching {
            CaptureAccess.create(
                displayId,
                captureScale,
                { captureRegion },
                { viewSnapshot.excludeLayers },
            )
        }
            .onFailure { logError("$TAG unavailable: ${it.brief()}") }
            .getOrNull()
        if (access == null) {
            mainHandler.post { safely(TAG) { if (token == generation) stop() } }
            return
        }
        captureAccess = access
//        logWarn(
//            "$TAG started path=${access.path} fps=$captureFps scale=$captureScale " +
//                "with excluded island layers",
//        )
        capture(token)
    }

    fun stop() {
        if (worker == null && captureAccess == null && !hasFrame) return
        generation++
        worker = null
        captureAccess = null
        hasFrame = false
        host.get()?.postInvalidateOnAnimation()
    }

    /** No screenshots while the host is hidden; only its visibility is looked at until it is back. */
    fun pause() {
        if (!paused) pausedAt = SystemClock.uptimeMillis()
        paused = true
    }

    private fun resumeWhenVisible(token: Int) {
        mainHandler.post {
            safely(TAG) {
                if (token != generation) return@safely
                if (host.get()?.isAttachedToWindow != true) stop() else if (canResume()) paused = false
            }
        }
        val long = SystemClock.uptimeMillis() - pausedAt >= HIDDEN_LONG_MS
        scheduleCapture(token, if (long) HIDDEN_LONG_POLL_MS else HIDDEN_POLL_MS)
    }

    fun release() {
        stop()
        host.clear()
    }

    fun updateViewSnapshot(canCapture: Boolean) {
        val view = host.get() ?: return
        if (!canCapture) {
            if (viewSnapshot.canCapture) viewSnapshot = ViewSnapshot.EMPTY
            return
        }
        runCatching {
            view.getLocationOnScreen(location)
            screenX = location[0].toFloat()
            screenY = location[1].toFloat()
            val displayId = view.display?.displayId ?: 0
            if (viewSnapshot.canCapture && viewSnapshot.displayId == displayId) return
            viewSnapshot = ViewSnapshot(
                canCapture = true,
                displayId = displayId,
                excludeLayers = CaptureAccess.currentExcludeLayers(view),
            )
        }.onFailure {
            viewSnapshot = ViewSnapshot.EMPTY
        }
    }

    fun updateCaptureRegion(
        localBounds: RectF,
        blurRadius: Float,
        refractionDistance: Float,
    ) {
        val view = host.get() ?: return
        if (localBounds.isEmpty) return
        runCatching {
            view.getLocationOnScreen(location)
            screenX = location[0].toFloat()
            screenY = location[1].toFloat()
            val metrics = view.resources.displayMetrics
            val padding = kotlin.math.ceil(
                maxOf(blurRadius * 2f, refractionDistance * 1.25f, 1f),
            ).toInt()
            val left = kotlin.math.floor(screenX + localBounds.left - padding).toInt()
                .coerceIn(0, metrics.widthPixels)
            val top = kotlin.math.floor(screenY + localBounds.top - padding).toInt()
                .coerceIn(0, metrics.heightPixels)
            val right = kotlin.math.ceil(screenX + localBounds.right + padding).toInt()
                .coerceIn(0, metrics.widthPixels)
            val bottom = kotlin.math.ceil(screenY + localBounds.bottom + padding).toInt()
                .coerceIn(0, metrics.heightPixels)
            if (right <= left || bottom <= top) {
                captureRegion = null
            } else {
                val current = captureRegion
                if (current == null || current.left != left || current.top != top ||
                    current.right != right || current.bottom != bottom
                ) {
                    captureRegion = Rect(left, top, right, bottom)
                }
            }
        }
    }

    private fun scheduleCapture(token: Int, delay: Long) {
        worker?.postDelayed({ safely(TAG) { capture(token) } }, delay)
    }

    private fun capture(token: Int) {
        if (token != generation) return
        if (!viewSnapshot.canCapture) {
            mainHandler.post { safely(TAG) { if (token == generation) stop() } }
            return
        }
        if (paused) {
            resumeWhenVisible(token)
            return
        }
        val access = captureAccess ?: return
        val startedAt = SystemClock.uptimeMillis()
        val result = runCatching { access.capture() }
        val frame = result.getOrNull()
        if (result.isFailure || frame == null) {
            logError(
                "$TAG capture failed, falling back to native blur: " +
                    (result.exceptionOrNull()?.message ?: "empty frame"),
            )
            mainHandler.post { safely(TAG) { if (token == generation) stop() } }
            return
        }
        if (token != generation) {
            if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            return
        }
        val preparedBitmap = runCatching { prepareFrame(frame.bitmap) }
            .onFailure { error ->
                logError("$TAG frame preparation failed: ${error.brief()}")
                if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            }
            .getOrNull() ?: run {
                mainHandler.post { safely(TAG) { if (token == generation) stop() } }
                return
            }
        mainHandler.post {
            safely(TAG) {
                if (token != generation) {
                    if (!preparedBitmap.isRecycled) preparedBitmap.recycle()
                    return@safely
                }
                runCatching {
                    onFrame(
                        preparedBitmap,
                        frame.scaleX,
                        frame.scaleY,
                        frame.cropX,
                        frame.cropY,
                    )
                }.onSuccess {
                    if (!paused && token == generation) {
                        if (!hasFrame) log { "$TAG screenshot capture ready path=${access.path}" }
                        hasFrame = true
                    }
                }.onFailure { error ->
                    logError("$TAG frame delivery failed: ${error.brief()}")
                    if (!preparedBitmap.isRecycled) preparedBitmap.recycle()
                    if (token == generation) stop()
                }
            }
        }
        val elapsed = SystemClock.uptimeMillis() - startedAt
        scheduleCapture(token, (captureIntervalMs - elapsed).coerceAtLeast(0L))
    }

    private val captureIntervalMs: Long
        get() = (1000L / captureFps.coerceAtLeast(1)).coerceAtLeast(1L)

    private data class CapturedFrame(
        val bitmap: Bitmap,
        val scaleX: Float,
        val scaleY: Float,
        val cropX: Float,
        val cropY: Float,
    )

    private data class ViewSnapshot(
        val canCapture: Boolean,
        val displayId: Int,
        val excludeLayers: Any?,
    ) {
        companion object {
            val EMPTY = ViewSnapshot(false, 0, null)
        }
    }

    private class CaptureAccess(
        val path: String,
        private val captureFrame: () -> CapturedFrame?,
    ) {
        fun capture(): CapturedFrame? = captureFrame()

        companion object {
            fun create(
                displayId: Int,
                captureScale: Float,
                getCaptureRegion: () -> Rect?,
                getExcludeLayers: () -> Any?,
            ): CaptureAccess {
                var lastError: Throwable? = null
                for (className in CAPTURE_CLASS_NAMES) {
                    val access = runCatching {
                        val screenCaptureClass = Class.forName(className)
                        createWindowManagerAccess(
                            displayId,
                            screenCaptureClass,
                            captureScale,
                            getCaptureRegion,
                            getExcludeLayers,
                        )
                    }.onFailure { error ->
                        lastError = error
                    }.getOrNull()
                    if (access != null) return access
                }
                throw lastError ?: error("no compatible screen capture API")
            }

            private fun createWindowManagerAccess(
                displayId: Int,
                screenCaptureClass: Class<*>,
                captureScale: Float,
                getCaptureRegion: () -> Rect?,
                getExcludeLayers: () -> Any?,
            ): CaptureAccess {
                val captureClassName = screenCaptureClass.name
                val builderClass = Class.forName(
                    "$captureClassName\$CaptureArgs\$Builder",
                )
                val constructor = builderClass.declaredConstructors.firstOrNull {
                    it.parameterCount == 0
                }?.apply { isAccessible = true } ?: error("CaptureArgs.Builder unavailable")
                val captureArgsClass = Class.forName("$captureClassName\$CaptureArgs")
                val buildMethod = findMethod(builderClass, "build")
                    ?: error("CaptureArgs unavailable")
                val windowManagerGlobal = Class.forName("android.view.WindowManagerGlobal")
                val service = findMethod(windowManagerGlobal, "getWindowManagerService")
                    ?.invoke(null) ?: error("IWindowManager unavailable")
                val createListener = findMethod(screenCaptureClass, "createSyncCaptureListener")
                    ?: error("sync capture listener unavailable")
                val captureMethod = service.javaClass.methods.firstOrNull { method ->
                        method.name == "captureDisplay" &&
                            method.parameterCount == 3 &&
                            method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                            method.parameterTypes[1].isAssignableFrom(captureArgsClass)
                    }?.apply { isAccessible = true } ?: service.javaClass.declaredMethods.firstOrNull { method ->
                        method.name == "captureDisplay" &&
                            method.parameterCount == 3 &&
                            method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                            method.parameterTypes[1].isAssignableFrom(captureArgsClass)
                    }?.apply { isAccessible = true } ?: error("IWindowManager.captureDisplay unavailable")
                val builderAccess = resolveBuilderAccess(builderClass)
                var cachedGetBuffer: Method? = null
                var cachedAsBitmap: Method? = null
                return CaptureAccess(
                    path = "iwm-local:${screenCaptureClass.simpleName}",
                    captureFrame = {
                        val region = getCaptureRegion()
                            ?: return@CaptureAccess null
                        val excludeLayers = getExcludeLayers()
                        val builder = constructor.newInstance()
                        configureCaptureBuilder(
                            builderAccess,
                            builder,
                            excludeLayers,
                            region,
                            captureScale,
                        )
                        val args = buildMethod.invoke(builder)
                            ?: error("CaptureArgs unavailable")
                        val listener = createListener.invoke(null)
                            ?: error("sync capture listener creation failed")
                        captureMethod.invoke(service, displayId, args, listener)
                        val getBuffer = cachedGetBuffer
                            ?: findMethod(listener.javaClass, "getBuffer")?.also { cachedGetBuffer = it }
                        val buffer = getBuffer?.invoke(listener)
                            ?: error("sync capture returned no buffer")
                        val asBitmap = cachedAsBitmap
                            ?: findMethod(buffer.javaClass, "asBitmap")?.also { cachedAsBitmap = it }
                        val bitmap = asBitmap?.invoke(buffer) as? Bitmap
                            ?: return@CaptureAccess null
                        CapturedFrame(
                            bitmap = bitmap,
                            scaleX = bitmap.width.toFloat() / region.width(),
                            scaleY = bitmap.height.toFloat() / region.height(),
                            cropX = region.left.toFloat(),
                            cropY = region.top.toFloat(),
                        )
                    },
                )
            }

            private class BuilderAccess(
                val setSourceCrop: Method,
                val setSize: Method?,
                val oneScale: Method?,
                val twoScale: Method?,
                val setCaptureMode: Method?,
                val setMiCaptureMode: Method?,
                val setLayerNames: Method?,
                val setExcludeLayers: Method?,
            )

            private fun resolveBuilderAccess(builderClass: Class<*>): BuilderAccess {
                val setSourceCrop = findMethod(builderClass, "setSourceCrop", Rect::class.java)
                    ?: error("local capture crop unsupported")
                val setSize = findMethod(
                    builderClass,
                    "setSize",
                    Int::class.javaPrimitiveType!!,
                    Int::class.javaPrimitiveType!!,
                )
                val oneScale = if (setSize == null) {
                    findMethod(builderClass, "setFrameScale", Float::class.javaPrimitiveType!!)
                } else null
                val twoScale = if (setSize == null && oneScale == null) {
                    findMethod(
                        builderClass,
                        "setFrameScale",
                        Float::class.javaPrimitiveType!!,
                        Float::class.javaPrimitiveType!!,
                    )
                } else null
                if (setSize == null && oneScale == null && twoScale == null) {
                    error("capture scale unsupported")
                }
                val setCaptureMode = findMethod(
                    builderClass,
                    "setCaptureMode",
                    Int::class.javaPrimitiveType!!,
                )
                val setMiCaptureMode = if (builderClass.name.startsWith("android.window.ScreenCaptureInternal\$")) {
                    findMethod(builderClass, "setMiCaptureMode", Int::class.javaPrimitiveType!!)
                } else null
                val setLayerNames = findMethod(
                    builderClass,
                    "setExcludeOrIncludeLayerNames",
                    Array<String>::class.java,
                )
                val setExcludeLayers = builderClass.methods.firstOrNull {
                    it.name == "setExcludeLayers" && it.parameterCount == 1
                } ?: builderClass.declaredMethods.firstOrNull {
                    it.name == "setExcludeLayers" && it.parameterCount == 1
                }?.apply { isAccessible = true }
                return BuilderAccess(
                    setSourceCrop = setSourceCrop,
                    setSize = setSize,
                    oneScale = oneScale,
                    twoScale = twoScale,
                    setCaptureMode = setCaptureMode,
                    setMiCaptureMode = setMiCaptureMode,
                    setLayerNames = setLayerNames,
                    setExcludeLayers = setExcludeLayers,
                )
            }

            fun currentExcludeLayers(view: View): Any? {
                val surfaceClass = runCatching {
                    Class.forName("android.view.SurfaceControl")
                }.getOrNull() ?: return null
                val rootView = view.rootView ?: view
                val viewRoot = findMethod(rootView.javaClass, "getViewRootImpl")
                    ?.invoke(rootView) ?: return null
                val surface = findMethod(viewRoot.javaClass, "getSurfaceControl")
                    ?.invoke(viewRoot) ?: return null
                if (!surfaceClass.isInstance(surface)) return null
                val isValid = findMethod(surfaceClass, "isValid")?.invoke(surface) as? Boolean
                if (isValid == false) return null
                return java.lang.reflect.Array.newInstance(surfaceClass, 1).also {
                    java.lang.reflect.Array.set(it, 0, surface)
                }
            }

            private fun configureCaptureBuilder(
                access: BuilderAccess,
                builder: Any,
                excludeArray: Any?,
                region: Rect,
                captureScale: Float,
            ) {
                access.setSourceCrop.invoke(builder, region)
                when {
                    access.setSize != null -> access.setSize.invoke(
                        builder,
                        (region.width() * captureScale).toInt().coerceAtLeast(1),
                        (region.height() * captureScale).toInt().coerceAtLeast(1),
                    )
                    access.oneScale != null -> access.oneScale.invoke(builder, captureScale)
                    access.twoScale != null -> access.twoScale.invoke(builder, captureScale, captureScale)
                }
                access.setCaptureMode?.invoke(builder, 1)
                access.setMiCaptureMode?.invoke(builder, 1)
                access.setLayerNames?.invoke(builder, EXCLUDED_LAYER_NAMES)
                if (excludeArray != null && access.setExcludeLayers != null) {
                    access.setExcludeLayers.invoke(builder, excludeArray)
                } else if (access.setLayerNames == null) {
                    error("no supported island exclusion mechanism")
                }
            }

            private val EXCLUDED_LAYER_NAMES = arrayOf(
                "StatusBar#",
                "StatusBar1#",
                "NavigationBar0#",
                "DynamicIslandWindow#",
                "VolumePanelDialogController#",
                "ShellDropTarget#",
                "MiuiShellDropTarget#",
                "NotificationModalWindowManager#",
                "SecondaryHomeHandle0#",
            )

            // Android 17 moved the legacy region/scale/layer-exclusion capture API from
            // ScreenCapture to ScreenCaptureInternal. Prefer it when present, while retaining
            // the Android 16 ScreenCapture path for HyperOS 3.
            private val CAPTURE_CLASS_NAMES = arrayOf(
                "android.window.ScreenCaptureInternal",
                "android.window.ScreenCapture",
            )

            private fun findMethod(clazz: Class<*>, name: String, vararg types: Class<*>): java.lang.reflect.Method? {
                runCatching {
                    return clazz.getMethod(name, *types).apply { isAccessible = true }
                }
                var current: Class<*>? = clazz
                while (current != null) {
                    runCatching {
                        return current.getDeclaredMethod(name, *types).apply { isAccessible = true }
                    }
                    current = current.superclass
                }
                return null
            }
        }
    }
}

/** Serializes all true-refraction work on one process-wide capture thread. */
private object GlassCaptureManager {
    private val thread = HandlerThread("HyperIslandTrueRefraction").apply { start() }
    private val handler = SafeHandler("HyperIsland[TrueRefraction]", thread.looper)

    fun acquire(): Handler = handler
}
