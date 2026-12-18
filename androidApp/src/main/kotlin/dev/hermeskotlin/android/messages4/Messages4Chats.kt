package dev.hermeskotlin.android.messages4

import dev.hermeskotlin.core.automation.AutomationExit
import dev.hermeskotlin.core.automation.AutomationPrompt
import dev.hermeskotlin.core.automation.AutomationPromptRunner
import dev.hermeskotlin.core.automation.AutomationResult
import dev.hermeskotlin.core.automation.AutomationWords
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.messages4.ForwardResult
import dev.hermeskotlin.core.messages4.ForwardSink
import dev.hermeskotlin.core.messages4.RelayAnswer
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.Koin

/**
 * The chats messages4 talks to Hermes in: one for forwarded notifications and one for texts from the trusted number,
 * each made the first time and kept (per gateway) so the agent sees what came before; and the chat a watch rule was
 * added from, for a rule that tells the agent. Runs over the app's own connection, as automations do.
 */
class Messages4Chats(private val koin: Koin) {
    private val store get() = koin.get<KeyValueStore>()

    private fun runner() = AutomationPromptRunner(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get())

    /** Runs [text] in the chat kept as [slot], on [profile] (null: the one Luna is on), waiting up to [timeoutMs]. */
    suspend fun run(slot: String, text: String, profile: String?, timeoutMs: Long): AutomationResult {
        val key = KEY + slot
        val gateway = koin.get<GatewayRepository>().current()?.gatewayUrl?.value
        val saved = store.get(key)?.split('\n')
        val chatId = saved?.takeIf { it.size == 3 && it[0] == gateway && (profile == null || it[1] == profile) }?.get(2)?.takeIf { it.isNotBlank() }
        val result = runner().run(AutomationPrompt(text, profile, chatId, timeoutMs))
        val id = result.chatId
        val at = result.gateway?.value
        if (id != null && at != null) runCatching { store.put(key, listOf(at, result.profile.orEmpty(), id).joinToString("\n")) }
        return result
    }

    /** Where forwarded notifications go: their own chat, on the profile Settings names. */
    fun forwardSink(): ForwardSink = ForwardSink { text ->
        val own = koin.get<SettingsStore>().messages4()
        forwardResult(run(FORWARD, text, own?.forwardProfile, FORWARD_WAIT_MS))
    }

    /** Hands a relayed text to Hermes in the relay's chat and waits for the finished reply. */
    suspend fun relay(prompt: String): RelayAnswer = relayAnswer(run(RELAY, prompt, null, RELAY_WAIT_MS))

    /** Sends [text] to the stored chat [chatId] on [gateway] as the user: null once sent, else why not. */
    suspend fun tell(gateway: String, profile: String?, chatId: String, text: String): String? {
        val gateways = koin.get<GatewayRepository>()
        val connection = koin.get<GatewayConnection>()
        val current = gateways.current()?.gatewayUrl
        if (current?.value != gateway) return "another gateway"
        val open = koin.get<ChatHost>().session.value
        if (connection.state.value !is ConnectionState.Connected) {
            connection.start(current)
            connection.retry()
            withTimeoutOrNull(CONNECT_MS) { connection.state.first { it is ConnectionState.Connected } } ?: return "no connection"
        }
        if (open != null && open.state.value.storedSessionId == chatId && open.profile == profile) {
            return if (open.send(text)) null else open.state.value.error ?: "not accepted"
        }
        return try {
            koin.get<BotsApi>().sendToChat(profile, chatId, text)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "refused"
        }
    }

    companion object {
        private const val KEY = "messages4.chat."
        const val FORWARD = "forward"
        const val RELAY = "relay"
        const val FORWARD_WAIT_MS = 45_000L
        const val RELAY_WAIT_MS = 10 * 60_000L
        const val CONNECT_MS = 20_000L

        /** Before anything was sent: the gateway wasn't reachable, or Luna isn't signed in. */
        private fun neverSent(result: AutomationResult): Boolean {
            val words = AutomationWords.English
            return result.exit == AutomationExit.Failed && result.text in setOf(words.signedOut, words.unreachable, words.nothingToSend)
        }

        fun forwardResult(result: AutomationResult): ForwardResult = when {
            result.exit == AutomationExit.Ok -> ForwardResult.Delivered
            neverSent(result) -> ForwardResult.NotDelivered
            // Sent, and the turn still runs or failed after it had the notifications.
            result.chatId != null -> ForwardResult.Delivered
            else -> ForwardResult.Unknown
        }

        fun relayAnswer(result: AutomationResult): RelayAnswer = when {
            result.exit == AutomationExit.Ok && result.text.isNotBlank() -> RelayAnswer.Reply(result.text)
            neverSent(result) -> RelayAnswer.NotSent(result.text)
            else -> RelayAnswer.Unknown(result.text)
        }
    }
}
