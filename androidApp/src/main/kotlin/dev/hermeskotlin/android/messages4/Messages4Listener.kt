package dev.hermeskotlin.android.messages4

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import dev.hermeskotlin.core.messages4.Messages4Notice
import dev.hermeskotlin.core.messages4.Messages4Replies
import org.koin.core.context.GlobalContext

/** A conversation notification's own Reply: where a reply typed into it goes. */
class Messages4ReplyHandle(val intent: PendingIntent, val input: RemoteInput)

/** One notification as read from Android: what the agent-facing features see, its Reply, and its message lines. */
class Messages4Posted(val notice: Messages4Notice, val reply: Messages4ReplyHandle?, val lines: List<Messages4Replies.Line>)

/**
 * The agent-facing side of Luna's one notification listener ([dev.hermeskotlin.android.voice.NoticeReaderService], which
 * calls these with one line each): every new notification is read once here and handed to the watch rules, the
 * forwarding, the suggested replies and the Notifications tool's recent list, each of which checks its own switch.
 * Nothing is kept or handed on while they're all off.
 */
object Messages4Listener {
    @Volatile
    private var service: NotificationListenerService? = null

    /** Whether Android has Luna's listener bound now (notification access granted). */
    val connected: Boolean get() = service != null

    fun connected(service: NotificationListenerService) {
        this.service = service
    }

    fun disconnected(service: NotificationListenerService) {
        if (this.service === service) this.service = null
    }

    fun posted(service: NotificationListenerService, sbn: StatusBarNotification) {
        val events = GlobalContext.getOrNull()?.getOrNull<Messages4Events>() ?: return
        if (!events.listening()) return
        val read = runCatching { read(service, sbn) }.getOrNull() ?: return
        // Never in the way of reading aloud, which runs after this.
        runCatching { events.posted(read) }
    }

    fun removed(sbn: StatusBarNotification) {
        runCatching { GlobalContext.getOrNull()?.getOrNull<Messages4Events>()?.removed(sbn.key) }
    }

    /** The notifications showing now, as the Notifications tool reads them; empty without notification access. */
    fun active(): List<Messages4Notice> {
        val s = service ?: return emptyList()
        return runCatching { s.activeNotifications?.mapNotNull { sbn -> runCatching { read(s, sbn).notice }.getOrNull() } }.getOrNull().orEmpty()
    }

    private fun read(service: NotificationListenerService, sbn: StatusBarNotification): Messages4Posted {
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val lines = style?.messages?.map { Messages4Replies.Line(it.text?.toString(), it.person?.name?.toString()) }.orEmpty()
        val conversation = style?.conversationTitle?.toString()?.takeIf { it.isNotBlank() }
        val group = style?.isGroupConversation == true
        val label = runCatching {
            val pm = service.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault("")
        val reply = n.actions?.firstNotNullOfOrNull { action ->
            val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput } ?: return@firstNotNullOfOrNull null
            action.actionIntent?.let { Messages4ReplyHandle(it, input) }
        }
        val notice = Messages4Notice(
            key = sbn.key,
            app = sbn.packageName,
            appLabel = label,
            title = title,
            text = lines.lastOrNull { !it.text.isNullOrBlank() }?.text ?: text,
            conversation = conversation,
            sender = lines.lastOrNull { !it.text.isNullOrBlank() }?.sender,
            group = group,
            category = n.category,
            secret = n.visibility == Notification.VISIBILITY_SECRET,
            ongoing = sbn.isOngoing,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            own = sbn.packageName == service.packageName,
            at = sbn.postTime,
        )
        return Messages4Posted(notice, reply, lines)
    }
}
