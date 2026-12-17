package dev.hermeskotlin.android.wake

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.wakePhraseShown
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koin.android.ext.android.inject

/**
 * Wake phrase › Listen in the background: a microphone foreground service, so the wake phrase is heard with Kyllene out
 * of sight while the screen is on ([PhoneWake] does the listening). Its notification says so and has Stop, which turns
 * the setting off. Started only from in sight, as Android requires of a microphone service; never restarted by the
 * system after it is stopped or killed.
 */
class WakeStandbyService : Service() {
    private val settings: SettingsStore by inject()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Stop means stop: While charging too, which keeps this service up.
            settings.update { it.copy(wakeStandby = false, wakeListening3 = it.wakeListening3.copy(wakeWhileCharging = false)) }
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
            _running.value = true
        } catch (e: Exception) {
            // Started from the background after all, or the microphone taken away: no standby, nothing listening.
            Log.w("WakeStandbyService", "Couldn't listen for the wake phrase in the background", e)
            _running.value = false
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        _running.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification() = NotificationCompat.Builder(this, channel())
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.port_assistant_entry_wake_standby_title))
        .setContentText(getString(R.string.port_assistant_entry_wake_standby_text, settings.settings.value?.wakePhraseShown().orEmpty()))
        .setOngoing(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .addAction(
            0, getString(R.string.port_assistant_entry_wake_standby_stop),
            PendingIntent.getService(
                this, 0, Intent(this, WakeStandbyService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    private fun channel(): String {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.port_assistant_entry_wake_standby_channel), NotificationManager.IMPORTANCE_LOW),
        )
        return CHANNEL
    }

    companion object {
        private const val ACTION_STOP = "dev.hermeskotlin.wake.STOP_STANDBY"
        private const val CHANNEL = "wake_standby"
        private const val NOTIFICATION_ID = 0x7a4d

        private val _running = MutableStateFlow(false)

        /** Whether the service is up in the foreground, so the microphone may be used out of sight. */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context) {
            if (_running.value) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, WakeStandbyService::class.java)) }
                .onFailure { Log.w("WakeStandbyService", "Couldn't start the wake phrase standby", it) }
        }

        fun stop(context: Context) {
            if (!_running.value) return
            context.stopService(Intent(context, WakeStandbyService::class.java))
        }
    }
}
