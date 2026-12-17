package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.SendOutcome
import dev.hermeskotlin.core.chat.VoiceLiveTurn
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.sessions.SessionsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * One Hermes task a live call started in a chat of its own (R3-14-1, R3-13-3): a new session on the call's gateway and
 * profile, held as a side chat while the call runs so its reply doesn't ring as well.
 */
interface LiveTaskChat {
    val state: StateFlow<ChatState>

    /** Sends [text] as a GPT-Live delegation with the spoken exchange [context]. */
    suspend fun send(text: String, context: String): SendOutcome

    /** Slips [text] into the running turn; never sent as a new prompt when that's refused. */
    suspend fun steer(text: String): SendOutcome

    /** Stops the running turn. */
    suspend fun stop()

    /** The call is over: the chat is let go (its turn goes on on the gateway, and its reply notifies as any chat's). */
    fun close()
}

/** Opens [LiveTaskChat]s; null where none can be. */
fun interface LiveTaskChats {
    fun open(gateway: GatewayUrl, profile: String?): LiveTaskChat?
}

/** [LiveTaskChats] over the app's own connection, each task a new [ChatSession] like an automation's. */
class GatewayLiveTaskChats(
    private val connection: GatewayConnection,
    private val sessions: SessionsApi,
    private val host: ChatHost,
    private val appScope: CoroutineScope,
) : LiveTaskChats {
    override fun open(gateway: GatewayUrl, profile: String?): LiveTaskChat {
        val scope = CoroutineScope(appScope.coroutineContext + SupervisorJob(appScope.coroutineContext[Job]))
        val session = ChatSession(gateway, null, null, connection, sessions, scope, profile, startInstruction = host.startInstruction)
        session.start()
        return SessionLiveTaskChat(session, scope, host, appScope)
    }
}

private class SessionLiveTaskChat(
    private val session: ChatSession,
    private val scope: CoroutineScope,
    private val host: ChatHost,
    private val appScope: CoroutineScope,
) : LiveTaskChat {
    private var held: String? = null
    override val state: StateFlow<ChatState> get() = session.state

    override suspend fun send(text: String, context: String): SendOutcome {
        val sent = session.submit(text, voiceLive = VoiceLiveTurn(context))
        session.state.value.storedSessionId?.let { id ->
            if (held == null) {
                held = id
                host.holdSideChat(id)
            }
        }
        return sent
    }

    override suspend fun steer(text: String): SendOutcome = session.steer(text, fallbackToPrompt = false)

    override suspend fun stop() {
        session.interrupt()
    }

    override fun close() {
        session.stop()
        scope.cancel()
        val id = held ?: return
        held = null
        // A little later: the watcher may still be about to see the turn end, which the call already had.
        appScope.launch {
            delay(RELEASE_AFTER_MS)
            host.releaseSideChat(id)
        }
    }

    private companion object {
        const val RELEASE_AFTER_MS = 5_000L
    }
}
