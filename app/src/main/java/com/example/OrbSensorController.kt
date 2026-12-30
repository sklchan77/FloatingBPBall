package com.example.floatingbpball

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Low-power sensor hub for live 3D specular lighting, liquid battery horizon tilt,
 * and on-demand nautical magnetic compass heading.
 */
class OrbSensorController(
    context: Context,
    private val onSignificantTilt: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val gravitySensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val rotationVectorSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val accelSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val magnetSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private var started = false
    private var compassActive = false

    @Volatile var tiltX: Float = 0f
        private set
    @Volatile var tiltY: Float = 0f
        private set
    @Volatile var liquidTiltRad: Float = 0f
        private set
    @Volatile private var pendingSlosh: Float = 0f

    @Volatile var azimuthDeg: Float = 0f
        private set
    @Volatile var hasCompassSensor: Boolean =
        (rotationVectorSensor != null || (accelSensor != null && magnetSensor != null))
        private set

    private var lastNotifiedTiltX = 0f
    private var lastNotifiedTiltY = 0f
    private var prevGx = 0f
    private var prevGy = 9.81f
    private var hasAzimuthInit = false

    private val rotMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val accelVals = FloatArray(3)
    private val magVals = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false

    fun start() {
        if (started) return
        started = true
        gravitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        if (compassActive) {
            registerCompassSensors()
        }
    }

    fun stop() {
        if (!started) return
        started = false
        sensorManager.unregisterListener(this)
    }

    fun setCompassActive(active: Boolean) {
        if (compassActive == active) return
        compassActive = active
        if (!started) return
        sensorManager.unregisterListener(this)
        gravitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        if (compassActive) {
            hasAzimuthInit = false
            registerCompassSensors()
        }
    }

    fun consumeSloshImpulse(): Float {
        val v = pendingSlosh
        pendingSlosh = 0f
        return v
    }

    private fun registerCompassSensors() {
        if (rotationVectorSensor != null) {
            sensorManager.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
        } else if (accelSensor != null && magnetSensor != null) {
            sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
            sensorManager.registerListener(this, magnetSensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]

                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    accelVals[0] = gx
                    accelVals[1] = gy
                    accelVals[2] = gz
                    hasAccel = true
                    if (compassActive && rotationVectorSensor == null && hasMag) {
                        updateCompassFromAccelMag()
                    }
                }

                if (event.sensor.type == gravitySensor?.type) {
                    val norm = hypot(gx, gy)
                    val targetTiltX = (-gx / 9.81f).coerceIn(-1f, 1f)
                    val targetTiltY = ((gy - 5.2f) / 9.81f).coerceIn(-1f, 1f)

                    tiltX += (targetTiltX - tiltX) * 0.18f
                    tiltY += (targetTiltY - tiltY) * 0.18f

                    val targetLiquid = if (norm > 1.4f) {
                        atan2(gx, gy)
                    } else {
                        0f
                    }
                    var dAng = targetLiquid - liquidTiltRad
                    while (dAng > Math.PI) dAng -= (2.0 * Math.PI).toFloat()
                    while (dAng < -Math.PI) dAng += (2.0 * Math.PI).toFloat()
                    liquidTiltRad += dAng * 0.22f

                    val deltaG = hypot(gx - prevGx, gy - prevGy)
                    if (deltaG > 0.35f) {
                        pendingSlosh = (pendingSlosh + deltaG * 0.18f).coerceAtMost(1.8f)
                    }
                    prevGx = gx
                    prevGy = gy

                    if (abs(tiltX - lastNotifiedTiltX) > 0.025f || abs(tiltY - lastNotifiedTiltY) > 0.025f) {
                        lastNotifiedTiltX = tiltX
                        lastNotifiedTiltY = tiltY
                        onSignificantTilt()
                    }
                }
            }

            Sensor.TYPE_ROTATION_VECTOR -> {
                if (!compassActive) return
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientationAngles)
                val deg = ((Math.toDegrees(orientationAngles[0].toDouble()).toFloat()) + 360f) % 360f
                smoothAzimuth(deg)
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                if (!compassActive || rotationVectorSensor != null) return
                magVals[0] = event.values[0]
                magVals[1] = event.values[1]
                magVals[2] = event.values[2]
                hasMag = true
                if (hasAccel) {
                    updateCompassFromAccelMag()
                }
            }
        }
    }

    private fun updateCompassFromAccelMag() {
        if (SensorManager.getRotationMatrix(rotMatrix, null, accelVals, magVals)) {
            SensorManager.getOrientation(rotMatrix, orientationAngles)
            val deg = ((Math.toDegrees(orientationAngles[0].toDouble()).toFloat()) + 360f) % 360f
            smoothAzimuth(deg)
        }
    }

    private fun smoothAzimuth(targetDeg: Float) {
        if (!hasAzimuthInit) {
            azimuthDeg = targetDeg
            hasAzimuthInit = true
            return
        }
        var diff = targetDeg - azimuthDeg
        while (diff > 180f) diff -= 360f
        while (diff < -180f) diff += 360f
        azimuthDeg = (azimuthDeg + diff * 0.16f + 360f) % 360f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }
}
