package dev.hermeskotlin.android.wake

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the phone is on a charger, for Wake phrase › While charging (R3-18-4, after the hermes-voice app's
 * LocalChargingObserver, MIT): plugged in (AC, USB or wireless), whether or not the battery is still filling.
 */
internal class WakeCharging(private val app: Application) {
    private val _plugged = MutableStateFlow(pluggedNow())
    val plugged: StateFlow<Boolean> = _plugged.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            _plugged.value = intent.action == Intent.ACTION_POWER_CONNECTED
        }
    }

    fun start() {
        ContextCompat.registerReceiver(
            app, receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        _plugged.value = pluggedNow()
    }

    /** The battery's last sticky state: plugged into anything. */
    private fun pluggedNow(): Boolean = runCatching {
        app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 } == true
    }.getOrDefault(false)
}
