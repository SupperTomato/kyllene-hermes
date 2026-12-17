package dev.hermeskotlin.core.terminal

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.rpc.TransportClosedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Why a terminal isn't running, in the user's terms. */
enum class TerminalProblem {
    /** The gateway has no such terminal, or its host terminal is off. */
    NotSupported,

    /** The sign-in didn't open it. */
    SignIn,

    /** The gateway turned this device away. */
    Forbidden,

    /** The gateway couldn't be reached. */
    Unreachable,

    /** The gateway has its embedded chat (and so its terminals) turned off (4404). */
    Disabled,

    /** The program or shell ended. */
    Exited,

    /** The shell was gone when the tab came back (reaped after 15 minutes, or its profile was deleted). */
    Expired,

    /** The gateway already runs as many terminals as it allows. */
    Capacity,

    /** The program couldn't start; the gateway said why in the terminal. */
    Failed,

    /** Another viewer took this terminal over. */
    TakenOver,

    /** The terminal closed. */
    Closed,
}

data class TerminalSessionState(
    val phase: Phase = Phase.Idle,
    val problem: TerminalProblem? = null,
    /** HostShell: the shell's id, to attach to again after a drop. */
    val terminalId: String? = null,
    /** HostShell: the shell's name (`bash`, `zsh`…). */
    val shell: String? = null,
    /** The title the program set. */
    val title: String? = null,
    /** The emulator's [TerminalEmulator.version], for the view to redraw. */
    val version: Long = 0,
) {
    enum class Phase { Idle, Connecting, Open, Reconnecting, Ended }
}

/**
 * One terminal tab: its socket to the gateway, the [emulator] its output fills, and what the user types. A dropped
 * socket is dialled again (a host shell attaches to the same shell, which the gateway keeps; the TUI starts again
 * on its chat); a refusal or an ended program ends the tab. Input sent while it isn't open is dropped, as the
 * gateway's own web terminal does, so nothing typed lands later in a surprising place.
 */
