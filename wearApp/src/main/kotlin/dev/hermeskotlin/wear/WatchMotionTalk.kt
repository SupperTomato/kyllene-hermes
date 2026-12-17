package dev.hermeskotlin.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.hermeskotlin.wearlink.ShakeDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The watch's hands-free gestures, each off until it's turned on in the watch's Settings (kept on the watch). */
class WatchMotionPrefs private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("wake_listening3", Context.MODE_PRIVATE)

    private val _shake = MutableStateFlow(prefs.getBoolean(SHAKE, false))

    /** A wrist shake while Kyllene is on the watch's screen starts a spoken request. */
    val shake: StateFlow<Boolean> = _shake.asStateFlow()

    private val _raise = MutableStateFlow(prefs.getBoolean(RAISE, false))

    /** The screen coming back on over Kyllene starts a spoken request ("raise and speak"). */
    val raise: StateFlow<Boolean> = _raise.asStateFlow()

    fun setShake(on: Boolean) {
        _shake.value = on
        prefs.edit { putBoolean(SHAKE, on) }
    }

    fun setRaise(on: Boolean) {
        _raise.value = on
        prefs.edit { putBoolean(RAISE, on) }
    }

    companion object {
        private const val SHAKE = "shake_to_talk"
        private const val RAISE = "raise_to_talk"

        @Volatile private var instance: WatchMotionPrefs? = null

        /** One for the app, so Settings and the activity see the same switches. */
        fun of(context: Context): WatchMotionPrefs =
            instance ?: synchronized(this) { instance ?: WatchMotionPrefs(context.applicationContext).also { instance = it } }
    }
}

/**
 * Shake to talk and raise to talk on the watch (R3-23-5, after Silexperience210/hermes-watch's Capteurs and
 * MainActivity, MIT): while the activity is in front, a wrist shake ([ShakeDetector]) calls [talk]; and when the
 * screen went off over it and comes back on, [talk] too. The accelerometer is read only while the activity is started
 * with Shake to talk on.
 */
class WatchMotionTalk(private val context: Context, private val prefs: WatchMotionPrefs, private val talk: () -> Unit) : DefaultLifecycleObserver {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var listening: SensorEventListener? = null
    private var screenWentOff = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) screenWentOff = true
        }
    }

    override fun onCreate(owner: LifecycleOwner) {
        ContextCompat.registerReceiver(context, screen, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        runCatching { context.unregisterReceiver(screen) }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (prefs.shake.value) startShake()
    }

    override fun onResume(owner: LifecycleOwner) {
        // Back on screen after the screen went off over it: listen right away.
        if (screenWentOff && prefs.raise.value) {
            Log.d(TAG, "Raised: listening")
            talk()
        }
        screenWentOff = false
    }

    override fun onStop(owner: LifecycleOwner) {
        stopShake()
    }

    private fun startShake() {
        val manager = sensors ?: return
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        if (listening != null) return
        val detector = ShakeDetector(peakG = WRIST_PEAK_G)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values
                if (detector.reading(values[0], values[1], values[2], SystemClock.elapsedRealtime())) {
                    Log.d(TAG, "Shake accepted (%.1f g)".format(detector.lastG))
                    talk()
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listening = listener
        manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopShake() {
        listening?.let { sensors?.unregisterListener(it) }
        listening = null
    }

    private companion object {
        const val TAG = "WatchMotionTalk"
        /** A wrist moves harder than a hand holding a phone: hermes-watch's 1.6 g. */
        const val WRIST_PEAK_G = 1.6f
    }
}
