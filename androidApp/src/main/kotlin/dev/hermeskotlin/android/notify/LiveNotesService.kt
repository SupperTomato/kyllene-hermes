package dev.hermeskotlin.android.notify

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
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.livenotes.LiveNotes
import dev.hermeskotlin.core.livenotes.LiveNotesKeepAlive
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.asStateFlow
import org.koin.android.ext.android.inject
import org.koin.mp.KoinPlatform

/**
 * Keeps Live notes listening with the screen off or another app in front: a microphone foreground service, the only
 * way Android lets an app go on listening out of sight. Its notification says Live notes is listening, opens the notes
 * when tapped, and has Stop. Started only from Live notes' Start, in sight, as Android requires; never restarted.
 */
class LiveNotesService : Service() {
    private val keeper: LiveNotesKeeper by inject()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            keeper.stopPressed()
            if (!_running.value) stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(),
                // Types are Android 10+; the microphone one, 11+.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
            _running.value = true
            // While a voice chat has the microphone the notification says Live notes is paused (FU-1).
            if (micWatch == null) micWatch = watchScope.launch {
                dev.hermeskotlin.core.livenotes.LiveNotesMic.taken.collect { paused ->
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(paused))
                }
            }
        } catch (e: Exception) {
            // Started from the background after all, or no microphone permission: it listens only while in sight.
            Log.w(TAG, "Couldn't keep Live notes listening out of sight", e)
            _running.value = false
            stopSelf()
            return START_NOT_STICKY
        }
        // Stopped while it was starting.
        if (!keeper.wanted) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        watchScope.cancel()
        _running.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private val watchScope = MainScope()
    private var micWatch: Job? = null

    private fun notification(paused: Boolean = false) = NotificationCompat.Builder(this, channel())
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.port2_live_notes_notification_title))
        .setContentText(getString(if (paused) R.string.lc3_notes_notification_paused else R.string.port2_live_notes_notification_text))
        .setOngoing(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0,
                Intent(this, HeraldActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_OPEN, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .addAction(
            0, getString(R.string.port2_live_notes_notification_stop),
            PendingIntent.getService(
                this, 1, Intent(this, LiveNotesService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    private fun channel(): String {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.port2_live_notes_notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
        return CHANNEL
    }

    companion object {
        private const val TAG = "LiveNotesService"
        private const val ACTION_STOP = "dev.hermeskotlin.livenotes.STOP"
        private const val EXTRA_OPEN = "open_live_notes"
        private const val CHANNEL = "live_notes"
        private const val NOTIFICATION_ID = 0x4c4e

        private val _running = MutableStateFlow(false)

        /** Live notes holds the microphone out of sight now: the wake phrase leaves it alone. */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /**
         * [intent] is the notification's tap: Live notes' page shows ([LiveNotes.requestShow]) and the intent is used up.
         * False for any other intent.
         */
        fun opened(intent: Intent): Boolean {
            if (!intent.getBooleanExtra(EXTRA_OPEN, false)) return false
            intent.removeExtra(EXTRA_OPEN)
            runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LiveNotes>()?.requestShow() }
            return true
        }
    }
}

/** [LiveNotesKeepAlive] on Android: holds [LiveNotesService] up while Live notes listens. */
class LiveNotesKeeper(private val context: Context) : LiveNotesKeepAlive {
    private var onStop: (() -> Unit)? = null

    /** Live notes listens and wants the service. */
    @Volatile
    internal var wanted = false
        private set

    override fun hold(onStop: () -> Unit): Boolean = try {
        this.onStop = onStop
        wanted = true
        ContextCompat.startForegroundService(context, Intent(context, LiveNotesService::class.java))
        true
    } catch (e: Exception) {
        Log.w("LiveNotesService", "Couldn't keep Live notes listening out of sight", e)
        wanted = false
        this.onStop = null
        false
    }

    override fun release() {
        wanted = false
        onStop = null
        context.stopService(Intent(context, LiveNotesService::class.java))
    }

    /** The notification's Stop. */
    internal fun stopPressed() {
        val stop = onStop
        if (stop == null) release() else stop()
    }
}