class TerminalSession(
    val kind: TerminalKind,
    private val url: GatewayUrl,
    private val profile: String?,
    private val gateway: TerminalGateway,
    private val scope: CoroutineScope,
    /** Tui: the chat to resume. */
    val resume: String? = null,
    /** Typed once, when the shell first opens (a tmux tab's attach command). */
    private val startInput: String? = null,
    cols: Int = 80,
    rows: Int = 24,
    private val retryDelays: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 8_000),
) {
    val emulator = TerminalEmulator(cols, rows, respond = { send(it) })
    private val _state = MutableStateFlow(TerminalSessionState())
    val state: StateFlow<TerminalSessionState> = _state.asStateFlow()

    private var job: Job? = null
    private var socket: TerminalSocket? = null
    private var outbox: Channel<String>? = null
    private var closed = false

    /** Connects, once. Nothing connects before this. */
    fun start() {
        if (job != null || closed) return
        _state.update { it.copy(phase = TerminalSessionState.Phase.Connecting) }
        job = scope.launch { run() }
    }

    /** Sends [text] (keys, a paste) to the program; dropped while the terminal isn't open. */
    fun send(text: String) {
        if (text.isEmpty() || _state.value.phase != TerminalSessionState.Phase.Open) return
        outbox?.trySend(text)
    }

    /** The view's new size in cells: the emulator reflows and the gateway resizes the program's terminal. */
    fun resize(cols: Int, rows: Int) {
        if (cols == emulator.cols && rows == emulator.rows) return
        emulator.resize(cols, rows)
        bump()
        if (_state.value.phase == TerminalSessionState.Phase.Open) outbox?.trySend(TerminalGateway.resizeFrame(emulator.cols, emulator.rows))
    }

    /**
     * Ends the tab: its socket closes, and a host shell is ended on the gateway too (`action=close`) rather than left
     * for its 15 minutes. A tmux session the shell was attached to keeps running.
     */
    suspend fun close() {
        if (closed) return
        closed = true
        job?.cancel()
        job = null
        val open = socket
        socket = null
        outbox?.close()
        outbox = null
        val id = _state.value.terminalId
        _state.update { it.copy(phase = TerminalSessionState.Phase.Ended, problem = it.problem ?: TerminalProblem.Closed) }
        withContext(NonCancellable) {
            open?.let { runCatching { it.close() } }
            if (kind == TerminalKind.HostShell && id != null) {
                runCatching {
                    val closer = gateway.open(url, TerminalDial(kind, emulator.cols, emulator.rows, profile, attach = id, closeShell = true))
                    // The gateway answers with a closed notice and closes; read until it does.
                    runCatching { closer.incoming.collect { } }
                    runCatching { closer.close() }
                }
            }
        }
    }

    private suspend fun run() {
        var attempt = 0
        var opened = false
        var startSent = false
        while (!closed) {
            val how = TerminalDial(
                kind, emulator.cols, emulator.rows, profile,
                resume = resume,
                attach = if (kind == TerminalKind.HostShell) _state.value.terminalId else null,
            )
            val open = try {
                gateway.open(url, how)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TerminalRefusedException) {
                if (opened && e.reason == TerminalRefusal.Unreachable && attempt < retryDelays.size) {
                    _state.update { it.copy(phase = TerminalSessionState.Phase.Reconnecting) }
                    delay(retryDelays[attempt++])
                    continue
                }
                return end(e.reason.problem)
            }
            if (closed) {
                runCatching { open.close() }
                return
            }
            // A host shell's replay brings its output again, and the TUI starts over: draw it on a clean screen.
            if (opened) emulator.reset()
            opened = true
            socket = open
            val box = Channel<String>(Channel.UNLIMITED)
            outbox = box
            _state.update { it.copy(phase = TerminalSessionState.Phase.Open, problem = null) }
            val sender = scope.launch {
                try {
                    for (text in box) open.send(text)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The read loop sees the socket go.
                }
            }
            box.trySend(TerminalGateway.resizeFrame(emulator.cols, emulator.rows))
            if (!startSent && startInput != null) {
                box.trySend(startInput)
                startSent = true
            }
            val closedWith: TransportClosedException? = try {
                open.incoming.collect { frame ->
                    attempt = 0
                    onFrame(frame)
                }
                null
            } catch (e: CancellationException) {
                sender.cancel()
                throw e
            } catch (e: TransportClosedException) {
                e
            } catch (e: Exception) {
                TransportClosedException(null, e.message)
            }
            sender.cancel()
            box.close()
            if (outbox === box) outbox = null
            socket = null
            if (closed) return
            val outcome = closeOutcome(closedWith?.code, closedWith?.reason)
            if (outcome == null && attempt < retryDelays.size) {
                _state.update { it.copy(phase = TerminalSessionState.Phase.Reconnecting) }
                delay(retryDelays[attempt++])
                continue
            }
            return end(outcome ?: TerminalProblem.Unreachable)
        }
    }

    private fun onFrame(frame: TerminalFrame) {
        when (frame) {
            is TerminalFrame.Binary -> if (frame.bytes.isNotEmpty()) emulator.feed(frame.bytes)
            is TerminalFrame.Text -> {
                val text = frame.text
                if (text.startsWith(TerminalGateway.META_PREFIX)) {
                    onMeta(text.removePrefix(TerminalGateway.META_PREFIX))
                    return
                }
                // `/api/pty` announces a resumed chat as JSON; everything else is terminal text (a start failure).
                if (text.startsWith("{") && runCatching { (Json.parseToJsonElement(text) as? JsonObject)?.containsKey("type") }.getOrNull() == true) return
                emulator.feed(text)
            }
        }
        bump()
    }

    private fun onMeta(json: String) {
        val obj = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return
        fun field(name: String) = (obj[name] as? JsonPrimitive)?.contentOrNull
        if ((obj["closed"] as? JsonPrimitive)?.booleanOrNull == true) return
        _state.update { it.copy(terminalId = field("terminalId") ?: it.terminalId, shell = field("shell") ?: it.shell) }
    }

    private fun bump() {
        _state.update { it.copy(version = emulator.version, title = emulator.title) }
    }

    private fun end(problem: TerminalProblem) {
        _state.update { it.copy(phase = TerminalSessionState.Phase.Ended, problem = problem) }
    }

    companion object {
        /**
         * What a close from the gateway means (pty_session.py, chat_ws.py, web_host_terminal_sessions.py): a problem
         * that ends the tab, or null for a drop worth dialling again.
         */
        fun closeOutcome(code: Short?, reason: String?): TerminalProblem? = when (code?.toInt()) {
            4410 -> if (reason?.contains("expired", ignoreCase = true) == true) TerminalProblem.Expired else TerminalProblem.Exited
            4404 -> TerminalProblem.Disabled
            4401 -> TerminalProblem.SignIn
            4403, 4408 -> TerminalProblem.Forbidden
            4409 -> TerminalProblem.TakenOver
            1011 -> TerminalProblem.Failed
            1000 -> TerminalProblem.Closed
            1013 -> if (reason?.contains("capacity", ignoreCase = true) == true) TerminalProblem.Capacity else null
            else -> null
        }
    }
}

private val TerminalRefusal.problem: TerminalProblem
    get() = when (this) {
        TerminalRefusal.NotSupported -> TerminalProblem.NotSupported
        TerminalRefusal.SignIn -> TerminalProblem.SignIn
        TerminalRefusal.Forbidden -> TerminalProblem.Forbidden
        TerminalRefusal.Unreachable -> TerminalProblem.Unreachable
    }
