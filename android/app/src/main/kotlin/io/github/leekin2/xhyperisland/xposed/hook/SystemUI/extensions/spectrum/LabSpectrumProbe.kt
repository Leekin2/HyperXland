package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely

/**
 * Laboratory only. HyperOS's island does not exist on the rooted emulator, so this puts the real bar view in a small
 * System UI window and reads the bars it draws; the sound, the capture and the screen and volume events are all real.
 * Release builds strip it, because every entry point is behind [BuildConfig.LAB].
 */
internal object LabSpectrumProbe : BroadcastReceiver() {
    private const val TAG = "HyperIsland[LabSpectrum]"
    private const val LOG = "XhiLabMuzik"
    private const val ACTION = "io.github.leekin2.xhyperisland.LAB_MUZIK"
    private const val KEY = "lab|muzik"
    private const val WINDOW_TYPE = 2017
    private const val SAMPLE_MS = 40L
    private const val OPAQUE = 128
    private const val MOVED = 2

    private val main = SafeHandler(TAG)
    private var host: FrameLayout? = null
    private var wave: View? = null
    private var bars: SpectrumView? = null
    private var windowFrames = 0
    private val frameCounter = ViewTreeObserver.OnDrawListener { safely(TAG) { windowFrames++ } }

    fun start() {
        if (BuildConfig.LAB) AppStart.onReady(TAG, ::register)
    }

    private fun register(app: Application) {
        app.registerReceiver(this, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
    }

    override fun onReceive(context: Context, intent: Intent) {
        safely(TAG) {
            if (!BuildConfig.LAB) return@safely
            val pkg = intent.getStringExtra("paket") ?: "io.github.leekin2.denememesajci"
            when (intent.getStringExtra("komut")) {
                "ac" -> {
                    open(context.applicationContext ?: context)
                    media(context, pkg, true)
                }
                "caliyor" -> media(context, pkg, true)
                "durdu" -> media(context, pkg, false)
                "kapat" -> close()
                "oku" -> {
                    sample(goAsync(), intent.getIntExtra("sure", 1_000).coerceIn(100, 8_000))
                    return@safely
                }
            }
            if (isOrderedBroadcast) resultData = state()
        }
    }

    private fun open(context: Context) {
        if (host != null) return
        MusicSpectrum.reporter = SpectrumCapture.Reporter { message, failure ->
            Log.i(LOG, if (failure == null) message else "$message: ${failure.javaClass.simpleName}")
        }
        val density = context.resources.displayMetrics.density
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        val original = View(context).apply { setBackgroundColor(Color.DKGRAY) }
        val width = (60 * density).toInt()
        val height = (30 * density).toInt()
        root.addView(original, FrameLayout.LayoutParams(width, height))
        val view = SpectrumView(context) { SpectrumView.CoverColors(0xFFFF8A00.toInt(), 0xFF8E24AA.toInt()) }
        root.addView(view, FrameLayout.LayoutParams(width, height))
        root.viewTreeObserver.addOnDrawListener(frameCounter)
        val params = WindowManager.LayoutParams(
            width, height, WINDOW_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = (120 * density).toInt()
            title = "XhiLabMuzik"
        }
        context.getSystemService(WindowManager::class.java).addView(root, params)
        host = root
        wave = original
        bars = view
    }

    private fun close() {
        val root = host ?: return
        host = null
        wave = null
        bars = null
        root.context.getSystemService(WindowManager::class.java).removeViewImmediate(root)
        MusicSpectrum.removed(KEY)
    }

    /** The same two calls the real hooks make: the player's state first, then the island's icon is bound again. */
    private fun media(context: Context, pkg: String, playing: Boolean) {
        MusicSpectrum.media(context, KEY, pkg, 0, playing, "", null)
        val original = wave ?: return
        bars?.bind(original, playing, false)
    }

    private fun state(): String {
        val shown = when (wave?.visibility) {
            null -> "yok"
            View.VISIBLE -> "gorunur"
            else -> "gizli"
        }
        return "yol=${MusicSpectrum.audioRoute()} orijinal=$shown cubuk=${heights().joinToString(",").ifEmpty { "-" }}"
    }

    /** Height of every drawn bar as a percentage of the view, read from its own pixels. */
    private fun heights(): List<Int> {
        val view = bars?.takeIf { it.width > 0 && it.height > 0 } ?: return emptyList()
        val shot = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(shot))
        fun opaque(x: Int, y: Int) = Color.alpha(shot.getPixel(x, y)) >= OPAQUE
        val result = mutableListOf<Int>()
        var from = -1
        for (x in 0..shot.width) {
            val inside = x < shot.width && opaque(x, shot.height / 2)
            if (inside && from < 0) from = x
            if (!inside && from >= 0) {
                val column = (from + x - 1) / 2
                result += (0 until shot.height).count { opaque(column, it) } * 100 / shot.height
                from = -1
            }
        }
        shot.recycle()
        return result
    }

    private fun sample(reply: PendingResult, durationMs: Int) {
        val samples = mutableListOf<List<Int>>()
        val originals = mutableListOf<Boolean>()
        val framesBefore = windowFrames
        val until = SystemClock.uptimeMillis() + durationMs
        val step = object : Runnable {
            override fun run() {
                safely(TAG) {
                    samples += heights()
                    originals += wave?.visibility == View.VISIBLE
                    if (SystemClock.uptimeMillis() < until) {
                        main.postDelayed(this, SAMPLE_MS)
                    } else {
                        reply.resultData = summary(samples, originals, windowFrames - framesBefore)
                        reply.finish()
                    }
                }
            }
        }
        main.post(step)
    }

    private fun summary(samples: List<List<Int>>, originals: List<Boolean>, frames: Int): String {
        val drawn = samples.filter { it.isNotEmpty() }
        val count = drawn.minOfOrNull { it.size } ?: 0
        fun each(pick: (List<Int>) -> Int) = (0 until count).joinToString(",") { bar -> pick(drawn.map { it[bar] }).toString() }.ifEmpty { "-" }
        val moved = samples.zipWithNext().count { (a, b) -> a.size != b.size || a.indices.any { kotlin.math.abs(a[it] - b[it]) >= MOVED } }
        return "yol=${MusicSpectrum.audioRoute()} ornek=${samples.size} cizili=${drawn.size} orijinal=${originals.count { it }} " +
            "hareket=$moved kare=$frames en_az=${each { it.min() }} en_cok=${each { it.max() }} ort=${each { it.average().toInt() }}"
    }
}
