package dev.hermeskotlin.android.messages4

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.messages4.Messages4NoticeFilter
import dev.hermeskotlin.core.messages4.Messages4Otp
import dev.hermeskotlin.core.messages4.Messages4Replies
import dev.hermeskotlin.core.messages4.Messages4Settings
import dev.hermeskotlin.core.models.HiddenTurnRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Suggested replies for other apps' messages (B5, after storm546's hermes-companion-app, MIT). For the apps the user
 * picked, while message text may reach the model (privacy mode off), Hermes reads each new message quietly in a hidden
 * throwaway chat and drafts a reply, a next step and a calendar event when the message sets one up. The draft shows as
 * Luna's notification; nothing goes through the app's own Reply until the user taps Send (or types their own under Edit),
 * with the phone unlocked. Group chats ask first ("Draft a reply?"). At most [Messages4Replies.DRAFTS_PER_HOUR] an hour.
 */
class Messages4ReplyDrafts(private val context: Context, private val koin: Koin) {
    private class Source(
        val key: String,
        val app: String,
        val appLabel: String,
        val sender: String,
        val message: String,
        val group: Boolean,
        val reply: Messages4ReplyHandle,
        val seen: Long = System.currentTimeMillis(),
    ) {
        @Volatile var gone = false
        @Volatile var suggestion: Messages4Replies.Suggestion? = null
    }

    private val sources = ConcurrentHashMap<String, Source>()
    private var starts = emptyList<Long>()
    private val alerts get() = koin.get<Messages4Alerts>()

    fun posted(own: Messages4Settings, posted: Messages4Posted) {
        // The text would reach the model: never while the user keeps it from the model.
        if (!own.replies || own.textPrivate) return
        val n = posted.notice
        if (Messages4NoticeFilter.drop(n, own.replyApps, own.blockWords) != null) return
        val incoming = Messages4Replies.extract(n.groupSummary, n.title, n.text, n.conversation, n.group, posted.lines) ?: return
        if (Messages4Replies.fromHermes(incoming.sender, n.conversation)) return
        val reply = posted.reply ?: return
        val old = sources[n.key]
        if (old != null && old.message == incoming.message) return
        val source = Source(n.key, n.app, n.appLabel.ifBlank { n.app }, incoming.sender, incoming.message, n.group, reply)
        sources[n.key] = source
        val day = System.currentTimeMillis() - LIFETIME_MS
        sources.values.removeAll { it.seen < day }
        while (sources.size > MAX_SOURCES) sources.values.minByOrNull { it.seen }?.let { sources.remove(it.key) }
        if (n.group) offer(source) else draft(source)
    }

    fun removed(key: String) {
        val source = sources[key] ?: return
        source.gone = true
        alerts.cancel(Messages4Alerts.TAG_REPLY, key.hashCode())
    }

