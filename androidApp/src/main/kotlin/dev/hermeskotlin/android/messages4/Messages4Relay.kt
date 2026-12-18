package dev.hermeskotlin.android.messages4

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.messages4.RelayAnswer
import dev.hermeskotlin.core.messages4.RelayEvent
import dev.hermeskotlin.core.messages4.RelayPhone
import dev.hermeskotlin.core.messages4.SmsQuota
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.Koin
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.core.context.GlobalContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The relay on Android: Hermes through the relay's chat, texts through SmsManager, questions as notifications. */
internal class AndroidRelayPhone(private val context: Context, private val koin: Koin) : RelayPhone {
    override suspend fun ask(prompt: String): RelayAnswer = koin.get<Messages4Chats>().relay(prompt)

    override suspend fun text(to: String, body: String): Boolean? = Messages4SmsSender.send(context, to, body)

    override suspend fun allow(to: String, body: String): Boolean = Messages4Questions.ask(context, koin.get(), to, body)

    override fun tell(what: RelayEvent) = koin.get<Messages4Alerts>().relay(what)
}

/** Texts sent by Luna itself, with the radio's reports waited for. */
internal object Messages4SmsSender {
    /** True sent, false certainly not sent, null unknown. */
    suspend fun send(context: Context, to: String, body: String): Boolean? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return false
        val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java) else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        } ?: return false
        val parts = sms.divideMessage(body)
        val action = "${context.packageName}.m4.SMS_SENT." + UUID.randomUUID()
        val reports = Channel<Boolean>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                reports.trySend(resultCode == Activity.RESULT_OK)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val got = mutableListOf<Boolean>()
        try {
            val sent = ArrayList(parts.indices.map { i ->
                PendingIntent.getBroadcast(context, (action + i).hashCode(), Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
            })
            try {
                sms.sendMultipartTextMessage(to, null, parts, sent, null)
            } catch (e: Exception) {
                return false
            }
            withTimeoutOrNull(20_000L) {
                while (got.size < parts.size) {
                    val ok = reports.receive()
                    got += ok
                    if (!ok) break
                }
            }
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
        return when {
            got.size == parts.size && got.all { it } -> true
            got.any { !it } -> false
            else -> null
        }
    }
}

/**
 * The agent's own texts (`phone_compose` sending directly) count against the daily limit too: Tools3Compose calls this
 * with one line before it hands a text to Android. Throws when the limit is reached.
 */
object Messages4SmsLimit {
    suspend fun claim(id: String) {
        val koin = GlobalContext.getOrNull() ?: return
        val quota = koin.getOrNull<SmsQuota>() ?: return
        val limit = koin.getOrNull<SettingsStore>()?.settings?.value?.messages4?.smsDailyLimit ?: return
        val ok = quota.claim(id, limit)
        if (!ok) throw PhoneToolException("Luna has sent its $limit texts for today (the daily limit in Settings › Phone › Messages and notifications); none was sent.")
    }

    suspend fun release(id: String) {
        val quota = GlobalContext.getOrNull()?.getOrNull<SmsQuota>() ?: return
        quota.release(id)
    }
}

/** Questions the relay asks on the phone: may Hermes's reply go back by text? Allow needs the phone unlocked. */
internal object Messages4Questions {
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    suspend fun ask(context: Context, alerts: Messages4Alerts, to: String, body: String): Boolean {
        val key = UUID.randomUUID().toString()
        val answer = CompletableDeferred<Boolean>()
        waiting[key] = answer
        val id = key.hashCode()
        fun action(what: String) = PendingIntent.getBroadcast(
            context, (key + what).hashCode(),
            Intent(context, Messages4ActionReceiver::class.java).setAction(what).putExtra(Messages4ActionReceiver.EXTRA_KEY, key).putExtra(Messages4ActionReceiver.EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = context.getString(R.string.m4_relay_ask, to, body)
        alerts.show(
            Messages4Alerts.TAG_RELAY, id,
            alerts.builder(Messages4Alerts.CHANNEL_RELAY, id)
                .setContentTitle(context.getString(R.string.m4_relay_ask_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(false)
                .setOngoing(true)
                .addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.m4_relay_allow), action(Messages4ActionReceiver.ALLOW)).setAuthenticationRequired(true).build())
                .addAction(NotificationCompat.Action.Builder(0, context.getString(R.string.m4_relay_deny), action(Messages4ActionReceiver.DENY)).build())
                .build(),
        )
        return try {
            withTimeoutOrNull(ANSWER_MS) { answer.await() } == true
        } finally {
            waiting.remove(key)
            alerts.cancel(Messages4Alerts.TAG_RELAY, id)
        }
    }

    fun answer(key: String, allow: Boolean) {
        waiting[key]?.complete(allow)
    }

    private const val ANSWER_MS = 10 * 60_000L
}

/** Texts arriving, while the relay or a watch rule for texts is on (else this component is off and gets none). */
class Messages4SmsReceiver : BroadcastReceiver(), KoinComponent {
    private val events: Messages4Events by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull()?.filterNotNull().orEmpty()
        if (parts.isEmpty()) return
        // One text may come in several parts: joined per sender.
        val jobs = parts.groupBy { it.originatingAddress.orEmpty() }.filterKeys { it.isNotBlank() }.mapNotNull { (from, pieces) ->
            val body = pieces.joinToString("") { it.messageBody.orEmpty() }
            val at = pieces.minOf { it.timestampMillis }
            val id = "sms-" + (from + at + body).hashCode().toUInt().toString(16)
            events.sms(id, from, contactName(context, from), body, at)
        }
        if (jobs.isEmpty()) return
        // Held until each text is safely queued (the queue outlives the process) or checked against the rules.
        val pending = goAsync()
        val left = java.util.concurrent.atomic.AtomicInteger(jobs.size)
        jobs.forEach { job -> job.invokeOnCompletion { if (left.decrementAndGet() == 0) pending.finish() } }
    }

    private fun contactName(context: Context, number: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            val uri = android.net.Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(number))
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
