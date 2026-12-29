package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.LiqudGlass

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import io.github.leekin2.xhyperisland.xposed.logWarn
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import java.util.Collections
import java.util.WeakHashMap

/** Shares one pose sensor listener between all currently visible glass drawables while the screen is on. */
internal object LiquidGlassTiltController : SensorEventListener {
    private const val TAG = "HyperIsland[LiquidGlassTilt]"
    private const val FILTER_ALPHA = 0.16f
    private const val DIAGNOSTIC_INTERVAL_MS = 2_000L

    private val targets = Collections.newSetFromMap(
        WeakHashMap<LiquidGlassDrawable, Boolean>(),
    )
    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var activeSensor: Sensor? = null
    private var screenReceiverRegistered = false
    @Volatile private var screenInteractive = true
    private var filteredTiltX = 0f
    private var filteredTiltY = 0f
    private val rotationMatrix = FloatArray(9)
    private val mainHandler = SafeHandler(TAG)
    private var receivedFirstEvent = false
    private var lastDiagnosticAt = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            safely(TAG) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenInteractive = false
                        synchronized(targets) { stopSensorLocked() }
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        screenInteractive = true
                        synchronized(targets) {
                            if (targets.isNotEmpty()) {
                                val ctx = appContext ?: context.applicationContext ?: context
                                startSensorLocked(ctx)
                            }
                        }
                    }
                }
            }
        }
    }

    fun attach(context: Context, drawable: LiquidGlassDrawable) {
        synchronized(targets) {
            val sensorContext = context.applicationContext ?: context
            appContext = sensorContext
            ensureScreenReceiverLocked(sensorContext)
            targets.add(drawable)
            if (!screenInteractive || activeSensor != null) return
            startSensorLocked(sensorContext)
        }
    }

    fun detach(drawable: LiquidGlassDrawable) {
        synchronized(targets) {
            targets.remove(drawable)
            if (targets.isNotEmpty()) return
            stopSensorLocked()
        }
    }

    private fun ensureScreenReceiverLocked(context: Context) {
        if (screenReceiverRegistered) return
        screenInteractive = runCatching {
            context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        }.getOrDefault(true)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(screenReceiver, filter)
            }
            screenReceiverRegistered = true
        }.onFailure { error ->
            logWarn("$TAG screen receiver registration failed: ${error.brief()}")
        }
    }

    private fun startSensorLocked(sensorContext: Context) {
        if (activeSensor != null || !screenInteractive) return
        // A SystemUI plugin Context can have no applicationContext. Sensor setup
        // must never be allowed to abort creation of the blur drawable.
        val manager = runCatching {
            sensorContext.getSystemService(SensorManager::class.java)
        }.onFailure { error ->
            logWarn("$TAG SensorManager unavailable: ${error.brief()}")
        }.getOrNull() ?: run {
            logWarn("$TAG SensorManager is null")
            return
        }
        val sensor = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: run {
                logWarn("$TAG no rotation-vector or gravity sensor")
                return
            }
        val registered = runCatching {
            manager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_GAME,
                mainHandler,
            )
        }.onFailure { error ->
            logWarn("$TAG registration threw: ${error.brief()}")
        }.getOrDefault(false)
        if (registered) {
            sensorManager = manager
            activeSensor = sensor
            receivedFirstEvent = false
        } else {
            logWarn("$TAG registration returned false for type=${sensor.type} name=${sensor.name}")
        }
    }

    private fun stopSensorLocked() {
        runCatching { sensorManager?.unregisterListener(this) }
        sensorManager = null
        activeSensor = null
        filteredTiltX = 0f
        filteredTiltY = 0f
        receivedFirstEvent = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        safely(TAG) {
            val snapshot = synchronized(targets) {
                if (targets.isEmpty() || !screenInteractive) {
                    stopSensorLocked()
                    return@safely
                }
                targets.toList()
            }
            if (snapshot.isEmpty()) return@safely

            val rawX: Float
            val rawY: Float
            when (event.sensor.type) {
                Sensor.TYPE_GAME_ROTATION_VECTOR,
                Sensor.TYPE_ROTATION_VECTOR -> {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    rawX = rotationMatrix[6]
                    rawY = rotationMatrix[7]
                }
                Sensor.TYPE_GRAVITY -> {
                    val scale = SensorManager.GRAVITY_EARTH.coerceAtLeast(0.0001f)
                    rawX = event.values[0] / scale
                    rawY = event.values[1] / scale
                }
                else -> return@safely
            }

            filteredTiltX += (rawX.coerceIn(-1f, 1f) - filteredTiltX) * FILTER_ALPHA
            filteredTiltY += (rawY.coerceIn(-1f, 1f) - filteredTiltY) * FILTER_ALPHA
            snapshot.forEach { it.applyTilt(filteredTiltX, filteredTiltY) }

            val now = SystemClock.uptimeMillis()
            if (!receivedFirstEvent || now - lastDiagnosticAt >= DIAGNOSTIC_INTERVAL_MS) {
                receivedFirstEvent = true
                lastDiagnosticAt = now
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
