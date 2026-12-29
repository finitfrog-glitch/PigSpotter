package com.wraith.pigspotter

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

class CompassTracker(context: Context) : SensorEventListener {
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasMagnet = false
    private var hasInitialReading = false
    private var declinationDeg = 0f

    var headingDeg by mutableFloatStateOf(0f)
        private set

    var isCompassAvailable by mutableStateOf(
        rotationSensor != null || (accelSensor != null && magnetSensor != null)
    )
        private set

    fun start() {
        val sm = sensorManager ?: return
        if (rotationSensor != null) {
            sm.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        } else if (accelSensor != null && magnetSensor != null) {
            sm.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME)
            sm.registerListener(this, magnetSensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    /**
     * Updates local magnetic declination so [headingDeg] aligns with True North
     * (matching geographic GPS bearings).
     */
    fun updateDeclination(lat: Double, lon: Double, altMeters: Float = 0f) {
        val field = GeomagneticField(
            lat.toFloat(),
            lon.toFloat(),
            altMeters,
            System.currentTimeMillis()
        )
        declinationDeg = field.declination
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                val rawDeg = extractTiltCompensatedAzimuth(rotationMatrix)
                updateSmoothedHeading(rawDeg, isGyroFused = true)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                // Low-pass filter accelerometer for fallback mode
                val alpha = 0.2f
                if (!hasGravity) {
                    System.arraycopy(event.values, 0, gravity, 0, 3)
                    hasGravity = true
                } else {
                    gravity[0] = gravity[0] + alpha * (event.values[0] - gravity[0])
                    gravity[1] = gravity[1] + alpha * (event.values[1] - gravity[1])
                    gravity[2] = gravity[2] + alpha * (event.values[2] - gravity[2])
                }
                if (hasMagnet) computeFallbackHeading()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val alpha = 0.25f
                if (!hasMagnet) {
                    System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                    hasMagnet = true
                } else {
                    geomagnetic[0] = geomagnetic[0] + alpha * (event.values[0] - geomagnetic[0])
                    geomagnetic[1] = geomagnetic[1] + alpha * (event.values[1] - geomagnetic[1])
                    geomagnetic[2] = geomagnetic[2] + alpha * (event.values[2] - geomagnetic[2])
                }
                if (hasGravity) computeFallbackHeading()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun computeFallbackHeading() {
        if (SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
            val rawDeg = extractTiltCompensatedAzimuth(rotationMatrix)
            updateSmoothedHeading(rawDeg, isGyroFused = false)
        }
    }

    private fun extractTiltCompensatedAzimuth(matrix: FloatArray): Float {
        // matrix[8] is the Z-component of the device's Z-axis in world coordinates (cos of tilt from flat).
        // When held upright (tilt > ~60 deg, |matrix[8]| < 0.5), remap Y->Z so azimuth doesn't flip/lock.
        val activeMatrix = if (abs(matrix[8]) < 0.5f) {
            if (SensorManager.remapCoordinateSystem(
                    matrix,
                    SensorManager.AXIS_X,
                    SensorManager.AXIS_Z,
                    remappedMatrix
                )
            ) {
                remappedMatrix
            } else {
                matrix
            }
        } else {
            matrix
        }
        SensorManager.getOrientation(activeMatrix, orientation)
        val magneticDeg = ((Math.toDegrees(orientation[0].toDouble()).toFloat()) + 360f) % 360f
        return (magneticDeg + declinationDeg + 360f) % 360f
    }

    private fun updateSmoothedHeading(targetDeg: Float, isGyroFused: Boolean) {
        if (!hasInitialReading) {
            headingDeg = targetDeg
            hasInitialReading = true
            return
        }
        val delta = ((targetDeg - headingDeg + 540f) % 360f) - 180f
        val absDelta = abs(delta)
        // Adaptive smoothing: fast turns track immediately without lag; steady holds suppress jitter
        val alpha = if (isGyroFused) {
            when {
                absDelta >= 15f -> 0.85f
                absDelta >= 4f -> 0.55f
                else -> 0.25f
            }
        } else {
            when {
                absDelta >= 20f -> 0.60f
                absDelta >= 5f -> 0.35f
                else -> 0.18f
            }
        }
        headingDeg = (headingDeg + delta * alpha + 360f) % 360f
    }
}
