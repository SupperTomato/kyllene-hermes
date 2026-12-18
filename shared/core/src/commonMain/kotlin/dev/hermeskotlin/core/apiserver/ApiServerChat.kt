package dev.hermeskotlin.core.apiserver

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One line of an API-server chat as the page draws it. */
data class ApiServerLine(
    val id: Long,
    val role: Role,
    val text: String,
    /** Still being written. */
    val streaming: Boolean = false,
    /** The tools this reply ran, by name, in order; [failedTools] those that failed. */
    val tools: List<String> = emptyList(),
    val failedTools: Set<Int> = emptySet(),
    /** The turn was stopped, or the server ended it without finishing. */
    val cut: Boolean = false,
) {
    enum class Role { User, Assistant }
}

/** An approval the agent waits on, answered with [ApiServerChat.answer]. */
data class ApiServerApproval(val runId: String, val requestId: String?, val command: String, val description: String, val choices: List<String>)

data class ApiServerChatState(
    val lines: List<ApiServerLine> = emptyList(),
    val busy: Boolean = false,
    /** What the agent is thinking, while it thinks; cleared once it writes. */
    val thinking: String? = null,
    val status: String? = null,
    val approval: ApiServerApproval? = null,
    val error: String? = null,
    /** The kept chat the next turn continues (Runs), shown in Chats; null for a new one. */
    val sessionId: String? = null,
)

/**
 * A chat with an API server: each turn goes the best way its capabilities allow ([apiServerTransport]): as a run, whose
 * approvals and Stop the page offers, continuing the server's own session; as a Responses turn chained by
 * `previous_response_id`; or as chat completions with the chat so far. [scope] runs the turns.
 */
class ApiServerChat(
    private val client: ApiServerClient,
    private val access: ApiServerAccess,
    val transport: ApiServerTransport,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(ApiServerChatState())
    val state: StateFlow<ApiServerChatState> = _state.asStateFlow()

    private var nextId = 1L
    private var turn: Job? = null
    private var runId: String? = null
    private var previousResponseId: String? = null

    /** Sends [text] as the next turn; nothing while one is under way. */
    fun send(text: String) {
        val input = text.trim()
        if (input.isEmpty() || _state.value.busy) return
        val user = ApiServerLine(nextId++, ApiServerLine.Role.User, input)
        val reply = ApiServerLine(nextId++, ApiServerLine.Role.Assistant, "", streaming = true)
        val history = (_state.value.lines + user).map { ApiServerMessage(if (it.role == ApiServerLine.Role.User) "user" else "assistant", it.text) }
        _state.update { it.copy(lines = it.lines + user + reply, busy = true, error = null, status = null, thinking = null, approval = null) }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val sessionBefore = _state.value.sessionId
                val events: Flow<ApiServerEvent> = when (transport) {
                    ApiServerTransport.Runs -> client.run(access, input, sessionBefore) { runId = it }
                    ApiServerTransport.Responses -> client.respond(access, input, previousResponseId)
                    ApiServerTransport.ChatCompletions -> client.complete(access, history)
                }
                events.collect { apply(reply.id, it) }
                // A run's first turn starts the session the next ones continue.
                val run = runId
                if (transport == ApiServerTransport.Runs && sessionBefore == null && run != null) {
                    val session = runCatching { client.runSession(access, run) }.getOrNull() ?: run
                    _state.update { it.copy(sessionId = session) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(reply.id, e.message ?: "The API server couldn’t be reached.")
            } finally {
                finish(reply.id)
            }
        }
        turn = job
        job.start()
    }

    /** Stops the turn under way: the server stops a run; other turns just stop being read. */
    fun stop() {
        val run = runId
        val job = turn ?: return
        scope.launch {
            if (transport == ApiServerTransport.Runs && run != null) client.stop(access, run)
            job.cancel()
            _state.update { s -> s.copy(lines = s.lines.map { if (it.streaming) it.copy(streaming = false, cut = true) else it }) }
        }
    }

    /** Answers the approval the agent waits on with [choice]. */
    fun answer(choice: String) {
        val approval = _state.value.approval ?: return
        _state.update { it.copy(approval = null) }
        scope.launch {
            try {
                client.answer(access, approval.runId, approval.requestId, choice)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message, approval = approval) }
            }
        }
    }

    /** Starts over: the next turn begins a new chat on the server. */
    fun newChat() {
        turn?.cancel()
        previousResponseId = null
        runId = null
        _state.value = ApiServerChatState()
    }

    /** Opens a chat the server keeps ([ApiServerClient.sessions]), so the next run continues it. */
    fun open(sessionId: String, messages: List<ApiServerMessage>) {
        turn?.cancel()
        previousResponseId = null
        runId = null
        _state.value = ApiServerChatState(
            lines = messages.map { ApiServerLine(nextId++, if (it.role == "user") ApiServerLine.Role.User else ApiServerLine.Role.Assistant, it.text) },
            sessionId = sessionId,
        )
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun apply(replyId: Long, event: ApiServerEvent) {
        when (event) {
            is ApiServerEvent.Text -> edit(replyId) { it.copy(text = it.text + event.delta) }.also { _state.update { s -> s.copy(thinking = null, status = null) } }
            is ApiServerEvent.Reasoning -> _state.update { it.copy(thinking = ((it.thinking ?: "") + event.delta).takeLast(THINKING_CHARS)) }
            is ApiServerEvent.ToolStarted -> edit(replyId) { it.copy(tools = it.tools + event.name.ifBlank { "tool" }) }
            is ApiServerEvent.ToolDone -> if (event.failed) edit(replyId) { line ->
                val at = line.tools.lastIndexOf(event.name.ifBlank { "tool" })
                if (at < 0) line else line.copy(failedTools = line.failedTools + at)
            }
            is ApiServerEvent.Approval -> runId?.let { run ->
                _state.update { it.copy(approval = ApiServerApproval(run, event.requestId, event.command, event.description, event.choices)) }
            }
            is ApiServerEvent.Status -> _state.update { it.copy(status = event.text) }
            is ApiServerEvent.Done -> {
                if (event.responseId != null) previousResponseId = event.responseId
                edit(replyId) { line ->
                    // The terminal event's whole reply wins when the deltas missed some (a replay, a slow start).
                    val text = event.output?.takeIf { it.length > line.text.length } ?: line.text
                    line.copy(text = text, streaming = false, cut = event.cancelled)
                }
            }
            is ApiServerEvent.Failed -> fail(replyId, event.message)
        }
    }

    private fun fail(replyId: Long, message: String) {
        _state.update { s ->
            val line = s.lines.firstOrNull { it.id == replyId }
            // An empty reply goes; one cut short stays, marked.
            val lines = if (line != null && line.text.isEmpty() && line.tools.isEmpty()) s.lines.filterNot { it.id == replyId }
            else s.lines.map { if (it.id == replyId) it.copy(streaming = false, cut = true) else it }
            s.copy(lines = lines, error = message)
        }
    }

    private fun finish(replyId: Long) {
        runId = null
        _state.update { s ->
            s.copy(
                busy = false, thinking = null, status = null, approval = null,
                lines = s.lines.mapNotNull { line ->
                    if (line.id != replyId || !line.streaming) line
                    else if (line.text.isEmpty() && line.tools.isEmpty()) null
                    else line.copy(streaming = false)
                },
            )
        }
    }

    private fun edit(replyId: Long, change: (ApiServerLine) -> ApiServerLine) =
        _state.update { s -> s.copy(lines = s.lines.map { if (it.id == replyId) change(it) else it }) }

    private companion object {
        const val THINKING_CHARS = 600
    }
}
