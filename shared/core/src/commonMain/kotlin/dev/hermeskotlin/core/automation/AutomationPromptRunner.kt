package dev.hermeskotlin.core.automation

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TurnOutcome
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What an automation (a Tasker action, after l3ad3r1's Hermes-Agent-Android plugin) asks Hermes: [text] as a prompt,
 * in a new chat on [profile] (null: the profile Kyllene is on), or in the stored chat [chatId] to go on with one.
 * [timeoutMs] is how long the reply is waited for; the turn itself goes on past it, and its reply lands in the chat.
 */
data class AutomationPrompt(
    val text: String,
    val profile: String? = null,
    val chatId: String? = null,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
        const val MIN_TIMEOUT_MS = 5_000L
        const val MAX_TIMEOUT_MS = 30 * 60_000L
    }
}

/** How an [AutomationPrompt] went, as the automation reads it: `%hermes_exit_code`. */
enum class AutomationExit(val code: Int) {
    /** Hermes answered: the reply is the result. */
    Ok(0),

    /** Not sent, or the turn failed: the result says why. */
    Failed(1),

    /** No reply within the time given: the turn may still finish, in its chat. */
    TimedOut(2),
}

/**
 * [text] is the reply (or why there's none); [chatId] the stored chat it ran in, to go on with; [gateway] and [profile]
 * where it ran, for reading the reply aloud in that gateway's voice.
 */
data class AutomationResult(
    val exit: AutomationExit,
    val text: String,
    val chatId: String? = null,
    val gateway: GatewayUrl? = null,
    val profile: String? = null,
)

/**
 * Runs prompts automations send in the background, over the app's own gateway connection and sign-in, each in its own
 * [ChatSession] (never the chat open in the app, which stays where it is). The chat is held as a side chat while the
 * turn runs, so its reply doesn't also ring as a notification: the automation has it.
 */
class AutomationPromptRunner(
    private val gateways: GatewayRepository,
    private val auth: AuthApi,
    private val profiles: ProfileStore,
    private val connection: GatewayConnection,
    private val sessions: SessionsApi,
    private val host: ChatHost,
    appScope: CoroutineScope,
    private val words: AutomationWords = AutomationWords.English,
) {
    private val scope = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))

    suspend fun run(prompt: AutomationPrompt): AutomationResult {
        val text = prompt.text.trim()
        if (text.isEmpty()) return AutomationResult(AutomationExit.Failed, words.nothingToSend)
        val saved = gateways.current()
        if (saved == null || !auth.hasStoredSession(saved.gatewayUrl) || connection.state.value is ConnectionState.SessionExpired) {
            return AutomationResult(AutomationExit.Failed, words.signedOut)
        }
        val gateway = saved.gatewayUrl
        val profile = prompt.profile?.trim()?.takeIf { it.isNotEmpty() } ?: profiles.get(gateway)
        val chatId = prompt.chatId?.trim()?.takeIf { it.isNotEmpty() }
        fun result(exit: AutomationExit, said: String, id: String? = chatId) = AutomationResult(exit, said, id, gateway, profile)

        connection.start(gateway)
        if (withTimeoutOrNull(CONNECT_MS) { connection.state.first { it is ConnectionState.Connected } } == null) {
            connection.retry()
            return result(AutomationExit.Failed, words.unreachable)
        }
        val sessionScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
        val session = ChatSession(gateway, chatId, null, connection, sessions, sessionScope, profile, startInstruction = host.startInstruction)
        session.start()
        var held: String? = null
        fun hold(id: String?) {
            if (id == null || id == held) return
            held?.let(host::releaseSideChat)
            held = id
            host.holdSideChat(id)
        }
        try {
            // A chat to go on with loads its history first; sent before it, the reply would be looked for among the old.
            if (chatId != null) withTimeoutOrNull(CONNECT_MS) { session.state.first { it.historyLoaded } }
            hold(chatId)
            val timeout = prompt.timeoutMs.coerceIn(AutomationPrompt.MIN_TIMEOUT_MS, AutomationPrompt.MAX_TIMEOUT_MS)
            var refused: String? = null
            val finished = withTimeoutOrNull(timeout) {
                if (!session.send(text)) {
                    refused = session.state.value.error ?: words.notSent
                    return@withTimeoutOrNull true
                }
                hold(session.state.value.storedSessionId)
                withTimeoutOrNull(TURN_START_MS) { session.state.first { it.running } }
                session.state.first { !it.running }
                true
            } == true
            val state = session.state.value
            hold(state.storedSessionId)
            val id = state.storedSessionId ?: chatId
            refused?.let { return result(AutomationExit.Failed, it, id) }
            // Still running when the time was up: the reply comes later, in the chat.
            if (!finished) return result(AutomationExit.TimedOut, words.timedOut(timeout / 1000), id)
            val reply = automationReplyAfter(state)
            return when {
                reply == null -> result(AutomationExit.Failed, state.error ?: words.noReply, id)
                reply.outcome == TurnOutcome.Error -> result(AutomationExit.Failed, reply.error ?: reply.text.ifBlank { words.failed }, id)
                else -> result(AutomationExit.Ok, reply.text, id)
            }
        } finally {
            withContext(NonCancellable) {
                session.stop()
                sessionScope.cancel()
                // Let go a little later: the watcher may still be about to see the turn end, which the automation has.
                held?.let { id ->
                    scope.launch {
                        delay(RELEASE_AFTER_MS)
                        host.releaseSideChat(id)
                    }
                }
            }
        }
    }

    private companion object {
        const val CONNECT_MS = 10_000L
        const val TURN_START_MS = 15_000L
        const val RELEASE_AFTER_MS = 30_000L
    }
}

/**
 * The reply to the last prompt in [state]: the last answer after it, found from the end, since the history reloads at
 * the turn's end and may then start at another row.
 */
fun automationReplyAfter(state: ChatState): ChatMessage.Assistant? {
    val prompt = state.messages.indexOfLast { it is ChatMessage.User }
    if (prompt < 0) return null
    return state.messages.drop(prompt + 1).lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant
}

/** What a run says when there's no reply, in the words the automation gets back. */
interface AutomationWords {
    val nothingToSend: String
    val signedOut: String
    val unreachable: String
    val notSent: String
    val noReply: String
    val failed: String
    fun timedOut(seconds: Long): String

    object English : AutomationWords {
        override val nothingToSend = "There was nothing to send."
        override val signedOut = "Kyllene isn't signed in to a gateway."
        override val unreachable = "Kyllene can't reach your gateway right now."
        override val notSent = "Couldn't send that."
        override val noReply = "Hermes didn't reply."
        override val failed = "The turn failed."
        override fun timedOut(seconds: Long) = "No reply within $seconds seconds. It will be in the chat when it's done."
    }
}
