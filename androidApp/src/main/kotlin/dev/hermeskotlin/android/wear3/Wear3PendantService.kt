package dev.hermeskotlin.android.wear3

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
import dev.hermeskotlin.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Holds the Bluetooth link to the voice pendant while it's on (R3-36-1), so it stays up with Kyllene out of sight: a
 * connected-device foreground service with a quiet notification saying so, its battery, and Talk.
 */
class Wear3PendantService : Service() {
    private val pendants: Wear3Pendants by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TALK) {
            pendants.talk()
            return START_STICKY
        }
        val started = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(null),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
        }
        if (started.isFailure) {
            Log.w(TAG, "The pendant's service couldn't start", started.exceptionOrNull())
            stopSelf()
            return START_NOT_STICKY
        }
        pendants.attach()
        scope.launch {
            pendants.state.distinctUntilChanged { a, b -> a.connected == b.connected && a.battery == b.battery && a.recording == b.recording }.collect {
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(it))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        pendants.detach()
        super.onDestroy()
    }

    private fun notification(view: dev.hermeskotlin.ui.settings.Wear3PendantView?): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.wear3_pendant_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val talk = PendingIntent.getService(
            this, 0, Intent(this, Wear3PendantService::class.java).setAction(ACTION_TALK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when {
            view == null || !view.connected -> getString(R.string.wear3_pendant_searching)
            view.recording -> getString(R.string.wear3_pendant_listening)
            view.battery != null -> getString(R.string.wear3_pendant_connected_battery, view.battery)
            else -> getString(R.string.wear3_pendant_connected)
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.wear3_pendant_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, getString(if (view?.recording == true) R.string.wear3_pendant_send else R.string.wear3_pendant_talk), talk)
            .build()
    }

    companion object {
        private const val TAG = "Wear3Pendant"
        private const val CHANNEL = "wear3_pendant"
        private const val NOTIFICATION_ID = 0x3E3
        private const val ACTION_TALK = "dev.hermeskotlin.android.wear3.PENDANT_TALK"

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, Wear3PendantService::class.java)) }
                .onFailure { Log.w(TAG, "Not started now: ${it.message}") }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, Wear3PendantService::class.java))
        }
    }
}
