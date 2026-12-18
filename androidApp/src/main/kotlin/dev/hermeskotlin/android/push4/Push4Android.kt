package dev.hermeskotlin.android.push4

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.notify.Notify3Gate
import dev.hermeskotlin.android.push.PushStore
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.push.PushCrypto
import dev.hermeskotlin.core.push.PushMessage
import dev.hermeskotlin.core.push4.Push4LogEntry
import dev.hermeskotlin.core.push4.Push4OfflineAnswer
import dev.hermeskotlin.core.push4.Push4PushLog
import dev.hermeskotlin.core.push4.push4Proposals
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import org.koin.dsl.module
import java.net.HttpURLConnection
import java.net.URL

/** What [ChatNotifications] asks push4 about a bot's message: whether its profile may notify, and its buttons. */
interface Push4NoticeHook {
    fun blocks(profile: String?): Boolean
    fun botMessage(builder: NotificationCompat.Builder, bot: String, session: String, text: String, id: Int)
}

/**
 * push4 on the phone: herald-push's messages checked against the profile list and kept in the push log ([156],
 * [158]), its approval pushes told ([159]) and, when the user allowed it, answered off-network ([178]); the
 * connector's pushes through Luna's relay ([relay], R3-0-10).
 */
class Push4Push(
    private val context: Context,
    private val settings: SettingsStore,
    private val gate: Notify3Gate,
    private val log: Push4PushLog,
    private val connection: GatewayConnection,
    val relay: Push4ConnectorReceiver,
) : Push4NoticeHook {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The gateway shown now, which the socket's own notifications are about. */
    private fun currentGateway(): String? = (connection.state.value as? ConnectionState.Connected)?.gateway?.value

    override fun blocks(profile: String?): Boolean = settings.settings.value?.push4?.allows(currentGateway(), profile) == false

    override fun botMessage(builder: NotificationCompat.Builder, bot: String, session: String, text: String, id: Int) {
        val prefs = settings.settings.value ?: return
        if (!prefs.push4.proposalButtons) return
        val gateway = currentGateway() ?: return
        val number = push4Proposals(text).firstOrNull() ?: return
        Push4Actions.addProposalButtons(context, builder, gateway, bot, session, number, bot, id)
    }

    /** Whether herald-push's [message] for [gateway] may be told: its profile is allowed. Told ones go into the push log. */
    fun accept(message: PushMessage, gateway: String?): Boolean {
        val prefs = settings.settings.value ?: return true
        val profile = message.bot ?: message.profile
        if (!prefs.push4.allows(gateway, profile)) return false
        if (prefs.push4.pushLog && message.type != PushMessage.PING && message.type != PushMessage.PHONE_REQUEST) {
            val entry = Push4LogEntry(
                id = message.id,
                at = message.ts,
                gateway = gateway,
                source = "anywhere",
                kind = message.type,
                bot = profile,
                title = listOfNotNull(message.label, message.reason).joinToString(" · "),
                text = listOfNotNull(message.text, message.description, message.command, message.details).filter { it.isNotBlank() }.joinToString("\n\n"),
                session = message.session,
            )
            scope.launch { log.add(entry) }
        }
        return true
    }

    /** herald-push's approval push ([159]): what waits, a tap to its chat, and the answers when allowed off-network. */
    fun showApproval(message: PushMessage, gateway: String?) {
        val requestId = message.requestId ?: return
        if (!Push4OfflineAnswer.stillOpen(message.expires)) return
        val prefs = settings.settings.value ?: return
        val who = message.label?.takeIf { it.isNotBlank() } ?: message.bot ?: context.getString(R.string.push4_connector_title)
        val text = listOfNotNull(message.command, message.description).filter { it.isNotBlank() }.joinToString("\n\n")
            .ifBlank { context.getString(R.string.push4_connector_open) }
        val tag = "push4-approval:$requestId"
        val builder = NotificationCompat.Builder(context, Push4ConnectorReceiver.CHANNEL_ASKS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.push4_approval_title, who))
            .setContentText(message.command?.takeIf { it.isNotBlank() } ?: text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openChat(context, message.session, message.bot, tag))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        message.expires?.let { builder.setTimeoutAfter(((it - System.currentTimeMillis() / 1000) * 1000).coerceAtLeast(1_000)) }
        if (prefs.push4.offlineAnswers && gateway != null) {
            val choices = message.choices.filter { it in Push4OfflineAnswer.CHOICES }.ifEmpty { listOf("once", "deny") }
            choices.forEach { choice ->
                val label = when (choice) {
                    "once" -> R.string.push4_answer_once
                    "session" -> R.string.push4_answer_session
                    else -> R.string.push4_answer_deny
                }
                val intent = Intent(context, Push4ActionReceiver::class.java).setAction(Push4Actions.ACTION_OFFLINE_ANSWER)
                    .putExtra(Push4Actions.EXTRA_GATEWAY, gateway).putExtra(Push4Actions.EXTRA_REQUEST, requestId)
                    .putExtra(Push4Actions.EXTRA_CHOICE, choice).putExtra(Push4Actions.EXTRA_TAG, tag).putExtra(Push4Actions.EXTRA_ID, APPROVAL_ID)
                val pending = PendingIntent.getBroadcast(context, "$tag/$choice".hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                builder.addAction(NotificationCompat.Action.Builder(0, context.getString(label), pending).setAuthenticationRequired(true).build())
            }
        }
        gate.post(Notify3Kind.Request, tag, APPROVAL_ID, builder.build())
    }

    companion object {
        const val APPROVAL_ID = 402
        const val FAILED_ID = 403
    }
}

