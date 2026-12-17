package dev.hermeskotlin.android.notify

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.SessionWatcher
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.notify3.Notify3Answer
import dev.hermeskotlin.core.notify3.Notify3KanbanApi
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.notify3.Notify3LocalTurns
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.wear.WatchRelay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Stop and Steer on the notification of a running turn ([ChatNotifications.turnActions]): the quiet ongoing one while
 * the open chat's turn runs, and the Android 16 Live Update for whichever chat it shows. Steer takes typed (or the
 * keyboard's voice-typed) words for the running turn, which reads them after its current step.
 */
class Notify3TurnActions(
    private val context: Context,
    private val host: ChatHost,
    private val watcher: SessionWatcher,
) {
    /** Adds the two actions to [builder] when [chat] (the open chat when null) has a turn running here. */
    fun add(builder: NotificationCompat.Builder, chat: String?) {
        val open = host.session.value?.state?.value
        val running = when {
            chat == null -> open?.running == true
            open?.storedSessionId == chat -> open.running
            else -> chat in watcher.chats.value
        }
        if (!running) return
        val id = chat ?: open?.storedSessionId.orEmpty()
        builder.addAction(0, context.getString(R.string.notify3_action_stop), broadcast(context, Notify3Actions.ACTION_STOP, id) {
            putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, id)
        })
        val input = RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT).setLabel(context.getString(R.string.notify3_steer_label)).build()
        builder.addAction(
            NotificationCompat.Action.Builder(
                0,
                context.getString(R.string.notify3_action_steer),
                broadcast(context, Notify3Actions.ACTION_STEER, id, mutable = true) { putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, id) },
            ).addRemoteInput(input).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build(),
        )
    }
}

/** A broadcast to [NotificationActionReceiver], which hands round 3's actions to [Notify3Actions]. */
internal fun broadcast(context: Context, action: String, key: String, mutable: Boolean = false, extras: Intent.() -> Unit = {}): PendingIntent {
    val intent = Intent(context, NotificationActionReceiver::class.java).setAction(action).apply(extras)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(context, (action + key).hashCode(), intent, flags)
}

/**
 * What round 3's notification buttons do, from [NotificationActionReceiver]: Stop and Steer a running turn, send a
 * queued prompt now or withdraw it, and answer a Kanban card's question.
 */
class Notify3Actions(
    private val context: Context,
    private val host: ChatHost,
    private val watcher: SessionWatcher,
    private val relay: WatchRelay,
    private val connection: GatewayConnection,
    private val kanban: Notify3KanbanApi,
    private val gate: Notify3Gate,
    private val answers: RequestAnswers,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    suspend fun handle(intent: Intent, text: String?) {
        val chat = intent.getStringExtra(NotificationActionReceiver.EXTRA_SESSION_ID).orEmpty()
        when (intent.action) {
            ACTION_STOP -> {
                answers.awaitConnection()
                val done = withTimeoutOrNull(BUDGET_MS) { stop(chat) }
                if (done != true) failed(chat, R.string.notify3_stop_failed)
            }
            ACTION_STEER -> {
                if (text.isNullOrEmpty()) return
                withContext(Dispatchers.Main) { Notify3LocalTurns.sent(chat, System.currentTimeMillis()) }
                answers.awaitConnection()
                val sent = scope.async { steer(chat, text) }
                if (withTimeoutOrNull(BUDGET_MS) { sent.await() } == false) failed(chat, R.string.notify3_steer_failed)
            }
            ACTION_QUEUED_SEND, ACTION_QUEUED_CANCEL -> {
                val key = intent.getStringExtra(EXTRA_KEY) ?: return
                val session = chatSession(chat) ?: return failed(chat, R.string.notification_chat_closed)
                answers.awaitConnection()
                val now = intent.action == ACTION_QUEUED_SEND
                val done = scope.async {
                    val taken = session.cancelQueued(key) ?: return@async false
                    // Withdrawn from the queue, then into the running turn (or as the next prompt if it just ended).
                    !now || session.steer(taken) != dev.hermeskotlin.core.chat.SendOutcome.NotSent
                }
                if (withTimeoutOrNull(BUDGET_MS) { done.await() } == false) {
                    failed(chat, if (now) R.string.notify3_queued_send_failed else R.string.notify3_queued_cancel_failed)
                }
            }
            ACTION_KANBAN_REPLY -> {
                if (text.isNullOrEmpty()) return
                val card = intent.getStringExtra(EXTRA_KEY) ?: return
                val gateway = intent.getStringExtra(EXTRA_GATEWAY)?.let(GatewayUrl::parseOrNull) ?: return
                val asked = intent.getStringExtra(EXTRA_MARK).orEmpty()
                val board = intent.getStringExtra(EXTRA_BOARD)
                val answer = scope.async { runCatching { kanban.answerOnce(gateway, card, asked, text, board) }.getOrDefault(Notify3Answer.Failed) }
                val outcome = withTimeoutOrNull(BUDGET_MS) { answer.await() } ?: Notify3Answer.Failed
                withContext(Dispatchers.Main) { kanbanAnswered(card, outcome) }
            }
        }
    }

    /** The open chat's session, or the watch's, when it's [chat] (or [chat] is blank, the open one). */
    private fun chatSession(chat: String): ChatSession? = listOfNotNull(host.session.value, relay.session.value)
        .firstOrNull { chat.isEmpty() || it.state.value.storedSessionId == chat }

    private suspend fun stop(chat: String): Boolean {
        chatSession(chat)?.let { session ->
            session.interrupt()
            return session.state.value.error == null || !session.state.value.running
        }
        // A chat followed without being open: straight to its live session.
        val watched = watcher.chats.value[chat] ?: return false
        val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return false
        return runCatching {
            client.request("session.interrupt", buildJsonObject {
                put("session_id", watched.runtimeId)
                if (client.sessionAuthority) watched.profile?.let { put("profile", it) }
            })
        }.isSuccess
    }

    private suspend fun steer(chat: String, text: String): Boolean {
        chatSession(chat)?.let { return it.steer(text) != dev.hermeskotlin.core.chat.SendOutcome.NotSent }
        val watched = watcher.chats.value[chat] ?: return false
        val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return false
        return try {
            client.request("session.steer", buildJsonObject {
                put("session_id", watched.runtimeId)
                put("text", text)
                if (client.sessionAuthority) watched.profile?.let { put("profile", it) }
            })
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun failed(chat: String, message: Int): Unit = withContext(Dispatchers.Main) {
        val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_SYSTEM)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.notification_send_failed))
            .setContentText(context.getString(message))
            .setAutoCancel(true)
            .setTimeoutAfter(FAILED_SHOWN_MS)
            .build()
        gate.post(Notify3Kind.Test, chat.ifEmpty { null }, Notify3Gate.SYSTEM_ID + 10, notification)
        Unit
    }

    /** The card's notification says how the answer went: sent (then gone), moved on meanwhile, or not sent. */
    private fun kanbanAnswered(card: String, outcome: Notify3Answer) {
        val words = when (outcome) {
            Notify3Answer.Sent -> R.string.notify3_kanban_sent
            Notify3Answer.MovedOn -> R.string.notify3_kanban_moved_on
            Notify3Answer.Failed -> R.string.notify3_kanban_failed
        }
        val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_KANBAN)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(words))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .apply { if (outcome == Notify3Answer.Sent) setTimeoutAfter(SENT_SHOWN_MS) }
            .build()
        gate.post(Notify3Kind.Test, card, Notify3Gate.KANBAN_ID, notification)
    }

    companion object {
        const val ACTION_STOP = "dev.hermeskotlin.action.N3_STOP"
        const val ACTION_STEER = "dev.hermeskotlin.action.N3_STEER"
        const val ACTION_QUEUED_SEND = "dev.hermeskotlin.action.N3_QUEUED_SEND"
        const val ACTION_QUEUED_CANCEL = "dev.hermeskotlin.action.N3_QUEUED_CANCEL"
        const val ACTION_KANBAN_REPLY = "dev.hermeskotlin.action.N3_KANBAN_REPLY"

        /** The actions [NotificationActionReceiver] hands here. */
        val ACTIONS: Set<String?> = setOf(ACTION_STOP, ACTION_STEER, ACTION_QUEUED_SEND, ACTION_QUEUED_CANCEL, ACTION_KANBAN_REPLY)

        const val EXTRA_KEY = "n3_key"
        const val EXTRA_GATEWAY = "n3_gateway"
        const val EXTRA_MARK = "n3_mark"
        const val EXTRA_BOARD = "n3_board"

        private const val BUDGET_MS = 4_000L
        private const val SENT_SHOWN_MS = 8_000L
        private const val FAILED_SHOWN_MS = 60_000L
    }
}

