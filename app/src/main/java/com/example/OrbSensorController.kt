package com.example.floatingbpball

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Low-power mode-aware sensor hub.
 * Keeps only the gentle gravity/tilt sensor active globally for 3D specular sheen;
 * magnetometer, accelerometer shake, light, and barometer turn ON strictly in their modes.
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

    private val lightSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

    private val pressureSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)

    private var started = false
    private var activeMode: OrbMode = OrbMode.GLOBE

    // Normalized tilt in [-1, 1] for 3D specular highlights
    @Volatile var tiltX: Float = 0f
        private set
    @Volatile var tiltY: Float = 0f
        private set

    // Raw gravity vector (m/s^2) for Bubble Level, Hourglass flip, and Marble physics
    @Volatile var rawGx: Float = 0f
        private set
    @Volatile var rawGy: Float = 9.81f
        private set
    @Volatile var rawGz: Float = 0f
        private set

    @Volatile var liquidTiltRad: Float = 0f
        private set
    @Volatile private var pendingSlosh: Float = 0f
    @Volatile private var pendingShake: Boolean = false
    private var lastShakeMs: Long = 0L

    // Magnetic compass azimuth [0, 360)
    @Volatile var azimuthDeg: Float = 0f
        private set
    val hasCompassSensor: Boolean =
        (rotationVectorSensor != null || (accelSensor != null && magnetSensor != null))

    // Ambient magnetic field magnitude in microteslas (uT)
    @Volatile var magneticUt: Float = 45f
        private set
    val hasMagnetSensor: Boolean = (magnetSensor != null)

    // Ambient light in lux
    @Volatile var ambientLux: Float = 120f
        private set
    val hasLightSensor: Boolean = (lightSensor != null)

    // Barometric pressure in hPa
    @Volatile var pressureHpa: Float = 1013.25f
        private set
    @Volatile var hasPressureReading: Boolean = false
        private set
    val hasPressureSensor: Boolean = (pressureSensor != null)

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
        registerActiveSensors()
    }

    fun stop() {
        if (!started) return
        started = false
        sensorManager.unregisterListener(this)
    }

    fun configureForMode(mode: OrbMode) {
        if (activeMode == mode && started) return
        activeMode = mode
        if (!started) return
        sensorManager.unregisterListener(this)
        if (mode == OrbMode.COMPASS) hasAzimuthInit = false
        if (mode == OrbMode.BAROMETER) hasPressureReading = false
        registerActiveSensors()
    }

    fun consumeSloshImpulse(): Float {
        val v = pendingSlosh
        pendingSlosh = 0f
        return v
    }

    fun consumeShake(): Boolean {
        val s = pendingShake
        pendingShake = false
        return s
    }

    private fun registerActiveSensors() {
        gravitySensor?.let {
            val rate = when (activeMode) {
                OrbMode.LEVEL, OrbMode.MARBLE, OrbMode.HOURGLASS -> SensorManager.SENSOR_DELAY_GAME
                else -> SensorManager.SENSOR_DELAY_UI
            }
            sensorManager.registerListener(this, it, rate)
        }

        when (activeMode) {
            OrbMode.COMPASS -> {
                if (rotationVectorSensor != null) {
                    sensorManager.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
                } else if (accelSensor != null && magnetSensor != null) {
                    if (gravitySensor?.type != Sensor.TYPE_ACCELEROMETER) {
                        sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
                    }
                    sensorManager.registerListener(this, magnetSensor, SensorManager.SENSOR_DELAY_UI)
                }
            }
            OrbMode.EMF -> {
                magnetSensor?.let {
                    sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
                }
            }
            OrbMode.DICE, OrbMode.LED -> {
                if (accelSensor != null && gravitySensor?.type != Sensor.TYPE_ACCELEROMETER) {
                    sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME)
                }
            }
            OrbMode.LUX -> {
                lightSensor?.let {
                    sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
                }
            }
            OrbMode.BAROMETER -> {
                pressureSensor?.let {
                    sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
                }
            }
            else -> {}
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

                    if (activeMode == OrbMode.COMPASS && rotationVectorSensor == null && hasMag) {
                        updateCompassFromAccelMag()
                    }
                    if (activeMode == OrbMode.DICE || activeMode == OrbMode.LED) {
                        val mag = sqrt(gx * gx + gy * gy + gz * gz)
                        val now = SystemClock.elapsedRealtime()
                        if (mag > 16.5f && now - lastShakeMs > 900L) {
                            lastShakeMs = now
                            pendingShake = true
                        }
                    }
                }

                if (event.sensor.type == gravitySensor?.type) {
                    rawGx = gx
                    rawGy = gy
                    rawGz = gz

                    val norm = hypot(gx, gy)
                    val targetTiltX = (-gx / 9.81f).coerceIn(-1f, 1f)
                    val targetTiltY = ((gy - 5.2f) / 9.81f).coerceIn(-1f, 1f)

                    tiltX += (targetTiltX - tiltX) * 0.18f
                    tiltY += (targetTiltY - tiltY) * 0.18f

                    val targetLiquid = if (norm > 1.4f) atan2(gx, gy) else 0f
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
                if (activeMode != OrbMode.COMPASS) return
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientationAngles)
                val deg = ((Math.toDegrees(orientationAngles[0].toDouble()).toFloat()) + 360f) % 360f
                smoothAzimuth(deg)
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                val mx = event.values[0]
                val my = event.values[1]
                val mz = event.values[2]
                if (activeMode == OrbMode.EMF) {
                    val mag = sqrt(mx * mx + my * my + mz * mz)
                    magneticUt += (mag - magneticUt) * 0.25f
                } else if (activeMode == OrbMode.COMPASS && rotationVectorSensor == null) {
                    magVals[0] = mx
                    magVals[1] = my
                    magVals[2] = mz
                    hasMag = true
                    if (hasAccel) {
                        updateCompassFromAccelMag()
                    }
                }
            }

            Sensor.TYPE_LIGHT -> {
                if (activeMode != OrbMode.LUX) return
                val lux = event.values[0].coerceAtLeast(0f)
                ambientLux += (lux - ambientLux) * 0.25f
            }

            Sensor.TYPE_PRESSURE -> {
                if (activeMode != OrbMode.BAROMETER) return
                val p = event.values[0]
                if (p in 300f..1200f) {
                    if (!hasPressureReading) {
                        pressureHpa = p
                        hasPressureReading = true
                    } else {
                        pressureHpa += (p - pressureHpa) * 0.20f
                    }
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
