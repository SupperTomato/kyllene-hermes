package dev.hermeskotlin.android.wake

import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.hermeskotlin.wearlink.ShakeDetector
import kotlinx.coroutines.awaitCancellation

/**
 * Shake to talk on the phone (R3-24-1, R3-23-5): the accelerometer, read only while [watch] runs (Kyllene in sight
 * with it on), and [onShake] on the main thread for a deliberate shake ([ShakeDetector]) with the screen on, so a
 * phone in a pocket or a bag never starts anything. Each accepted or turned-away shake is logged (`HandsFreeShake`)
 * to tune the thresholds.
 */
internal class PhoneShake(private val app: Application) {
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val power = app.getSystemService(PowerManager::class.java)

    suspend fun watch(onShake: () -> Unit) {
        val manager = sensors ?: return
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val main = Handler(Looper.getMainLooper())
        val detector = ShakeDetector()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values
                if (!detector.reading(values[0], values[1], values[2], SystemClock.elapsedRealtime())) return
                if (power?.isInteractive == false) {
                    Log.d(TAG, "Shake turned away: the screen is off")
                    return
                }
                Log.d(TAG, "Shake accepted (%.1f g)".format(detector.lastG))
                main.post(onShake)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME, main)
        try {
            awaitCancellation()
        } finally {
            manager.unregisterListener(listener)
        }
    }

    private companion object {
        const val TAG = "HandsFreeShake"
    }
}
