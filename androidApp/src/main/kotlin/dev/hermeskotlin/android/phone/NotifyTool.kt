package dev.hermeskotlin.android.phone

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.phone.NotifyRequest
import dev.hermeskotlin.core.phone.PhoneNotifyLimiter
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.parseNotifyArgs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.atomic.AtomicInteger

/**
 * `phone_notify`: a notification of the agent's own, apart from its replies, with a title and how urgent it is. Low
 * makes no sound; high pops up and gets through Do Not Disturb where Kyllene may manage it (as the phone tools'
 * questions do). Reply answers into the chat the agent sent it from. At most five an hour from one chat and thirty in
 * all ([PhoneNotifyLimiter]); the gateway's plugin keeps its own limits too.
 */
internal class NotifyTool(
    private val context: Context,
    private val chats: ChatTargets,
    private val limiter: PhoneNotifyLimiter = PhoneNotifyLimiter(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val manager = NotificationManagerCompat.from(context)
    private val system = context.getSystemService(NotificationManager::class.java)

    suspend fun run(args: JsonObject, session: String): JsonObject {
        val request = parseNotifyArgs(args)
        createChannels()
        val channel = channelFor(request.urgency)
        if (!manager.areNotificationsEnabled() || system?.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) {
            throw PhoneToolException("Kyllene's notifications for the agent are off on the phone, so nothing was shown.")
        }
        if (!synchronized(limiter) { limiter.allow(session, now()) }) {
            throw PhoneToolException("Too many notifications from the agent in the last hour; send a message in the chat instead.")
        }
        val target = if (request.reply) chats.of(session) else null
        val id = ids.incrementAndGet()
        post(id, request, channel, target)
        return buildJsonObject {
            put("shown", true)
            put("urgency", request.urgency.wire)
            put("reply", target != null)
            if (request.reply && target == null) {
                put("note", "Shown without Reply: this chat isn't open or followed on the phone.")
            }
        }
    }

    /** Made again each time, so a language change renames them. Urgent ones get past Do Not Disturb when allowed. */
    private fun createChannels() {
        val system = system ?: return
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_QUIET, context.getString(R.string.pt2_notify_channel_quiet), NotificationManager.IMPORTANCE_LOW),
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.pt2_notify_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.pt2_notify_channel_description)
            },
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_URGENT, context.getString(R.string.pt2_notify_channel_urgent), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.pt2_notify_channel_urgent_description)
                if (system.isNotificationPolicyAccessGranted) setBypassDnd(true)
            },
        )
    }

    @SuppressLint("MissingPermission") // Checked above; without it Android drops it.
    private fun post(id: Int, request: NotifyRequest, channel: String, target: ChatTarget?) {
        val launch = Intent(context, HeraldActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val open = PendingIntent.getActivity(context, id, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(request.title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSubText(target?.title?.takeIf { it.isNotBlank() })
            .setCategory(if (request.urgency == NotifyRequest.Urgency.High) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(
                when (request.urgency) {
                    NotifyRequest.Urgency.Low -> NotificationCompat.PRIORITY_LOW
                    NotifyRequest.Urgency.Normal -> NotificationCompat.PRIORITY_DEFAULT
                    NotifyRequest.Urgency.High -> NotificationCompat.PRIORITY_HIGH
                },
            )
        if (request.body.isNotEmpty()) builder.setContentText(request.body).setStyle(NotificationCompat.BigTextStyle().bigText(request.body))
        if (target != null) {
            val input = RemoteInput.Builder(KEY_TEXT).setLabel(context.getString(R.string.pt2_notify_reply_hint)).build()
            val reply = PendingIntent.getBroadcast(
                context, id,
                Intent(context, PhoneNotifyReplyReceiver::class.java)
                    .putExtra(EXTRA_ID, id)
                    .putExtra(EXTRA_GATEWAY, target.gateway)
                    .putExtra(EXTRA_PROFILE, target.profile)
                    .putExtra(EXTRA_SESSION, target.storedSessionId),
                // Mutable: Android writes the typed reply into it.
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.pt2_notify_reply), reply)
                    .addRemoteInput(input)
                    .setAllowGeneratedReplies(false)
                    .build(),
            )
        }
        manager.notify(TAG, id, builder.build())
    }

    private fun channelFor(urgency: NotifyRequest.Urgency) = when (urgency) {
        NotifyRequest.Urgency.Low -> CHANNEL_QUIET
        NotifyRequest.Urgency.Normal -> CHANNEL
        NotifyRequest.Urgency.High -> CHANNEL_URGENT
    }

    companion object {
        const val CHANNEL = "agent_notes"
        const val CHANNEL_QUIET = "agent_notes_quiet"
        const val CHANNEL_URGENT = "agent_notes_urgent"
        internal const val TAG = "agent_note"
        internal const val KEY_TEXT = "agent_note_reply"
        internal const val EXTRA_ID = "agent_note_id"
        internal const val EXTRA_GATEWAY = "agent_note_gateway"
        internal const val EXTRA_PROFILE = "agent_note_profile"
        internal const val EXTRA_SESSION = "agent_note_session"
        private val ids = AtomicInteger(0)
    }
}

/** Reply on an agent's notification: the words go to the chat it came from, open in Kyllene or not. */
class PhoneNotifyReplyReceiver : BroadcastReceiver(), KoinComponent {
    private val host: ChatHost by inject()
    private val connection: GatewayConnection by inject()
    private val gateways: GatewayRepository by inject()
    private val bots: BotsApi by inject()
    private val scope: CoroutineScope by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(NotifyTool.KEY_TEXT)?.toString()?.trim()
        val id = intent.getIntExtra(NotifyTool.EXTRA_ID, 0)
        val gateway = intent.getStringExtra(NotifyTool.EXTRA_GATEWAY)
        val session = intent.getStringExtra(NotifyTool.EXTRA_SESSION)
        if (text.isNullOrEmpty() || gateway == null || session == null) return
        val profile = intent.getStringExtra(NotifyTool.EXTRA_PROFILE)
        val pending = goAsync()
        scope.launch {
            try {
                val failed = withTimeoutOrNull(BUDGET_MS) { send(context, gateway, profile, session, text) } ?: context.getString(R.string.pt2_notify_reply_failed)
                val manager = NotificationManagerCompat.from(context)
                if (failed == null) {
                    manager.cancel(NotifyTool.TAG, id)
                } else {
                    // The same notification again, saying why, so the spinner Android shows stops.
                    @SuppressLint("MissingPermission")
                    fun repost() = manager.notify(
                        NotifyTool.TAG, id,
                        NotificationCompat.Builder(context, NotifyTool.CHANNEL)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(context.getString(R.string.pt2_notify_reply_not_sent))
                            .setContentText(failed)
                            .setAutoCancel(true)
                            .build(),
                    )
                    runCatching { repost() }
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** Null once sent, else why not. */
    private suspend fun send(context: Context, gateway: String, profile: String?, session: String, text: String): String? {
        if (gateways.current()?.gatewayUrl?.value != gateway) return context.getString(R.string.pt2_notify_reply_other_gateway)
        val open = host.session.value
        if (connection.state.value !is ConnectionState.Connected) {
            connection.retry()
            withTimeoutOrNull(CONNECT_MS) { connection.state.first { it is ConnectionState.Connected } } ?: return context.getString(R.string.pt2_notify_reply_no_reach)
        }
        if (open != null && open.state.value.storedSessionId == session && open.profile == profile) {
            return if (open.send(text)) null else open.state.value.error ?: context.getString(R.string.pt2_notify_reply_refused)
        }
        return try {
            bots.sendToChat(profile, session, text)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.pt2_notify_reply_refused)
        }
    }

    private companion object {
        const val BUDGET_MS = 40_000L
        const val CONNECT_MS = 20_000L
    }
}
