package dev.hermeskotlin.android.push

import android.util.Log
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.BatterySaver
import dev.hermeskotlin.android.notify.BotNotifier
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.bots.BotMeta
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.inbox.InboxStore
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.push.PushGateway
import dev.hermeskotlin.core.push.NtfyClient
import dev.hermeskotlin.core.push.NtfyEvent
import dev.hermeskotlin.core.push.PushCrypto
import dev.hermeskotlin.core.push.PushDirection
import dev.hermeskotlin.core.push.PushGuard
import dev.hermeskotlin.core.push.PushMessage
import dev.hermeskotlin.core.notify3.cronRunNotifies
import dev.hermeskotlin.core.settings.NotificationMutes
import dev.hermeskotlin.core.settings.SettingsStore
import org.koin.core.context.GlobalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Listens on this phone's ntfy topic while "Notifications anywhere" is on, and turns what the gateway's
 * herald-push plugin sends into the same bot notifications the direct connection posts. Works off the
 * gateway's network: the topic is reached over the public internet. Nothing is shown unless its signature
 * verifies against a gateway key pinned at registration, it decrypts, and it is fresh and new. While Battery Saver is
 * on (and the user left "Run in Battery Saver" off) it doesn't listen; it reads what it missed when Battery Saver ends.
 */
class PushListener(
    private val store: PushStore,
    private val ntfy: NtfyClient,
    private val settings: SettingsStore,
    private val connection: GatewayConnection,
    private val visibility: AppVisibility,
    private val notifications: ChatNotifications,
    private val bots: BotNotifier,
    private val gateways: GatewayRepository,
    private val phoneTools: PhoneToolsBridge,
    private val inbox: InboxStore,
    private val saver: BatterySaver,
    /** A muted bot chat's message isn't told (ConnectNotify). */
    private val mutes: NotificationMutes? = runCatching { GlobalContext.get().getOrNull<NotificationMutes>() }.getOrNull(),
    /** push4: the official connector's pushes through Luna's relay, approvals, the profile list and the push log. */
    private val push4: dev.hermeskotlin.android.push4.Push4Push? = runCatching { GlobalContext.get().getOrNull<dev.hermeskotlin.android.push4.Push4Push>() }.getOrNull(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val guard = PushGuard(PushMessage.MAX_AGE_G2P_SECONDS) { System.currentTimeMillis() / 1000 }

    fun start() {
        scope.launch {
            withContext(Dispatchers.IO) { guard.remember(store.seen) }
            // Battery Saver pauses the stream, not the registration; the topic's backlog is read when it ends. A
            // UnifiedPush distributor the gateway posts to holds the connection instead: no stream of Luna's own.
            combine(settings.settings, store.changes, saver.paused, store.up.changes) { prefs, _, paused, _ ->
                prefs != null && !paused && (
                    (prefs.pushAnywhere && store.gateway() != null && !distributed(prefs)) ||
                        // push4: paired with the connector, whose relay posts to this topic unless a distributor holds it.
                        (prefs.push4.connectorPush && store.up.endpoint.value == null)
                    )
            }
                .distinctUntilChanged()
                .collectLatest { listen -> if (listen) listen() }
        }
        scope.launch {
            // The distributor picked in Settings, while Notifications anywhere is on: registered with, or left.
            settings.settings.map { prefs -> prefs?.takeIf { it.pushAnywhere || it.push4.connectorPush }?.pushDistributor?.takeIf { it.isNotBlank() } }
                .distinctUntilChanged()
                .collect { distributor ->
                    withContext(Dispatchers.IO) {
                        when {
                            distributor == null -> if (store.up.distributor != null) store.up.unregister()
                            distributor != store.up.distributor || store.up.endpoint.value == null -> store.up.register(distributor)
                        }
                    }
                }
        }
    }

    /** A distributor holds the push connection: picked, registered with, and taken by the gateway's plugin. */
    private fun distributed(prefs: dev.hermeskotlin.core.settings.AppSettings): Boolean =
        prefs.pushDistributor.isNotBlank() && store.up.distributor == prefs.pushDistributor && store.up.accepted

    /**
     * An envelope a UnifiedPush distributor handed over ([UnifiedPushReceiver]): opened and checked exactly as one
     * read from the ntfy stream. [done] runs once it's handled, so the receiver can let Android go.
     */
    fun receiveDistributed(body: ByteArray, done: () -> Unit) {
        scope.launch {
            try {
                guard.remember(withContext(Dispatchers.IO) { store.seen })
                val device = withContext(Dispatchers.IO) { store.device() }
                val text = body.decodeToString().takeIf { it.length <= NtfyClient.MAX_BODY } ?: return@launch
                receive(device, NtfyEvent(event = "message", topic = device.pushTopic, message = text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "distributed push dropped: ${e::class.simpleName}")
            } finally {
                done()
            }
        }
    }

    private suspend fun listen() {
        var failures = 0
        while (true) {
            val started = System.currentTimeMillis()
            try {
                // Inside the try: a keystore that stumbles for a moment is retried like a dropped stream.
                val device = withContext(Dispatchers.IO) { store.device() }
                ntfy.subscribe(device.server, device.pushTopic, store.sinceSeconds).collect { event -> receive(device, event) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The reason only (an HTTP status, a timeout): never the topic or a body.
                Log.w(TAG, "ntfy stream ended: ${e::class.simpleName} ${(e as? IllegalStateException)?.message.orEmpty()}")
            }
            // A stream that lived a while was fine; one that keeps dying backs off.
            failures = if (System.currentTimeMillis() - started > HEALTHY_MS) 0 else failures + 1
            delay(BACKOFF_MS[failures.coerceAtMost(BACKOFF_MS.lastIndex)])
        }
    }

    private suspend fun receive(device: PushStore.Device, event: NtfyEvent) {
        // push4: the relay's envelope of a connector push, which herald-push's keys don't open (Push4ConnectorAndroid.kt).
        if (event.message?.let { push4?.relay?.handle(it) } == true) {
            if (event.time > 0) store.sinceSeconds = event.time
            return
        }
        // Only the gateway Luna is signed in to may speak: not one it left, not one it never pinned. One look at
        // which that is, so what it says goes to the gateway that signed it even if the app switches meanwhile.
        val gateway = gateways.current()?.gatewayUrl
        val gatewayUrl = gateway?.value
        val signer = gatewayUrl?.let(store::pinned)
        val message = signer?.let { withContext(Dispatchers.Default) { open(device, event, it) } }
        if (event.time > 0) store.sinceSeconds = event.time
        if (message == null || !guard.accept(message)) return
        store.seen = guard.snapshot()
        // push4: a profile the user keeps off this phone says nothing; what's told goes into the push log.
        if (push4?.accept(message, gatewayUrl) == false) return
        when (message.type) {
            PushMessage.BOT_MESSAGE -> showBotMessage(message)
            PushMessage.PING -> notifications.postPushTest()
            // Only a nudge: the call itself is fetched over the authenticated socket.
            PushMessage.PHONE_REQUEST -> phoneTools.wake()
            // The agent calls: it rings now, from the push, even with no way to the gateway. One that comes late (a
            // backlog read after a restart) is past its time and doesn't ring.
            PushMessage.PHONE_CALL -> phoneTools.ring(message, gateway)
            PushMessage.CRON_RUN -> showCronRun(message, gatewayUrl)
            // [159]: a bot waits on an approval; answerable off-network when the user allowed it ([178]).
            PushMessage.APPROVAL -> if (!(visibility.visible.value && connection.state.value is ConnectionState.Connected)) push4?.showApproval(message, gatewayUrl)
        }
    }

    /**
     * A finished run of a job this phone follows: into the Inbox kept on the phone (so it reads offline), and a
     * notification when the user asked for one. In sight and connected, the Inbox shows it already.
     */
    private suspend fun showCronRun(message: PushMessage, url: String) {
        val run = InboxRun.from(message) ?: return
        // Into that gateway's Inbox, without moving the shared store there: the app may have switched meanwhile.
        val groups = inbox.receive(url, run)
        if (!message.notify) return
        // The job's own rule (Notify3Prefs.kt): it notifies only when its report says what the user waits for.
        if (settings.settings.value?.cronRunNotifies(run.bot, run.job, run.text) == false) return
        // In sight and connected, the Inbox shows it already. A failed run too: it is in the Inbox, and the app open.
        if (visibility.visible.value && connection.state.value is ConnectionState.Connected) return
        // The name the user gave the job on this phone, when they did.
        notifications.postCronRun(url, run.key, run.bot, run.job, groups.nameOf(run), run.text, run.failed)
    }

    /** The message inside [event], or null for anything that isn't a valid envelope signed by [gateway]. */
    private fun open(device: PushStore.Device, event: NtfyEvent, gateway: PushGateway): PushMessage? {
        val body = event.message?.takeIf { it.length <= NtfyClient.MAX_BODY } ?: return null
        val envelope = runCatching { PushCrypto.decodeEnvelope(body) }.getOrNull() ?: return null
        val signer = runCatching { PushCrypto.decodePublic(gateway.sigPub) }.getOrNull() ?: return null
        val plain = runCatching {
            PushCrypto.open(envelope, device.pushTopic, PushDirection.GatewayToPhone, device.enc.private, signer)
        }.getOrNull() ?: return null
        return runCatching { HermesJson.decodeFromString(PushMessage.serializer(), plain.decodeToString()) }.getOrNull()
    }

    private suspend fun showBotMessage(message: PushMessage) {
        val name = message.bot?.takeIf { BOT_NAME.matches(it) } ?: return
        val session = message.session?.takeIf { SESSION_ID.matches(it) } ?: return
        val text = message.text?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val prefs = settings.settings.first { it != null } ?: return
        if (!prefs.notifyReplies) return
        // In sight and connected, the app shows it already.
        if (visibility.visible.value && connection.state.value is ConnectionState.Connected) return
        val bot = bots.knownBot(name) ?: fallbackBot(name, message.label)
        if (bot.meta.hidden) return
        if (mutes?.muted(session, null) == true) return
        notifications.postBotMessage(bot, bots.picture(bot), session, text, viaPush = true)
    }

    private fun fallbackBot(name: String, label: String?): Bot {
        val title = label?.filter { !it.isISOControl() }?.trim()?.take(MAX_LABEL)?.takeIf { it.isNotEmpty() }
        return Bot(name = name, uiMeta = title?.let { JsonObject(mapOf(BotMeta.KEY to JsonObject(mapOf("title" to JsonPrimitive(it))))) })
    }

    private companion object {
        const val TAG = "PushListener"
        const val HEALTHY_MS = 60_000L
        const val MAX_LABEL = 64
        val BACKOFF_MS = longArrayOf(2_000, 5_000, 10_000, 30_000, 60_000)
        val BOT_NAME = Regex("^[A-Za-z0-9_.-]{1,64}$")
        val SESSION_ID = Regex("^[A-Za-z0-9_.:-]{1,128}$")
    }
}