    /** A group's message: asks before a draft is made. */
    private fun offer(source: Source) {
        val id = source.key.hashCode()
        alerts.show(
            Messages4Alerts.TAG_REPLY, id,
            alerts.builder(Messages4Alerts.CHANNEL_REPLIES, id)
                .setContentTitle(context.getString(R.string.m4_reply_offer, source.sender))
                .setSubText(source.appLabel)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.m4_reply_draft), action(Messages4ActionReceiver.DRAFT, source.key)).build())
                .build(),
        )
    }

    /** From the offer's Draft. */
    fun draft(key: String) {
        val source = sources[key] ?: return
        draft(source)
    }

    private fun draft(source: Source) {
        val now = System.currentTimeMillis()
        val ok = synchronized(this) { Messages4Replies.allowed(starts, now).also { starts = it.second }.first }
        if (!ok) return
        koin.get<CoroutineScope>().launch {
            val connection = koin.get<GatewayConnection>()
            // Only over a link that's up: a draft is worth nothing minutes late.
            if (connection.state.value !is ConnectionState.Connected) return@launch
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm", Locale.US))
            val prompt = Messages4Replies.prompt(source.appLabel, Messages4Replies.Incoming(source.sender, Messages4Otp.mask(source.message)), stamp)
            val result = runCatching { HiddenTurnRunner(connection).run(null, null, null, prompt, timeoutMs = DRAFT_MS) }.getOrNull() ?: return@launch
            if (result.text.isBlank() || source.gone || sources[source.key] !== source) return@launch
            val suggestion = Messages4Replies.suggestion(result.text)
            if (suggestion.reply.isBlank()) return@launch
            source.suggestion = suggestion
            show(source, suggestion)
        }
    }

    private fun show(source: Source, s: Messages4Replies.Suggestion) {
        val id = source.key.hashCode()
        val big = buildString {
            append(s.reply)
            if (s.next.isNotBlank()) append("\n\n").append(context.getString(R.string.m4_reply_next, s.next))
            s.event?.let { append("\n").append(context.getString(R.string.m4_reply_event, it.title, it.start.replace('T', ' '))) }
        }
        val edit = RemoteInput.Builder(Messages4ActionReceiver.KEY_TEXT).setLabel(context.getString(R.string.m4_reply_edit_hint)).build()
        val builder = alerts.builder(Messages4Alerts.CHANNEL_REPLIES, id)
            .setContentTitle(context.getString(R.string.m4_reply_title, source.sender))
            .setContentText(s.reply)
            .setSubText(source.appLabel)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.m4_reply_send), action(Messages4ActionReceiver.SEND, source.key)).setAuthenticationRequired(true).build())
            .addAction(
                NotificationCompat.Action.Builder(0, context.getString(R.string.m4_reply_edit), action(Messages4ActionReceiver.EDIT, source.key, mutable = true))
                    .addRemoteInput(edit).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build(),
            )
        s.event?.let { event -> calendarIntent(event, id)?.let { builder.addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.m4_reply_calendar), it).build()) } }
        alerts.show(Messages4Alerts.TAG_REPLY, id, builder.build())
    }

    /** Sends [typed] (from Edit) or the draft through the app's own Reply. False when it can't any more. */
    fun send(key: String, typed: String?): Boolean {
        val source = sources[key] ?: return false
        val text = typed?.trim()?.takeIf { it.isNotEmpty() } ?: source.suggestion?.reply ?: return false
        alerts.cancel(Messages4Alerts.TAG_REPLY, key.hashCode())
        if (source.gone) return false
        val fill = Intent()
        val results = Bundle().apply { putCharSequence(source.reply.input.resultKey, text) }
        android.app.RemoteInput.addResultsToIntent(arrayOf(source.reply.input), fill, results)
        val sent = runCatching { source.reply.intent.send(context, 0, fill) }.isSuccess
        sources.remove(key)
        return sent
    }

    private fun action(what: String, key: String, mutable: Boolean = false): PendingIntent = PendingIntent.getBroadcast(
        context, (what + key).hashCode(),
        Intent(context, Messages4ActionReceiver::class.java).setAction(what).putExtra(Messages4ActionReceiver.EXTRA_KEY, key),
        (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE) or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Opens the calendar app's new event, filled in: the user saves it there. */
    private fun calendarIntent(event: Messages4Replies.Event, id: Int): PendingIntent? {
        val zone = ZoneId.systemDefault()
        val begin = runCatching {
            if (event.allDay) LocalDate.parse(event.start).atStartOfDay(zone).toInstant().toEpochMilli()
            else LocalDateTime.parse(event.start).atZone(zone).toInstant().toEpochMilli()
        }.getOrNull() ?: return null
        val end = event.end.takeIf { it.isNotBlank() }?.let { e ->
            runCatching { if (e.length == 10) LocalDate.parse(e).atStartOfDay(zone).toInstant().toEpochMilli() else LocalDateTime.parse(e).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        }
        val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, event.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, event.allDay)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        end?.let { intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) }
        if (event.location.isNotBlank()) intent.putExtra(CalendarContract.Events.EVENT_LOCATION, event.location)
        return PendingIntent.getActivity(context, id + 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private companion object {
        const val LIFETIME_MS = 24 * 3_600_000L
        const val MAX_SOURCES = 100
        const val DRAFT_MS = 60_000L
    }
}

/** Taps on messages4's notifications: Send, Edit, Draft a reply, and the relay's Allow and Deny. */
class Messages4ActionReceiver : BroadcastReceiver(), KoinComponent {
    private val drafts: Messages4ReplyDrafts by inject()
    private val alerts: Messages4Alerts by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        when (intent.action) {
            SEND -> drafts.send(key, null)
            EDIT -> drafts.send(key, RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString())
            DRAFT -> {
                alerts.cancel(Messages4Alerts.TAG_REPLY, key.hashCode())
                drafts.draft(key)
            }
            ALLOW -> Messages4Questions.answer(key, true)
            DENY -> Messages4Questions.answer(key, false)
        }
    }

    companion object {
        const val SEND = "dev.hermeskotlin.android.messages4.SEND"
        const val EDIT = "dev.hermeskotlin.android.messages4.EDIT"
        const val DRAFT = "dev.hermeskotlin.android.messages4.DRAFT"
        const val ALLOW = "dev.hermeskotlin.android.messages4.ALLOW"
        const val DENY = "dev.hermeskotlin.android.messages4.DENY"
        const val EXTRA_KEY = "m4_key"
        const val EXTRA_ID = "m4_id"
        const val KEY_TEXT = "m4_text"
    }
}
