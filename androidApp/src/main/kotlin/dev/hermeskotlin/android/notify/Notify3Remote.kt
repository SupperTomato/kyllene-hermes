package dev.hermeskotlin.android.notify

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.SessionWatcher
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.push.NtfyClient
import dev.hermeskotlin.core.notify3.Notify3Card
import dev.hermeskotlin.core.notify3.Notify3CardAlert
import dev.hermeskotlin.core.notify3.Notify3HookEvent
import dev.hermeskotlin.core.notify3.Notify3KanbanApi
import dev.hermeskotlin.core.notify3.Notify3Kind
import dev.hermeskotlin.core.notify3.Notify3RecentKeys
import dev.hermeskotlin.core.notify3.notify3CardMark
import dev.hermeskotlin.core.notify3.notify3KanbanAlerts
import dev.hermeskotlin.core.notify3.notify3KanbanMarks
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.pushServerOrDefault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Kanban alerts (Settings › Notifications › Kanban, off by default): out of sight, with the gateway connected, the
 * board is looked at every few minutes (and at once when a shell hook says a card moved) and compared with the last
 * look. A bot asking the user (with Reply, which answers on the card once and moves it back to ready), a card that
 * stopped, and a card a bot finished are told; the first look after a start or a switch only records, and a gateway
 * without Kanban (404) is left alone.
 */
class Notify3KanbanWatch(
    private val context: Context,
    private val api: Notify3KanbanApi,
    private val connection: GatewayConnection,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
    private val gate: Notify3Gate,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private var seen: Map<String, String>? = null
    private var seenOn: GatewayUrl? = null

    fun start() {
        scope.launch {
            combine(
                settings.settings.map { it?.notifyKanban == true }.distinctUntilChanged(),
                connection.state.map { (it as? ConnectionState.Connected)?.gateway }.distinctUntilChanged(),
            ) { on, gateway -> gateway.takeIf { on } }.collectLatest { gateway ->
                if (gateway == null) return@collectLatest
                while (true) {
                    look(gateway)
                    delay(EVERY_MS)
                }
            }
        }
    }

    /** Looks now (a hook said a card moved); the regular looks go on. */
    fun lookNow() {
        val gateway = (connection.state.value as? ConnectionState.Connected)?.gateway ?: return
        if (settings.settings.value?.notifyKanban != true) return
        scope.launch { look(gateway) }
    }

    private suspend fun look(gateway: GatewayUrl) = lock.withLock {
        val cards = when (val read = api.cards(gateway)) {
            is ApiResult.Success -> read.value
            // No Kanban on this gateway, or it can't be read now: nothing to compare.
            else -> return@withLock
        }
        val before = seen.takeIf { seenOn == gateway }
        seen = notify3KanbanMarks(cards)
        seenOn = gateway
        // In sight, the board is the user's to look at; what changed is recorded, not told.
        if (visibility.visible.value) return@withLock
        notify3KanbanAlerts(before, cards).forEach { (card, alert) -> tell(gateway, card, alert) }
    }

    internal fun tell(gateway: GatewayUrl, card: Notify3Card, alert: Notify3CardAlert) {
        val title = context.getString(
            when (alert) {
                Notify3CardAlert.Asks -> R.string.notify3_kanban_asks
                Notify3CardAlert.Stopped -> R.string.notify3_kanban_stopped
                Notify3CardAlert.Finished -> R.string.notify3_kanban_finished
            },
            card.assignee?.takeIf { it.isNotBlank() } ?: context.getString(R.string.notify3_kanban_a_bot),
        )
        val said = (card.latestSummary ?: card.lastFailureError).orEmpty().trim().take(MAX_TEXT)
        val body = listOf(card.title, said).filter { it.isNotBlank() }.joinToString("\n\n")
        val builder = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_KANBAN)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(card.title.ifBlank { said })
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(if (alert == Notify3CardAlert.Asks) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openChat(context, card.sessionId, card.title))
        if (alert == Notify3CardAlert.Asks) {
            val input = RemoteInput.Builder(NotificationActionReceiver.KEY_TEXT).setLabel(context.getString(R.string.notify3_kanban_answer_label)).build()
            builder.addAction(
                NotificationCompat.Action.Builder(
                    0,
                    context.getString(R.string.notification_reply),
                    broadcast(context, Notify3Actions.ACTION_KANBAN_REPLY, card.id, mutable = true) {
                        putExtra(Notify3Actions.EXTRA_KEY, card.id)
                        putExtra(Notify3Actions.EXTRA_GATEWAY, gateway.value)
                        putExtra(Notify3Actions.EXTRA_MARK, notify3CardMark(card))
                    },
                ).addRemoteInput(input).setAllowGeneratedReplies(false).setAuthenticationRequired(true).build(),
            )
        }
        gate.post(Notify3Kind.Kanban, card.id, Notify3Gate.KANBAN_ID, builder.build())
    }

    private companion object {
        const val EVERY_MS = 5 * 60_000L
        const val MAX_TEXT = 600
    }
}

