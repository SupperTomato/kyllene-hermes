package dev.hermeskotlin.android.phone

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import dev.hermeskotlin.core.phone.PhoneSensor
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.parseSensorArgs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.round
import kotlin.math.sqrt

/**
 * `phone_sensors`: one reading of each sensor asked for (all of them by default): motion, the compass, light, air
 * pressure, whether something covers the screen, the step counter, and the way the phone is held. Each waits at most
 * [WAIT_MS] for its first value; one the phone lacks is listed as missing. Steps since the last restart need the
 * activity permission, which Kyllene doesn't ask for: missing then too.
 */
internal class SensorsTool(context: Context) {

    private val manager = context.getSystemService(SensorManager::class.java)

    suspend fun run(args: JsonObject): JsonObject {
        val wanted = parseSensorArgs(args)
        val sensors = manager ?: throw PhoneToolException("The phone has no sensor service.")
        val readings = coroutineScope { wanted.map { sensor -> async { sensor to read(sensors, sensor) } }.awaitAll() }
        return buildJsonObject {
            val missing = mutableListOf<String>()
            for ((sensor, reading) in readings) {
                if (reading == null) missing += sensor.wire else put(sensor.wire, reading)
            }
            if (missing.isNotEmpty()) put("missing", JsonArray(missing.map(::JsonPrimitive)))
        }
    }

    private suspend fun read(sensors: SensorManager, sensor: PhoneSensor): JsonObject? {
        val type = when (sensor) {
            PhoneSensor.Accelerometer -> Sensor.TYPE_ACCELEROMETER
            PhoneSensor.Gyroscope -> Sensor.TYPE_GYROSCOPE
            PhoneSensor.Magnetometer -> Sensor.TYPE_MAGNETIC_FIELD
            PhoneSensor.Light -> Sensor.TYPE_LIGHT
            PhoneSensor.Pressure -> Sensor.TYPE_PRESSURE
            PhoneSensor.Proximity -> Sensor.TYPE_PROXIMITY
            PhoneSensor.Steps -> Sensor.TYPE_STEP_COUNTER
            PhoneSensor.Orientation -> Sensor.TYPE_ROTATION_VECTOR
        }
        val hardware = sensors.getDefaultSensor(type) ?: return null
        val values = withTimeoutOrNull(WAIT_MS) { first(sensors, hardware) } ?: return null
        return when (sensor) {
            PhoneSensor.Accelerometer -> buildJsonObject {
                xyz(values, "m/s²")
                put("magnitude", r(sqrt(values[0] * values[0] + values[1] * values[1] + values[2] * values[2])))
            }
            PhoneSensor.Gyroscope -> buildJsonObject { xyz(values, "rad/s") }
            PhoneSensor.Magnetometer -> buildJsonObject {
                xyz(values, "µT")
                // Flat on a table: the screen's top points this many degrees from magnetic north.
                put("heading_degrees_if_flat", r(((Math.toDegrees(atan2(-values[0].toDouble(), values[1].toDouble())) + 360) % 360).toFloat()))
            }
            PhoneSensor.Light -> buildJsonObject { put("lux", r(values[0])) }
            PhoneSensor.Pressure -> buildJsonObject {
                put("hpa", r(values[0]))
                put("altitude_m_estimate", r(SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, values[0])))
            }
            PhoneSensor.Proximity -> buildJsonObject {
                put("distance_cm", r(values[0]))
                put("covered", values[0] < hardware.maximumRange)
            }
            PhoneSensor.Steps -> buildJsonObject { put("steps_since_restart", values[0].toLong()) }
            PhoneSensor.Orientation -> buildJsonObject {
                val matrix = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(matrix, values)
                val angles = SensorManager.getOrientation(matrix, FloatArray(3))
                put("azimuth_degrees", r(((Math.toDegrees(angles[0].toDouble()) + 360) % 360).toFloat()))
                put("pitch_degrees", r(Math.toDegrees(angles[1].toDouble()).toFloat()))
                put("roll_degrees", r(Math.toDegrees(angles[2].toDouble()).toFloat()))
            }
        }
    }

    /** The sensor's first values, or null when it can't be listened to (a permission it needs, say). */
    private suspend fun first(sensors: SensorManager, sensor: Sensor): FloatArray? = suspendCancellableCoroutine { done ->
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                sensors.unregisterListener(this)
                if (done.isActive) done.resume(event.values.copyOf())
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        val listening = runCatching { sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL) }.getOrDefault(false)
        if (!listening) {
            done.resume(null)
            return@suspendCancellableCoroutine
        }
        done.invokeOnCancellation { sensors.unregisterListener(listener) }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.xyz(values: FloatArray, unit: String) {
        put("x", r(values[0]))
        put("y", r(values[1]))
        put("z", r(values[2]))
        put("unit", unit)
    }

    private fun r(value: Float): Double = round(value * 100.0) / 100.0

    private companion object {
        const val WAIT_MS = 2_500L
    }
}
