package dev.hermeskotlin.wear

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/*
 * The wake phrase with Luna out of view on the watch (upstream PR #661, talkwatch4): the second opt-in, off by default
 * (watch Settings › Listen out of view, shown once the phone turned the wake phrase on). A microphone service with its
 * own Ongoing Activity ("Wake phrase standby", with Stop) is started only while Luna is in front, as Android requires.
 * Out of view it listens in the same short window each time the screen turns on, and at no other time: never with the
 * screen off. It ends by itself [LIMIT_MS] after Luna leaves the screen (open Luna to start it again), when Stop is
 * tapped (which turns the switch off), or when the switch or the phone's wake phrase is turned off.
 *
 * Battery: the service itself is idle; the cost is a few seconds of on-device recognition at each screen-on while it
 * lasts. Not measured on a watch.
 */
class WatchWakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var window: Job? = null
    private var listening = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON) screenOn()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Stop from its notification turns the switch off too, until it's turned on again.
            WatchWakePrefs.of(this).setBackground(false)
            stopSelf()
            return START_NOT_STICKY
        }
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.port4_talkwatch4_wake_channel)).build(),
        )
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: RuntimeException) {
            // Refused (out of view already, the microphone not allowed): nothing listens out of view.
            stopSelf()
            return START_NOT_STICKY
        }
        // Its notification can't show (notifications off, the channel turned off): nothing would say the watch listens.
        if (!standbyAllowed(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!listening) {
            listening = true
            ContextCompat.registerReceiver(this, screen, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
            _running.value = true
            scope.launch {
                // Out of time, or the switches turned off meanwhile: it lets go.
                while (true) {
                    delay(CHECK_MS)
                    val since = leftAt
                    if (!wanted(this@WatchWakeService) || since != null && SystemClock.elapsedRealtime() - since > LIMIT_MS) break
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun screenOn() {
        // In view, the app's own window listens; out of view only, and only once at a time.
        if (leftAt == null || window?.isActive == true) return
        val app = LunaWatch.of(this)
        val phrases = WatchWakePrefs.of(this).phrases()
        if (phrases.isEmpty() || !wakeMicAllowed(this)) return
        window = scope.launch {
            app.link.micInUse = true
            try {
                WatchWakeWindow(AndroidWatchWakeEngine(this@WatchWakeService), app.link::claimWake).run(
                    phrases, background = true,
                    ready = { app.link.call.value?.active != true && app.link.turn.value?.running != true && !app.speech.speaking.value },
                    start = ::heard,
                )
            } finally {
                app.link.micInUse = false
            }
        }
    }

    /** Heard and granted: Luna comes up listening, as the mic button would, the request said after it. */
    private fun heard() {
        val listen = PendingIntent.getActivity(this, HEARD_REQUEST, MainActivity.listenIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            startActivity(MainActivity.listenIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) {
            // Not allowed from here: the full-screen notification below brings it up.
        }
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(HEARD_CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(getString(R.string.port4_talkwatch4_wake_heard_channel)).build(),
        )
        if (!LunaWatch.of(this).rings.canRing) return
        val heard = NotificationCompat.Builder(this, HEARD_CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.port4_talkwatch4_wake_heard))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(listen, true)
            .setContentIntent(listen)
            .setAutoCancel(true)
            .setTimeoutAfter(HEARD_TIMEOUT_MS)
            .build()
        NotificationManagerCompat.from(this).notifyOngoing(HEARD_ID, heard)
    }

    private fun notification(): Notification {
        val stop = PendingIntent.getService(this, STOP_REQUEST, Intent(this, WatchWakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, MainActivity.OPEN_REQUEST, MainActivity.openIntent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.port4_talkwatch4_wake_standby))
            .setContentText(getString(R.string.port4_talkwatch4_wake_standby_text))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(R.drawable.ic_mic, getString(R.string.port4_talkwatch4_wake_stop), stop)
        // On the watch face as an Ongoing Activity, so it's seen that the watch may listen.
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_mic)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(getString(R.string.port4_talkwatch4_wake_standby_text)).build())
            .build()
            .apply(applicationContext)
        return builder.build()
    }

    override fun onDestroy() {
        if (listening) runCatching { unregisterReceiver(screen) }
        listening = false
        _running.value = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "wake_standby"
        private const val HEARD_CHANNEL = "wake_heard"
        private const val NOTIFICATION_ID = 7_201
        private const val HEARD_ID = 7_202
        private const val STOP_REQUEST = 7_203
        private const val HEARD_REQUEST = 7_204
        private const val ACTION_STOP = "dev.hermeskotlin.wear.WAKE_STANDBY_STOP"
        private const val CHECK_MS = 30_000L
        private const val HEARD_TIMEOUT_MS = 30_000L

        /** How long standby lasts after Luna leaves the screen on the watch. */
        const val LIMIT_MS = 60 * 60_000L

        /** When Luna last left the screen (elapsed realtime); null while it's in view. */
        @Volatile private var leftAt: Long? = null

        private val _running = MutableStateFlow(false)

        /** Standby is up, for the settings row. */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /** Both switches on, phrases set, the microphone allowed. */
        fun wanted(context: Context): Boolean {
            val prefs = WatchWakePrefs.of(context)
            return prefs.background.value && prefs.phrases().isNotEmpty() && wakeMicAllowed(context)
        }

        private fun standbyAllowed(context: Context): Boolean =
            LunaWatch.of(context).rings.canRing &&
                NotificationManagerCompat.from(context).getNotificationChannelCompat(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE

        /** Luna is in front: standby starts (or stays), idle while the app's own window listens. Only from here. */
        fun inView(context: Context) {
            leftAt = null
            if (!wanted(context)) {
                if (_running.value) context.stopService(Intent(context, WatchWakeService::class.java))
                return
            }
            if (_running.value) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, WatchWakeService::class.java))
            } catch (_: RuntimeException) {
                // Not allowed now: nothing listens out of view.
            }
        }

        /** Luna left the screen: standby's time starts. */
        fun outOfView() {
            leftAt = SystemClock.elapsedRealtime()
        }

        /** The switch turned off: standby stops now. */
        fun stop(context: Context) {
            if (_running.value) context.stopService(Intent(context, WatchWakeService::class.java))
        }
    }
}
