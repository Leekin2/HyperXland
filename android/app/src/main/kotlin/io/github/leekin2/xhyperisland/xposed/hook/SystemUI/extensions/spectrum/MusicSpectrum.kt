// Partly based on XNotify (XApps) by Leekin2
package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.session.MediaSession
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.MusicIslandSpectrumHook
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely
import java.util.Collections
import java.util.WeakHashMap

/** One capture for the real island and its transition copies. View and screen state are owned by the main looper. */
internal object MusicSpectrum {
    private const val TAG = "HyperIsland[MusicSpectrum]"
    private const val MAX_CLIENTS = 32
    private val main = SafeHandler(TAG)
    private val views = Collections.newSetFromMap(WeakHashMap<SpectrumView, Boolean>())
    private val silence = FloatArray(SpectrumDsp.BARS)
    private val reported = mutableSetOf<String>()
    private val updateDemand = Runnable { safely(TAG) { demand() } }

    @Volatile private var engine: SpectrumCapture? = null
    private var hostContext: Context? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var mediaKey: String? = null
    private var mediaPackage: String? = null
    private var mediaUser = -1
    private var sourcePlaying: Boolean? = null
    private var local = true
    private var clientCount = 0
    private var levels = silence
    private var lastFrame = 0L
    private var silenced = false
    private var nativeFallback = false
    var wired = false
        private set

    var reporter: SpectrumCapture.Reporter = SpectrumCapture.Reporter { _, _ -> }

    private val screenGate = ScreenGate(
        registerReceiver = ::registerScreenReceiver,
        unregisterReceiver = ::unregisterScreenReceiver,
        onInteractiveChanged = ::onScreenInteractiveChanged,
    )

    /** Single-token capture status for status report: "session", "mix", or "none:<reason>". */
    fun audioRoute(): String =
        if (!ConfigManager.getBoolean(MusicIslandSpectrumHook.PREF_ENABLED, false)) SpectrumPolicy.ROUTE_NONE_OFF
        else engine?.audioRoute() ?: "none:${SpectrumPolicy.REASON_IDLE}"

    fun reportOnce(key: String, failure: Throwable) {
        if (reported.add(key)) reporter.report(key, failure)
    }

    /** Returns false when a paused update from another player was ignored. */
    fun media(
        context: Context,
        key: String?,
        packageName: String,
        user: Int,
        playing: Boolean?,
        route: String,
        token: MediaSession.Token?,
    ): Boolean {
        if (SpectrumPolicy.shouldIgnorePausedMediaUpdate(mediaKey, sourcePlaying, key, playing)) {
            return false
        }
        val host = SpectrumPolicy.resolveHostContext(context) ?: context
        hostContext = host
        val resolved = MediaRoute.resolve(host, route, token)
        wired = resolved == "wired"
        local = MediaRoute.isLocal(resolved)
        sourcePlaying = playing
        mediaKey = key
        if (mediaPackage != packageName || mediaUser != user) {
            mediaPackage = packageName
            mediaUser = user
            engine?.media(packageName, user)
        }
        views.toList().forEach { it.refreshPlayback() }
        scheduleDemand()
        return true
    }

    fun removed(key: String) {
        if (key != mediaKey) return
        mediaKey = null
        sourcePlaying = false
        views.toList().forEach { it.refreshPlayback() }
        scheduleDemand()
    }

    /** Main thread only: turns off capture, unregisters screen and audio listeners, and restores original views. */
    fun disable() {
        main.removeCallbacks(updateDemand)
        val attached = views.toList()
        views.clear()
        attached.forEach { it.dispose(resumeOriginal = true) }
        screenGate.onDisable()
        clientCount = 0
        levels = silence
        lastFrame = 0L
        silenced = false
        nativeFallback = false
        engine?.demand(false, 0)
    }

    /** Main thread only: immediately repaints bars when async album-art colors arrive. */
    fun notifyPaletteChanged() {
        views.toList().forEach { it.onPaletteUpdated() }
    }

    fun isPlaying(wave: Boolean, wiredIcon: Boolean): Boolean =
        local && if (wiredIcon) wired && sourcePlaying == true else wave && sourcePlaying != false

    fun attach(view: SpectrumView) {
        if (views.size >= MAX_CLIENTS) return
        val host = SpectrumPolicy.resolveHostContext(view.context) ?: view.context
        if (hostContext == null) hostContext = host
        val added = views.add(view)
        if (added) {
            screenGate.onAttach { readInteractive(host) }
        }
        view.onScreenInteractive(screenGate.isInteractive)
        scheduleDemand()
    }

    fun detach(view: SpectrumView) {
        if (views.remove(view)) {
            screenGate.onDetach()
        }
        scheduleDemand()
    }

    fun scheduleDemand() {
        main.removeCallbacks(updateDemand)
        main.post(updateDemand)
    }

    fun seed(view: SpectrumView) {
        view.silenced(silenced)
        view.setNativeFallback(nativeFallback)
        if (!nativeFallback && !silenced && lastFrame > 0 && SystemClock.uptimeMillis() - lastFrame < 350) {
            view.frame(levels)
        }
    }

    private fun readInteractive(context: Context?): Boolean =
        runCatching { context?.getSystemService(PowerManager::class.java)?.isInteractive != false }
            .getOrDefault(true)

    private fun registerScreenReceiver() {
        val ctx = hostContext ?: return
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                safely(TAG) {
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_OFF -> main.post { safely(TAG) { screenGate.onScreenChanged(false) } }
                        Intent.ACTION_SCREEN_ON -> main.post { safely(TAG) { screenGate.onScreenChanged(true) } }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                ctx.registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        }.onFailure { reportOnce("screen_receiver_register", it) }
    }

    private fun unregisterScreenReceiver() {
        val receiver = screenReceiver ?: return
        screenReceiver = null
        val ctx = hostContext ?: return
        runCatching { ctx.unregisterReceiver(receiver) }
    }

    private fun onScreenInteractiveChanged(interactive: Boolean) {
        views.toList().forEach { it.onScreenInteractive(interactive) }
        scheduleDemand()
    }

    private fun demand() {
        val visible = if (screenGate.isInteractive) views.filter { it.wantsAudio } else emptyList()
        if (visible.size == clientCount) return
        clientCount = visible.size
        if (visible.isNotEmpty() && engine == null) {
            val host = hostContext ?: SpectrumPolicy.resolveHostContext(visible.first().context) ?: visible.first().context
            hostContext = host
            engine = SpectrumCapture.create(reporter, main, object : SpectrumCapture.Sink {
                override fun frame(data: FloatArray, time: Long, healthy: Boolean) {
                    if (!healthy || clientCount == 0 || silenced || nativeFallback) return
                    lastFrame = time
                    levels = data
                    views.toList().forEach { if (it.wantsAudio) it.frame(data) }
                }

                override fun silenced(value: Boolean) {
                    silenced = value
                    if (value) lastFrame = 0L
                    views.toList().forEach { if (it.wantsAudio) it.silenced(value) }
                }

                override fun fallback(value: Boolean) {
                    nativeFallback = value
                    if (value) lastFrame = 0L
                    views.toList().forEach { it.setNativeFallback(value) }
                }
            }).also { capture ->
                capture.audio(host)
                mediaPackage?.let { capture.media(it, mediaUser) }
            }
        }
        if (clientCount == 0) {
            levels = silence
            lastFrame = 0L
            nativeFallback = false
        }
        engine?.demand(clientCount > 0, clientCount)
    }
}
