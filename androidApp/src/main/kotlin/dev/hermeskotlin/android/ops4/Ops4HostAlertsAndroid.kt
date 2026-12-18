package dev.hermeskotlin.android.ops4

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.Notify3Gate
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.ops4.Ops4HostAlert
import dev.hermeskotlin.core.ops4.Ops4HostAlertStore
import dev.hermeskotlin.core.ops4.Ops4HostChecker
import dev.hermeskotlin.core.ops4.Ops4HostMetric
import dev.hermeskotlin.core.ops4.Ops4HostNotifier
import dev.hermeskotlin.core.ops4.Ops4HostAlertRules
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.Koin

/**
 * Host health alerts on the phone (Settings › Notifications › Host health alerts; off by default): while on and at
 * least one gateway is picked, an inexact repeating alarm every 15 minutes (Android's shortest, batched with other
 * wake-ups and held back in Doze) wakes the app for one round of looks ([Ops4HostChecker]): one small
 * `/api/system/stats` read per picked gateway. Each alert is a notification through the notification rules
 * ([Notify3Gate], category System) with Acknowledge and Snooze 1 h. Turned off, the alarm is cancelled and the
 * alerts' notifications go.
 */
class Ops4HostAlertsAndroid(
    private val context: Context,
    private val settings: SettingsStore,
    private val checker: Ops4HostChecker,
    private val store: Ops4HostAlertStore,
    private val gate: Notify3Gate,
) : Ops4HostNotifier {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start() {
        instance = this
        scope.launch {
            settings.settings.filterNotNull()
                .map { it.ops4Device.hostAlerts && it.ops4Device.hostAlertGateways.isNotEmpty() }
                .distinctUntilChanged()
                .collect { on -> if (on) schedule() else stop() }
        }
    }

    /** One round now, holding the receiver's broadcast open until it ends (at most [ROUND_TIMEOUT_MS]). */
    internal fun checkInBackground(done: () -> Unit) {
        scope.launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(ROUND_TIMEOUT_MS) { checker.checkAll(this@Ops4HostAlertsAndroid) }
            } finally {
                done()
            }
        }
    }

    internal fun act(action: String, gateway: String, metric: Ops4HostMetric, done: () -> Unit) {
        scope.launch {
            try {
                when (action) {
                    ACTION_ACK -> store.acknowledge(gateway, metric)
                    ACTION_SNOOZE -> store.snooze(gateway, metric, System.currentTimeMillis() + SNOOZE_MS)
                }
                clear(gateway, metric)
            } finally {
                done()
            }
        }
    }

    private fun schedule() {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            checkIntent(),
        )
    }

    private suspend fun stop() {
        context.getSystemService(AlarmManager::class.java)?.cancel(checkIntent())
        for (alert in store.read().open) clear(alert.gateway, alert.metric)
        store.clear()
    }

    override fun raise(alert: Ops4HostAlert, label: String): Boolean {
        val value = alert.track.value?.toInt()
        val rule = Ops4HostAlertRules.rule(settings.settings.value?.ops4Device ?: return false, alert.metric)
        val text = when (alert.metric) {
            Ops4HostMetric.Cpu -> context.getString(R.string.ops4_host_cpu_text, value ?: 0, rule.threshold)
            Ops4HostMetric.Memory -> context.getString(R.string.ops4_host_memory_text, value ?: 0, rule.threshold)
            Ops4HostMetric.Disk -> context.getString(R.string.ops4_host_disk_text, value ?: 0, rule.threshold)
            Ops4HostMetric.Unreachable -> context.getString(R.string.ops4_host_unreachable_text, rule.alertMinutes)
        }
        val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_SYSTEM)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.ops4_host_title, label))
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp())
            .addAction(0, context.getString(R.string.ops4_host_ack), actionIntent(ACTION_ACK, alert.gateway, alert.metric))
            .addAction(0, context.getString(R.string.ops4_host_snooze), actionIntent(ACTION_SNOOZE, alert.gateway, alert.metric))
            .build()
        return gate.post(Notify3Kind.System, tag(alert.gateway, alert.metric), NOTIFICATION_ID, notification)
    }

    override fun clear(gateway: String, metric: Ops4HostMetric) = gate.cancel(tag(gateway, metric), NOTIFICATION_ID)

    private fun tag(gateway: String, metric: Ops4HostMetric) = "ops4.host:$gateway|${metric.name}"

    private fun checkIntent(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_CHECK,
        Intent(context, Ops4HostAlertReceiver::class.java).setAction(ACTION_CHECK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun actionIntent(action: String, gateway: String, metric: Ops4HostMetric): PendingIntent = PendingIntent.getBroadcast(
        context, (action + gateway + metric.name).hashCode(),
        Intent(context, Ops4HostAlertReceiver::class.java).setAction(action).putExtra(EXTRA_GATEWAY, gateway).putExtra(EXTRA_METRIC, metric.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_OPEN,
        Intent(context, dev.hermeskotlin.android.LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        @Volatile
        internal var instance: Ops4HostAlertsAndroid? = null

        internal const val ACTION_CHECK = "io.github.suppertomato.luna.ops4.HOST_CHECK"
        internal const val ACTION_ACK = "io.github.suppertomato.luna.ops4.HOST_ACK"
        internal const val ACTION_SNOOZE = "io.github.suppertomato.luna.ops4.HOST_SNOOZE"
        internal const val EXTRA_GATEWAY = "gateway"
        internal const val EXTRA_METRIC = "metric"
        private const val NOTIFICATION_ID = 0x4F503431
        private const val REQUEST_CHECK = 0x4F503432
        private const val REQUEST_OPEN = 0x4F503433
        private const val SNOOZE_MS = 60 * 60_000L
        private const val ROUND_TIMEOUT_MS = 45_000L

        /** Starts it from the app's Koin graph (one line in HermesApplication). */
        fun start(context: Context, koin: Koin) {
            Ops4HostAlertsAndroid(context, koin.get(), koin.get(), koin.get(), koin.get()).start()
        }
    }
}

/** The 15-minute look, or an alert's Acknowledge or Snooze; holds the broadcast open until done. */
class Ops4HostAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alerts = Ops4HostAlertsAndroid.instance ?: return
        val pending = goAsync()
        when (val action = intent.action) {
            Ops4HostAlertsAndroid.ACTION_CHECK -> alerts.checkInBackground { pending.finish() }
            Ops4HostAlertsAndroid.ACTION_ACK, Ops4HostAlertsAndroid.ACTION_SNOOZE -> {
                val gateway = intent.getStringExtra(Ops4HostAlertsAndroid.EXTRA_GATEWAY)
                val metric = Ops4HostMetric.entries.firstOrNull { it.name == intent.getStringExtra(Ops4HostAlertsAndroid.EXTRA_METRIC) }
                if (gateway == null || metric == null) pending.finish() else alerts.act(action, gateway, metric) { pending.finish() }
            }
            else -> pending.finish()
        }
    }
}