/**
 * A prompt queued behind a running turn, out of sight (Settings › Notifications › Queued prompts, off by default): one
 * notification per chat with the first one waiting, and Send now (into the running turn) and Cancel. It goes when the
 * queue empties, the chat changes, or Kyllene comes into sight.
 */
class Notify3QueuedNotifier(
    private val context: Context,
    private val host: ChatHost,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
    private val gate: Notify3Gate,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var shown: String? = null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun start() {
        scope.launch {
            combine(host.session, visibility.visible, settings.settings.map { it?.notifyQueuedPrompts == true }.distinctUntilChanged()) { session, visible, on ->
                Triple(session, visible, on)
            }.collectLatest { (session, visible, on) ->
                if (session == null || visible || !on) return@collectLatest clear()
                session.state.map { state ->
                    val waiting = state.messages.filterIsInstance<ChatMessage.User>().filter { it.queued && !it.hidden && it.admissionId != null }
                    Triple(state.storedSessionId, state.title, waiting.map { it.key to it.text })
                }.distinctUntilChanged().collect { (chat, title, waiting) ->
                    if (chat == null || waiting.isEmpty()) clear() else show(chat, title, waiting)
                }
            }
        }
    }

    private fun clear() {
        shown?.let { gate.cancel(it, Notify3Gate.QUEUED_ID) }
        shown = null
    }

    private fun show(chat: String, title: String?, waiting: List<Pair<String, String>>) {
        if (shown != null && shown != chat) clear()
        val (key, text) = waiting.first()
        val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_QUEUED)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.resources.getQuantityString(R.plurals.notify3_queued_title, waiting.size, waiting.size))
            .setContentText(text.take(MAX_TEXT))
            .setSubText(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(MAX_TEXT)))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(0, context.getString(R.string.notify3_action_send_now), broadcast(context, Notify3Actions.ACTION_QUEUED_SEND, key) {
                putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, chat)
                putExtra(Notify3Actions.EXTRA_KEY, key)
            })
            .addAction(0, context.getString(R.string.notify3_action_cancel_queued), broadcast(context, Notify3Actions.ACTION_QUEUED_CANCEL, key) {
                putExtra(NotificationActionReceiver.EXTRA_SESSION_ID, chat)
                putExtra(Notify3Actions.EXTRA_KEY, key)
            })
            .build()
        if (gate.post(Notify3Kind.Queued, chat, Notify3Gate.QUEUED_ID, notification)) shown = chat
    }

    private companion object {
        const val MAX_TEXT = 1_000
    }
}