/**
 * Push through the gateway's shell hooks, with no plugin there (Settings › Notifications › Push through shell hooks):
 * the hooks post `{hook_event_name, profile, session_id | task_id}` to this phone's own ntfy topic, and the phone
 * reads the rest over its signed-in connection. A finished reply goes through [ReplyNotices] (muting and the Desktop
 * messages rule apply), an approval or a question says it waits and opens the chat, a Kanban card is read and told.
 * Nothing shows in sight with the gateway connected (the app tells it itself), nor twice (the socket may have told it).
 */
class Notify3HookListener(
    private val context: Context,
    private val ntfy: NtfyClient,
    private val settings: SettingsStore,
    private val connection: GatewayConnection,
    private val visibility: AppVisibility,
    private val gateways: GatewayRepository,
    private val sessions: SessionsApi,
    private val host: ChatHost,
    private val watcher: SessionWatcher,
    private val replies: ReplyNotices,
    private val kanban: Notify3KanbanApi,
    private val kanbanWatch: Notify3KanbanWatch,
    private val gate: Notify3Gate,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recent = Notify3RecentKeys()
    private var since: Long? = null

    fun start() {
        scope.launch {
            settings.settings.map { prefs -> prefs?.hookPushTopic?.takeIf { it.isNotBlank() }?.let { prefs.pushServerOrDefault() to it } }
                .distinctUntilChanged()
                .collectLatest { target -> if (target != null) listen(target.first, target.second) }
        }
    }

    private suspend fun listen(server: String, topic: String) {
        var failures = 0
        // What came while nothing listened isn't news: from now on.
        if (since == null) since = System.currentTimeMillis() / 1000
        while (true) {
            val started = System.currentTimeMillis()
            try {
                ntfy.subscribe(server, topic, since).collect { event ->
                    if (event.time > 0) since = event.time
                    Notify3HookEvent.parse(event.message.orEmpty())?.let { receive(it) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "hook stream ended: ${e::class.simpleName}")
            }
            failures = if (System.currentTimeMillis() - started > HEALTHY_MS) 0 else failures + 1
            delay(BACKOFF_MS[failures.coerceAtMost(BACKOFF_MS.lastIndex)])
        }
    }

    internal suspend fun receive(event: Notify3HookEvent) {
        if (!event.tellable) return
        val connected = connection.state.value as? ConnectionState.Connected
        if (visibility.visible.value && connected != null) return
        if (!recent.firstTime(event.dedupeKey, System.currentTimeMillis())) return
        val gateway = gateways.current()?.gatewayUrl ?: return
        val profile = event.profile.takeIf { it != "default" }
        when (event.kind) {
            Notify3HookEvent.Kind.TaskDone, Notify3HookEvent.Kind.TaskBlocked -> {
                if (settings.settings.value?.notifyKanban != true) return
                val card = (kanban.card(gateway, event.taskId, event.board) as? ApiResult.Success)?.value ?: return
                val alert = when {
                    card.status == "blocked" && card.blockKind == "needs_input" -> Notify3CardAlert.Asks
                    card.status == "blocked" -> Notify3CardAlert.Stopped
                    card.status == "done" -> Notify3CardAlert.Finished
                    else -> return
                }
                kanbanWatch.tell(gateway, card, alert)
            }
            Notify3HookEvent.Kind.Done -> {
                // The socket follows this chat and tells it itself.
                if (connected != null && (host.session.value?.state?.value?.storedSessionId == event.sessionId || event.sessionId in watcher.chats.value)) return
                if (settings.settings.value?.notifyReplies == false) return
                val page = (sessions.messages(gateway, event.sessionId, limit = 20, profile = profile) as? ApiResult.Success)?.value
                val reply = page?.messages?.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }?.text
                val title = (sessions.search(gateway, event.sessionId, limit = 1, profile = profile) as? ApiResult.Success)
                    ?.value?.firstOrNull { it.id == event.sessionId }?.title
                replies.post(event.sessionId, title, reply ?: context.getString(R.string.notification_finished), event.failed, profile)
            }
            Notify3HookEvent.Kind.Approval, Notify3HookEvent.Kind.Question -> {
                if (connected != null && event.sessionId in watcher.chats.value) return
                if (settings.settings.value?.notifyRequests == false) return
                val notification = NotificationCompat.Builder(context, Notify3Gate.CHANNEL_HOOKS)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setColor(ContextCompat.getColor(context, R.color.notification_accent))
                    .setContentTitle(context.getString(if (event.kind == Notify3HookEvent.Kind.Approval) R.string.notification_approve_title else R.string.notification_question_title))
                    .setContentText(context.getString(R.string.notify3_hook_open_to_answer))
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(openChat(context, event.sessionId, null))
                    .build()
                gate.post(Notify3Kind.Request, event.sessionId, Notify3Gate.HOOK_ID, notification)
            }
        }
    }

    private companion object {
        const val TAG = "Notify3Hooks"
        const val HEALTHY_MS = 60_000L
        val BACKOFF_MS = longArrayOf(2_000, 5_000, 10_000, 30_000, 60_000)
    }
}
