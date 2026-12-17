package dev.hermeskotlin.android.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.hermeskotlin.core.cron.CronAlarmWatcher
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Scheduled-job results from local alarms, for when Notifications anywhere is off (Settings › Notifications, off by
 * default): an alarm shortly after the soonest job's next run wakes the app, which looks at the jobs
 * ([CronAlarmWatcher]), notifies each run that ended with the start of its reply (a tap opens the run's chat), and sets
 * the next alarm. The app sets one on every start too, a restart of the phone included ([RestartReceiver] wakes it).
 * Inexact alarms: Android may hold one back a few minutes in Doze, which a job's result can wait.
 */
class CronAlarms(
    private val context: Context,
    private val settings: SettingsStore,
    private val watcher: CronAlarmWatcher,
    private val notifications: ChatNotifications,
    private val scope: CoroutineScope,
) {
    private val syncing = Mutex()

    fun start() {
        instance = this
        scope.launch {
            settings.settings.filterNotNull().map { it.cronAlarms }.distinctUntilChanged().collect { on ->
                if (on) sync() else stop()
            }
        }
    }

    /** Looks at the jobs now, notifies what ended and sets the next alarm; nothing while the setting is off. */
    suspend fun sync() = syncing.withLock {
        if (settings.settings.value?.cronAlarms != true) return@withLock
        val check = runCatching { watcher.check() }.getOrNull() ?: return@withLock schedule(System.currentTimeMillis() + RETRY_MILLIS)
        for (notice in check.notices) {
            // A run with no chat to open (its session gone already) has nothing to show either.
            val id = notice.runSessionId ?: continue
            notifications.postReply(id, notice.name, notice.text.ifBlank { notice.name }, failed = notice.failed, profile = notice.profile)
        }
        schedule(check.nextAt)
    }

    private suspend fun stop() {
        alarms()?.cancel(pending())
        // Turned on again later, the first look only notes where the jobs stand, so old runs aren't announced.
        watcher.reset()
    }

    private fun schedule(at: Long?) {
        val alarms = alarms() ?: return
        if (at == null) return alarms.cancel(pending())
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending())
    }

    private fun alarms(): AlarmManager? = context.getSystemService(AlarmManager::class.java)

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, CronAlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        /** The app's, set as it starts; the alarm's receiver runs after that in the same process. */
        @Volatile
        internal var instance: CronAlarms? = null

        private const val REQUEST_CODE = 0x43524F4E
        private const val RETRY_MILLIS = 5 * 60_000L
    }
}

/** A scheduled-job alarm went off: look at the jobs ([CronAlarms.sync]), holding the broadcast open until done. */
class CronAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarms = CronAlarms.instance ?: return
        val pending = goAsync()
        alarms.syncInBackground { pending.finish() }
    }
}

private fun CronAlarms.syncInBackground(done: () -> Unit) {
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
        try {
            sync()
        } finally {
            done()
        }
    }
}
