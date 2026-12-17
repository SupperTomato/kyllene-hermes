package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.rpc.HandshakeRejectedException
import dev.hermeskotlin.core.rpc.RpcTransport
import dev.hermeskotlin.core.rpc.TransportClosedException
import dev.hermeskotlin.core.rpc.handshakeStatus
import dev.hermeskotlin.core.rpc.ticketProtocols
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.HttpHeaders
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** One line in the console's scrollback. */
data class ConsoleLine(val kind: Kind, val text: String) {
    enum class Kind { Input, Output, Error, Info }
}

/** A command the gateway holds until the user confirms it (it changes something), with the gateway's question. */
data class ConsoleConfirm(val command: String, val message: String)

data class ConsoleState(
    val phase: Phase = Phase.Closed,
    val lines: List<ConsoleLine> = emptyList(),
    val prompt: String = "hermes> ",
    /** A command is running; another can't be sent until it ends. */
    val running: Boolean = false,
    val confirm: ConsoleConfirm? = null,
    /** Why the console isn't open, when it closed or never opened. */
    val error: String? = null,
) {
    enum class Phase { Closed, Connecting, Open }
}

/**
 * The gateway's Hermes Console (`/api/console`, hermes_cli/web_routers/chat_ws.py): one `hermes …` command at a time
 * (`status`, `doctor`, `gateway status`, `logs`…), never shell syntax. A command that changes something comes back
 * as `confirm_required` and runs only once the user confirms it here. Frames are JSON both ways; this folds the
 * server's into a [ConsoleState].
 */
object ConsoleFrames {
    /** Scrollback kept, oldest dropped first. */
    const val MAX_LINES = 2_000

    fun command(line: String): String = buildJsonObject {
        put("type", "command")
        put("line", line)
    }.toString()

    fun confirm(command: String): String = buildJsonObject {
        put("type", "confirm")
        put("command", command)
    }.toString()

    val cancel: String = buildJsonObject { put("type", "cancel") }.toString()

    /** The state after the server's [frame]; an unreadable frame changes nothing. */
    fun reduce(state: ConsoleState, frame: String): ConsoleState {
        val obj = runCatching { AdminJson.parseToJsonElement(frame) as? JsonObject }.getOrNull() ?: return state
        fun field(name: String) = (obj[name] as? JsonPrimitive)?.contentOrNull
        val prompt = field("prompt")?.takeIf { it.isNotEmpty() } ?: state.prompt
        return when (field("type")) {
            "ready" -> state.copy(phase = ConsoleState.Phase.Open, prompt = prompt, error = null)
            "output" -> state.append(ConsoleLine.Kind.Output, field("data").orEmpty())
            "error" -> state.append(ConsoleLine.Kind.Error, field("message").orEmpty()).copy(prompt = prompt)
            "confirm_required" -> state.copy(
                confirm = field("command")?.let { ConsoleConfirm(it, field("message") ?: it) },
                prompt = prompt,
            )
            "clear" -> state.copy(lines = emptyList())
            "complete" -> when (field("status")) {
                // Held for the user: the confirm frame already came; the command isn't running.
                "confirm_required" -> state.copy(running = false, prompt = prompt)
                "cancelled" -> state.copy(running = false, confirm = null, prompt = prompt)
                    .append(ConsoleLine.Kind.Info, CANCELLED)
                "exit" -> state.copy(running = false, confirm = null, phase = ConsoleState.Phase.Closed)
                else -> state.copy(running = false, prompt = prompt)
            }
            else -> state
        }
    }

    /** The state once the user sends [line]: echoed, running, until the server's `complete`. */
    fun sent(state: ConsoleState, line: String): ConsoleState =
        state.append(ConsoleLine.Kind.Input, state.prompt + line).copy(running = true)

    private fun ConsoleState.append(kind: ConsoleLine.Kind, text: String): ConsoleState {
        if (text.isEmpty()) return this
        // CRLF from the gateway's captured output shows as one break.
        val added = text.replace("\r\n", "\n").trimEnd('\n').split('\n').map { ConsoleLine(kind, it) }
        return copy(lines = (lines + added).takeLast(MAX_LINES))
    }

    internal const val CANCELLED = "^C"
}

/**
 * One console socket at a time, opened with a single-use ticket in the subprotocol list (never in the URL), as the
 * gateway's other sockets are. [open] replaces any console still open.
 */
