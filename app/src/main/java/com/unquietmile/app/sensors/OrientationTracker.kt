package com.unquietmile.app.sensors

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class OrientationReading(
    /** Direction the back camera points, degrees clockwise from north. */
    val cameraHeadingDeg: Float,
    /** Camera tilt: + above the horizon, - below. */
    val cameraElevationDeg: Float,
    /** Rotation of the phone around the camera axis: 0 = upright portrait, ±90 = landscape. */
    val rollDeg: Float,
    /** Direction the top edge of the phone points (useful when the phone is held flat). */
    val deviceHeadingDeg: Float,
    /** SensorManager.SENSOR_STATUS_* value. */
    val accuracy: Int,
    /** True until we know our position and can correct magnetic north to true north. */
    val isMagneticNorth: Boolean,
)

class OrientationTracker(context: Context) {
    private val sensorManager = context.getSystemService(SensorManager::class.java)

    @Volatile private var declinationDeg: Float? = null

    fun updateDeclination(location: Location) {
        declinationDeg = GeomagneticField(
            location.latitude.toFloat(),
            location.longitude.toFloat(),
            location.altitude.toFloat(),
            System.currentTimeMillis(),
        ).declination
    }

    fun readings(): Flow<OrientationReading> = callbackFlow {
        val sm = sensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sm == null || sensor == null) {
            close()
            awaitClose { }
            return@callbackFlow
        }
        val r = FloatArray(9)
        var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        var camSin = 0.0; var camCos = 1.0
        var devSin = 0.0; var devCos = 1.0
        var first = true
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(r, event.values)
                // r maps phone coordinates to world (x = east, y = north, z = up).
                // The back camera looks along the phone's -z axis.
                val east = -r[2]; val north = -r[5]; val up = -r[8]
                val camHeading = atan2(east.toDouble(), north.toDouble())
                val devHeading = atan2(r[1].toDouble(), r[4].toDouble())
                val alpha = if (first) 1.0 else 0.2
                first = false
                camSin += alpha * (sin(camHeading) - camSin); camCos += alpha * (cos(camHeading) - camCos)
                devSin += alpha * (sin(devHeading) - devSin); devCos += alpha * (cos(devHeading) - devCos)
                val decl = declinationDeg ?: 0f
                trySend(
                    OrientationReading(
                        cameraHeadingDeg = normalize(Math.toDegrees(atan2(camSin, camCos)).toFloat() + decl),
                        cameraElevationDeg = Math.toDegrees(asin(up.coerceIn(-1f, 1f).toDouble())).toFloat(),
                        rollDeg = Math.toDegrees(atan2(r[6].toDouble(), r[7].toDouble())).toFloat(),
                        deviceHeadingDeg = normalize(Math.toDegrees(atan2(devSin, devCos)).toFloat() + decl),
                        accuracy = accuracy,
                        isMagneticNorth = declinationDeg == null,
                    )
                )
            }

            override fun onAccuracyChanged(s: Sensor?, acc: Int) {
                accuracy = acc
            }
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sm.unregisterListener(listener) }
    }

    companion object {
        fun normalize(deg: Float): Float = ((deg % 360f) + 360f) % 360f

        fun cardinal(deg: Float): String {
            val names = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
            return names[((normalize(deg) + 11.25f) / 22.5f).toInt() % 16]
        }
    }
}