/** Opens Luna at [session]'s chat in [profile], or at its start. */
internal fun openChat(context: Context, session: String?, profile: String?, tag: String): PendingIntent {
    val intent = Intent(context, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    if (session != null) {
        intent.putExtra(ChatNotifications.EXTRA_OPEN_SESSION, session)
        profile?.let { intent.putExtra(ChatNotifications.EXTRA_OPEN_PROFILE, it) }
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    return PendingIntent.getActivity(context, tag.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** A button's work that didn't go through, said in its notification's place. */
object Push4Notices {
    fun failed(context: Context, tag: String?, id: Int, text: String) {
        val gate = runCatching { GlobalContext.get().get<Notify3Gate>() }.getOrNull() ?: return
        val notification = NotificationCompat.Builder(context, Push4ConnectorReceiver.CHANNEL_ASKS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.push4_action_failed_title))
            .setContentText(text)
            .setContentIntent(openChat(context, null, null, "push4-failed"))
            .setAutoCancel(true)
            .build()
        gate.post(Notify3Kind.System, tag, id, notification)
    }
}

/**
 * [178]: an approval answered from its push through herald-push's reply topic, sealed to the gateway and signed by
 * this phone ([Push4OfflineAnswer]). Only while the user allowed it in Settings, and only after an unlock (the
 * button asks for one).
 */
object Push4OfflineAnswers {
    suspend fun answerFrom(context: Context, intent: android.content.Intent) {
        val koin = GlobalContext.get()
        val tag = intent.getStringExtra(Push4Actions.EXTRA_TAG)
        val id = intent.getIntExtra(Push4Actions.EXTRA_ID, Push4Push.APPROVAL_ID)
        val prefs = koin.get<SettingsStore>().settings.value
        if (prefs?.push4?.offlineAnswers != true) return
        val gateway = intent.getStringExtra(Push4Actions.EXTRA_GATEWAY) ?: return
        val requestId = intent.getStringExtra(Push4Actions.EXTRA_REQUEST) ?: return
        val choice = intent.getStringExtra(Push4Actions.EXTRA_CHOICE)?.takeIf { it in Push4OfflineAnswer.CHOICES } ?: return
        val store = koin.get<PushStore>()
        val sent = withContext(Dispatchers.IO) {
            runCatching {
                val pinned = store.pinned(gateway) ?: error("not pinned")
                val device = store.device()
                val text = Push4OfflineAnswer.seal(requestId, choice, device.replyTopic, PushCrypto.decodePublic(pinned.encPub), device.sig.private)
                post("${device.server.trimEnd('/')}/${device.replyTopic}", text)
            }.getOrDefault(false)
        }
        if (sent) NotificationManagerCompat.from(context).cancel(tag, id)
        else Push4Notices.failed(context, tag, id, context.getString(R.string.push4_answer_failed))
    }

    private fun post(url: String, body: String): Boolean {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/plain")
            connection.outputStream.use { it.write(body.encodeToByteArray()) }
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }
}

/** push4's Android parts. In HermesApplication's module list. */
val push4AndroidModule = module {
    single { Push4ConnectorReceiver(androidContext(), get(), get(), get(), get(), get(), get()) }
    single { Push4Push(androidContext(), get(), get(), get(), get(), get()) }
    // Where the relay hands the connector's pushes: the UnifiedPush endpoint, else the ntfy topic Luna listens on.
    single<dev.hermeskotlin.core.push4.Push4RelayTarget> {
        val store = get<PushStore>()
        dev.hermeskotlin.core.push4.Push4RelayTarget {
            runCatching { store.up.endpoint.value ?: store.device().let { "${it.server.trimEnd('/')}/${it.pushTopic}" } }.getOrNull()
        }
    }
}

/** Once at start-up, after the notifiers: push4's channels, and its hooks in [ChatNotifications]. */
fun startPush4(koin: Koin) {
    val context = koin.get<Context>()
    Push4ConnectorReceiver.createChannels(context)
    koin.get<ChatNotifications>().push4 = koin.get<Push4Push>()
}
