package dev.hermeskotlin.android.car4

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import dev.hermeskotlin.android.notify.ChatNotifications
import org.koin.core.context.GlobalContext

/*
 * Reply notifications the car can read and answer by voice (car4). Android Auto shows only a messaging app's
 * MessagingStyle notifications with a Reply that opens nothing (a voice answer) and a Mark as read; Luna's reply notices
 * are a BigTextStyle text with an inline Reply. While Android Auto is connected (Car4Presence.projecting) and only then,
 * ChatNotifications' one-line hooks make them so: the car announces a finished reply, reads it aloud, and takes the
 * answer by voice, which goes to the chat as the notification's Reply always does. Off the car nothing changes.
 *
 * Source: SnotacusNexus/hermes-android-conduit e19f985da (MIT): reply notifications as MessagingStyle with a semantic
 * Reply and Mark as read that show no screen, for Android Auto.
 */
object Car4Notices {
    /** The name a finished reply is said to come from. The assistant keeps its name. */
    private const val SENDER = "Hermes"

    /** [action] (a notification's Reply) made for the car while it's connected: a voice answer that opens nothing. */
    fun replyAction(action: NotificationCompat.Action.Builder): NotificationCompat.Action.Builder =
        if (!Car4Presence.projecting.value) action
        else action.setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false)

    /**
     * A finished reply's notice ([tag], [id]) made for the car while it's connected: the reply [text] as a message from
     * Hermes in the chat [title], and a hidden Mark as read.
     */
    fun reply(context: Context, builder: NotificationCompat.Builder, tag: String, id: Int, title: String?, text: String, you: String) {
        if (!Car4Presence.projecting.value) return
        val me = Person.Builder().setName(you).setKey(SELF_KEY).build()
        val hermes = Person.Builder().setName(SENDER).setKey(SENDER_KEY).build()
        builder.setStyle(
            NotificationCompat.MessagingStyle(me)
                .setConversationTitle(title?.takeIf { it.isNotBlank() })
                .setGroupConversation(false)
                .addMessage(text, System.currentTimeMillis(), hermes),
        )
        markRead(context, builder, tag, id)
    }

    /** A hidden Mark as read on a notice ([tag], [id]) while the car is connected; it clears the notice. */
    fun markRead(context: Context, builder: NotificationCompat.Builder, tag: String, id: Int) {
        if (!Car4Presence.projecting.value) return
        val intent = Intent(context, Car4ReadReceiver::class.java)
            .setAction(ACTION_MARK_READ)
            .putExtra(EXTRA_TAG, tag)
            .putExtra(EXTRA_ID, id)
        val pending = PendingIntent.getBroadcast(
            context, (ACTION_MARK_READ + tag + id).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        builder.addInvisibleAction(
            NotificationCompat.Action.Builder(0, context.getString(dev.hermeskotlin.android.R.string.car4_mark_read), pending)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build(),
        )
    }

    const val ACTION_MARK_READ = "dev.hermeskotlin.android.car4.MARK_READ"
    const val EXTRA_TAG = "car4_tag"
    const val EXTRA_ID = "car4_id"
    private const val SELF_KEY = "luna-you"
    private const val SENDER_KEY = "hermes"
}

/** The car's Mark as read: the notice goes, a bot's unread stack with it. */
class Car4ReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Car4Notices.ACTION_MARK_READ) return
        val tag = intent.getStringExtra(Car4Notices.EXTRA_TAG) ?: return
        val id = intent.getIntExtra(Car4Notices.EXTRA_ID, -1)
        val notifications = GlobalContext.getOrNull()?.getOrNull<ChatNotifications>()
        when {
            id == ChatNotifications.BOT_ID && notifications != null -> notifications.cancelBot(tag)
            id == ChatNotifications.REPLY_ID && notifications != null -> notifications.cancelReply(tag)
            id >= 0 -> NotificationManagerCompat.from(context).cancel(tag, id)
        }
    }
}
