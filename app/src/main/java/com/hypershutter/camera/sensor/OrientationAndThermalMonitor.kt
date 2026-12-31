package com.hypershutter.camera.sensor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.view.OrientationEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

data class DeviceSensorSnapshot(
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val deviceOrientationDegrees: Int = 0, // 0, 90, 180, 270
    val batteryTempC: Float = 0f,
    val batteryPercent: Int = 100
)

/**
 * Streams tripod spirit-level pitch/roll, quantized device orientation (for accurate EXIF/image rotation),
 * and live battery thermal telemetry (critical during 5m–30m continuous long exposures).
 */
class OrientationAndThermalMonitor(private val context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _snapshot = MutableStateFlow(DeviceSensorSnapshot())
    val snapshot: StateFlow<DeviceSensorSnapshot> = _snapshot.asStateFlow()

    private var smoothPitch = 0f
    private var smoothRoll = 0f
    private var batteryReceiverRegistered = false

    private val orientationListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return
            val snapped = when {
                orientation >= 315 || orientation < 45 -> 0
                orientation in 45..134 -> 90
                orientation in 135..224 -> 180
                else -> 270
            }
            if (_snapshot.value.deviceOrientationDegrees != snapped) {
                _snapshot.value = _snapshot.value.copy(deviceOrientationDegrees = snapped)
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100) / scale else _snapshot.value.batteryPercent
            _snapshot.value = _snapshot.value.copy(
                batteryTempC = tempTenths / 10f,
                batteryPercent = pct
            )
        }
    }

    fun start() {
        gravitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        if (orientationListener.canDetectOrientation()) {
            orientationListener.enable()
        }
        if (!batteryReceiverRegistered) {
            val sticky = context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryReceiver.onReceive(context, sticky)
            batteryReceiverRegistered = true
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        orientationListener.disable()
        if (batteryReceiverRegistered) {
            try {
                context.unregisterReceiver(batteryReceiver)
            } catch (_: Exception) {
            }
            batteryReceiverRegistered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        val norm = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(0.001f)
        val gx = ax / norm
        val gy = ay / norm
        val gz = az / norm

        // Roll: tilt left/right when holding phone upright in portrait
        val rollRad = atan2(gx.toDouble(), gy.toDouble())
        val rollDeg = Math.toDegrees(rollRad).toFloat()
        // Pitch: forward/backward tilt relative to horizon
        val pitchRad = asin((-gz).coerceIn(-1f, 1f).toDouble())
        val pitchDeg = Math.toDegrees(pitchRad).toFloat()

        // Smooth low-pass filter so spirit level glides effortlessly
        val alpha = 0.18f
        smoothRoll += alpha * (rollDeg - smoothRoll)
        smoothPitch += alpha * (pitchDeg - smoothPitch)

        _snapshot.value = _snapshot.value.copy(
            pitchDegrees = smoothPitch,
            rollDegrees = smoothRoll
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