class GatewayConsole(
    private val auth: AuthApi,
    private val openSocket: suspend (url: GatewayUrl, profile: String?, ticket: String) -> RpcTransport,
) {
    private val _state = MutableStateFlow(ConsoleState())
    val state: StateFlow<ConsoleState> = _state.asStateFlow()

    private var transport: RpcTransport? = null
    private var reader: Job? = null

    fun open(scope: CoroutineScope, gateway: GatewayUrl, profile: String?) {
        close()
        _state.value = ConsoleState(phase = ConsoleState.Phase.Connecting)
        reader = scope.launch {
            val ticket = when (val minted = auth.mintWsTicket(gateway)) {
                is ApiResult.Success -> minted.value.ticket
                else -> return@launch fail(minted.errorMessage ?: "Couldn't open the console.")
            }
            val socket = try {
                openSocket(gateway, profile, ticket)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HandshakeRejectedException) {
                return@launch fail(if (e.status == 404) NOT_SUPPORTED else "The gateway refused the console (HTTP ${e.status}).")
            } catch (e: Exception) {
                return@launch fail(e.message ?: "Couldn't open the console.")
            }
            transport = socket
            try {
                socket.incoming.collect { frame -> _state.update { ConsoleFrames.reduce(it, frame) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TransportClosedException) {
                fail(closeReason(e.code, e.reason))
            } catch (e: Exception) {
                fail(e.message ?: "The console closed.")
            } finally {
                transport = null
            }
        }
    }

    suspend fun send(line: String) {
        val text = line.trim()
        val socket = transport ?: return
        if (text.isEmpty() || _state.value.running || _state.value.confirm != null) return
        _state.update { ConsoleFrames.sent(it, text) }
        socket.send(ConsoleFrames.command(text))
    }

    /** Runs the command the gateway held for confirmation. */
    suspend fun confirm() {
        val held = _state.value.confirm ?: return
        val socket = transport ?: return
        _state.update { it.copy(confirm = null, running = true) }
        socket.send(ConsoleFrames.confirm(held.command))
    }

    /** Stops the running command, or drops the one waiting for confirmation. */
    suspend fun cancel() {
        val socket = transport ?: return
        _state.update { it.copy(confirm = null) }
        socket.send(ConsoleFrames.cancel)
    }

    fun close() {
        reader?.cancel()
        reader = null
        val socket = transport
        transport = null
        if (socket != null) {
            CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { runCatching { socket.close() } }
        }
        _state.update { if (it.phase == ConsoleState.Phase.Closed) it else it.copy(phase = ConsoleState.Phase.Closed, running = false, confirm = null) }
    }

    private fun fail(message: String) {
        _state.update { it.copy(phase = ConsoleState.Phase.Closed, running = false, confirm = null, error = message) }
    }

    companion object {
        const val NOT_SUPPORTED = "This gateway has no console."

        /** The gateway's close codes for the console (`_ws_gate`), in the user's terms. */
        internal fun closeReason(code: Short?, reason: String?): String = when (code?.toInt()) {
            4404 -> "The gateway has its console turned off."
            4401 -> "The gateway didn't accept the sign-in for the console. Try again."
            4403, 4408 -> "The gateway doesn't allow the console from this device."
            1000, null -> reason ?: "The console closed."
            else -> reason ?: "The console closed (code $code)."
        }
    }
}

/** Opens `/api/console` for [profile] with [ticket] in the subprotocol list. */
suspend fun HttpClient.openConsoleSocket(url: GatewayUrl, profile: String?, ticket: String): RpcTransport {
    val session = try {
        webSocketSession(url.siblingSocketUrl("api/console")) {
            profile?.takeIf { it.isNotBlank() }?.let { parameter("profile", it) }
            header(HttpHeaders.SecWebSocketProtocol, ticketProtocols(ticket))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val status = handshakeStatus(e.message)
        throw if (status != null) HandshakeRejectedException(status, e) else e
    }
    return ConsoleSocket(session)
}

private class ConsoleSocket(private val session: DefaultClientWebSocketSession) : RpcTransport {
    override val incoming: Flow<String> = flow {
        for (frame in session.incoming) {
            if (frame is Frame.Text) emit(frame.readText())
        }
        val reason = runCatching { session.closeReason.await() }.getOrNull()
        throw TransportClosedException(reason?.code, reason?.message?.ifBlank { null })
    }

    override suspend fun send(text: String) = session.send(Frame.Text(text))

    override suspend fun close(code: Short, reason: String) = session.close(CloseReason(code, reason))
}
