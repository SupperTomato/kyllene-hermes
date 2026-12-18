package dev.hermeskotlin.android.messages4

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.messages4.RelayEvent
import dev.hermeskotlin.core.messages4.WatchRule

/** Luna's own notifications for messages4: watch rule alerts, the relay's news and questions. */
class Messages4Alerts(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun channels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_WATCH, context.getString(R.string.m4_channel_watch), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.m4_channel_watch_detail)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_REPLIES, context.getString(R.string.m4_channel_replies), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.m4_channel_replies_detail)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_RELAY, context.getString(R.string.m4_channel_relay), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.m4_channel_relay_detail)
            },
        )
    }

    internal fun open(id: Int): PendingIntent = PendingIntent.getActivity(
        context, id,
        Intent(context, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    internal fun builder(channel: String, id: Int): NotificationCompat.Builder {
        channels()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentIntent(open(id))
            .setAutoCancel(true)
    }

    @SuppressLint("MissingPermission") // Without it Android drops it, which is all that can happen.
    internal fun show(tag: String, id: Int, notification: android.app.Notification) {
        runCatching { manager.notify(tag, id, notification) }
    }

    fun cancel(tag: String, id: Int) = runCatching { manager.cancel(tag, id) }

    /** A watch rule matched: says which, and what matched. */
    fun watch(rule: WatchRule, what: String) {
        val id = rule.id.hashCode()
        val title = context.getString(R.string.m4_watch_fired, rule.describe())
        show(TAG_WATCH, id, builder(CHANNEL_WATCH, id).setContentTitle(title).setContentText(what).setCategory(NotificationCompat.CATEGORY_REMINDER).build())
    }

    fun watchNotTold(rule: WatchRule, why: String) {
        val id = rule.id.hashCode() + 1
        show(TAG_WATCH, id, builder(CHANNEL_WATCH, id).setContentTitle(context.getString(R.string.m4_watch_not_told, rule.describe())).setContentText(why).build())
    }

    /** What happened to a text from the trusted number. */
    fun relay(event: RelayEvent) {
        val text = context.getString(
            when (event) {
                RelayEvent.Expired -> R.string.m4_relay_expired
                RelayEvent.NotRepeated -> R.string.m4_relay_not_repeated
                RelayEvent.LimitReached -> R.string.m4_relay_limit
                RelayEvent.Declined -> R.string.m4_relay_declined
                RelayEvent.SendFailed -> R.string.m4_relay_send_failed
                RelayEvent.Replied -> R.string.m4_relay_replied
            },
        )
        val id = RELAY_NEWS
        show(TAG_RELAY, id, builder(CHANNEL_RELAY, id).setContentTitle(context.getString(R.string.m4_relay_title)).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setPriority(NotificationCompat.PRIORITY_LOW).build())
    }

    companion object {
        const val CHANNEL_WATCH = "messages4_watch"
        const val CHANNEL_REPLIES = "messages4_replies"
        const val CHANNEL_RELAY = "messages4_relay"
        const val TAG_WATCH = "m4_watch"
        const val TAG_RELAY = "m4_relay"
        const val TAG_REPLY = "m4_reply"
        const val RELAY_NEWS = 4401
    }
}
