package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Gateway and turn status inside the chat (round 3, gateway-events): what the gateway says about the running turn and
 * the chat's live session beyond the reply itself. One field of [ChatState] ([ChatState.gev]), folded from the live
 * events by [withGevEvent] and from `session.resume` by [gevWithSnapshot]; ChatSession calls both with a line each.
 * Event names and payloads: hermes-agent `tui_gateway/contracts/events.py`.
 */
data class GevState(
    /**
     * When the last event that shows the turn moving arrived (epoch ms), for the stalled-turn notice. Spinner frames and
     * the provider's "still waiting" lines don't count: they come while the model call hangs.
     */
    val lastActivityAtMillis: Long? = null,
    /** The mixture-of-agents call of the running turn, while it runs (`moa.*`). */
    val moa: GevMoa? = null,
    /** Output the agent's background processes stream (`agent.terminal.output`, `terminal.close`), newest last. */
    val processes: List<GevProcessOutput> = emptyList(),
    /** A deferred resume loading the chat's history (`session.resume_progress`); null once done. */
    val resumeProgress: GevResumeProgress? = null,
    /** The gateway reclaimed this chat's live session (`session.reclaimed`). */
    val reclaim: GevReclaim? = null,
    /** The profile's provider key failed its probe (`credential_warning` of `session.info`). */
    val credentialWarning: String? = null,
    /** Prompts whose turn a gateway restart lost (session authority `pending` rows with status `unknown`). */
    val lostTurns: List<GevLostTurn> = emptyList(),
    /** The session authority holds the queued prompts after a Stop (`queue_held`), and how many wait. */
    val queueHeld: Boolean = false,
    val heldCount: Int = 0,
    /** The turn stopped while the link was down and its reply looks unfinished; offered to pick it back up. */
    val interrupted: GevInterruptedTurn? = null,
    /** The agent asks for the in-app terminal's text (`terminal.read`), oldest first. */
    val terminalReads: List<GevTerminalRead> = emptyList(),
    /** The last turn failed on a usage limit that names when it lifts. */
    val limitHit: GevLimitHit? = null,
)

/** A mixture-of-agents call: reference models answering ([refsDone] of [refsTotal]), then the [aggregator]. */
data class GevMoa(
    val label: String? = null,
    val refsDone: Int? = null,
    val refsTotal: Int? = null,
    /** The phase the gateway names (`aggregator` once the references are in). */
    val phase: String? = null,
    val aggregator: String? = null,
    val references: List<GevMoaReference> = emptyList(),
) {
    val aggregating: Boolean get() = phase == GEV_MOA_AGGREGATOR || aggregator != null && phase == null && refsDone == null
}

/** One reference model's answer (`moa.reference`), clipped. */
data class GevMoaReference(val label: String, val text: String, val index: Int? = null, val count: Int? = null)

/** A background process's streamed output: its last [GEV_PROCESS_TAIL] characters, and whether it [closed]. */
data class GevProcessOutput(val processId: String, val tail: String, val closed: Boolean = false, val chunks: Int = 0) {
    /** Its last line with something on it, for the folded card. */
    val lastLine: String? get() = tail.lineSequence().map { it.trimEnd() }.lastOrNull { it.isNotBlank() }
}

/** `session.resume_progress`: [status] `loading`, `complete` or `failed` ([message] says why). */
data class GevResumeProgress(val phase: String, val status: String, val message: String? = null, val messageCount: Int? = null) {
    val failed: Boolean get() = status == "failed"
}

/** The live session was reclaimed for [reason] (`idle_timeout`, `lru_evict`, `ws_orphan_reap`); [resuming] while it's opened again. */
data class GevReclaim(val reason: String, val resuming: Boolean = true, val failed: Boolean = false)

/** A prompt the restart lost: its admission and the generation `prompt.resolve_unknown` names it by. */
data class GevLostTurn(val admissionId: String, val executionGeneration: Long, val text: String? = null)

/**
 * A turn that stopped partway while this device was away: [lastStep] is the last call that finished (null when none
 * did), [lastTodo] the last plan item marked done. [restart] when the gateway reported prompts lost to a restart.
 */
data class GevInterruptedTurn(val lastStep: ToolActivity? = null, val lastTodo: String? = null, val restart: Boolean = false)

/** `terminal.read` (a server request): the agent waits up to [GEV_TERMINAL_READ_SECONDS] s for the terminal's text. */
data class GevTerminalRead(val id: String, val start: Int? = null, val count: Int? = null, val receivedAtMillis: Long? = null)

/**
 * The turn ended on a usage limit that lifts at [resetsAtMillis]. [promptText] is what was asked, to ask again; null
 * when it can't be sent again as it was (pictures or files rode along). [armed] once asking again is scheduled.
 */
data class GevLimitHit(
    val resetsAtMillis: Long,
    val promptKey: String?,
    val promptText: String?,
    val message: String? = null,
    val armed: Boolean = false,
    val cancelled: Boolean = false,
)

const val GEV_MOA_AGGREGATOR = "aggregator"

/** The most a process card keeps of its output, and of a reference answer. */
const val GEV_PROCESS_TAIL = 4_000
const val GEV_MOA_REFERENCE_CHARS = 4_000
private const val GEV_MAX_PROCESSES = 6
private const val GEV_MAX_REFERENCES = 8

/** How long the gateway waits for a `terminal.read` answer (tui_gateway/agent_callbacks.py `_read_block`). */
const val GEV_TERMINAL_READ_SECONDS = 30
const val GEV_TERMINAL_READ = "terminal.read"
const val GEV_SESSION_RECLAIMED = "session.reclaimed"

/** What Continue sends after a turn stopped partway: the user taps it, nothing sends it alone. */
const val GEV_CONTINUE_PROMPT = "Continue where you left off."

/** Events that say nothing about the turn moving: the spinner and provider-wait lines come while a call hangs. */
private val GEV_NOT_ACTIVITY = setOf(
    "thinking.delta", "status.update", "session.usage", "notification.show", "notification.clear", "session.title",
    "session.info", "session.updated", "session.control.update", "session.resume_progress", "message.reaction",
)

private val ANSI = Regex("""\u001B(?:\[[0-?]*[ -/]*[@-~]|\][^\u0007\u001B]*(?:\u0007|\u001B\\)|[@-Z\\-_])""")

/** Folds one live event into [ChatState.gev]; [now] is when it arrived (epoch seconds). Pure. */
fun ChatState.withGevEvent(event: GatewayEvent, now: Double?, before: ChatState = this): ChatState {
    val payload = event.payload as? JsonObject
    val nowMillis = now?.let { (it * 1000).toLong() }
    var next = gev
    // The turn moving: anything but the spinner and its kin, while a turn runs or one starts.
    if (running && event.type !in GEV_NOT_ACTIVITY && nowMillis != null) next = next.copy(lastActivityAtMillis = nowMillis)
    if (!running) next = next.copy(lastActivityAtMillis = null)
    next = when (event.type) {
        "message.start" -> {
            // A new turn: the last one's mixture, its limit and its unfinished-reply card are over.
            val fresh = !before.running
            next.copy(
                moa = next.moa.takeUnless { fresh },
                limitHit = null,
                interrupted = null,
                lostTurns = emptyList(),
                lastActivityAtMillis = nowMillis ?: next.lastActivityAtMillis,
            )
        }
        // A queued prompt's own settlement ends no turn: the one running keeps its mixture and its questions.
        "message.complete" -> if (running) next else next.copy(moa = null, terminalReads = emptyList(), lastActivityAtMillis = null)
            .let { done -> gevLimitHit(payload, before)?.let { done.copy(limitHit = it) } ?: done }
        "moa.progress" -> next.copy(moa = (next.moa ?: GevMoa()).copy(
            label = payload.string("label")?.takeIf { it.isNotBlank() } ?: next.moa?.label,
            refsDone = payload.int("refs_done"),
            refsTotal = payload.int("refs_total"),
        ))
        "moa.phase" -> next.copy(moa = (next.moa ?: GevMoa()).let { m ->
            m.copy(
                phase = payload.string("phase") ?: m.phase,
                refsDone = payload.int("refs_done") ?: m.refsDone,
                refsTotal = payload.int("refs_total") ?: m.refsTotal,
                aggregator = payload.string("aggregator")?.takeIf { it.isNotBlank() } ?: m.aggregator,
            )
        })
        "moa.aggregating" -> next.copy(moa = (next.moa ?: GevMoa()).copy(
            phase = GEV_MOA_AGGREGATOR,
            aggregator = payload.string("aggregator")?.takeIf { it.isNotBlank() } ?: next.moa?.aggregator,
        ))
        "moa.reference" -> {
            val text = payload.string("text")?.trim().orEmpty()
            if (text.isEmpty()) next else {
                val ref = GevMoaReference(
                    label = payload.string("label")?.takeIf { it.isNotBlank() } ?: "Reference",
                    text = text.take(GEV_MOA_REFERENCE_CHARS),
                    index = payload.int("index"),
                    count = payload.int("count"),
                )
                val moa = next.moa ?: GevMoa()
                next.copy(moa = moa.copy(references = (moa.references + ref).takeLast(GEV_MAX_REFERENCES)))
            }
        }
        "agent.terminal.output" -> {
            val id = payload.string("process_id")
            val chunk = payload.string("chunk")
            if (id.isNullOrBlank() || chunk.isNullOrEmpty()) next else next.copy(processes = next.processes.withOutput(id, chunk))
        }
        "terminal.close" -> payload.string("process_id")?.let { id ->
            next.copy(processes = next.processes.map { if (it.processId == id) it.copy(closed = true) else it })
        } ?: next
        "session.resume_progress" -> {
            val status = payload.string("status").orEmpty()
            if (status == "complete" || status.isEmpty()) next.copy(resumeProgress = null)
            else next.copy(resumeProgress = GevResumeProgress(
                phase = payload.string("phase").orEmpty(),
                status = status,
                message = payload.string("message"),
                messageCount = payload.int("message_count"),
            ))
        }
        "session.info" -> next.withCredentialFrom(payload)
        "request.cancel" -> {
            val id = payload.string("id") ?: payload.string("request_id")
            if (id == null) next else next.copy(terminalReads = next.terminalReads.filterNot { it.id == id })
        }
        else -> next
    }
    return if (next == gev) this else copy(gev = next)
}

/** The credential warning a `session.info` (or a resume's `info`) carries; one from a live agent without it clears it. */
internal fun GevState.withCredentialFrom(info: JsonObject?): GevState {
    if (info == null) return this
    val warning = info.string("credential_warning")?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        warning != null -> copy(credentialWarning = warning)
        // `tools` is only there when a live agent answered, which is also when the probe ran.
        info["tools"] is JsonObject -> copy(credentialWarning = null)
        else -> this
    }
}

private fun List<GevProcessOutput>.withOutput(id: String, raw: String): List<GevProcessOutput> {
    val chunk = gevPlainOutput(raw)
    val index = indexOfFirst { it.processId == id }
    val updated = if (index >= 0) {
        val old = this[index]
        toMutableList().apply { set(index, old.copy(tail = (old.tail + chunk).takeLast(GEV_PROCESS_TAIL), closed = false, chunks = old.chunks + 1)) }
    } else {
        this + GevProcessOutput(id, chunk.takeLast(GEV_PROCESS_TAIL), chunks = 1)
    }
    if (updated.size <= GEV_MAX_PROCESSES) return updated
    // Closed ones go first, oldest first; then the oldest open ones.
    val drop = updated.size - GEV_MAX_PROCESSES
    val closed = updated.filter { it.closed }.take(drop).map { it.processId }.toSet()
    val left = updated.filterNot { it.processId in closed }
    return left.takeLast(GEV_MAX_PROCESSES)
}

/** A terminal chunk as plain text: colours and cursor codes out, a carriage return rewriting its line. */
fun gevPlainOutput(raw: String): String {
    val stripped = ANSI.replace(raw, "")
    if ('\r' !in stripped) return stripped
    return stripped.replace("\r\n", "\n").split('\n').joinToString("\n") { line -> line.substringAfterLast('\r') }
}

/**
 * The usage limit a failed turn's `message.complete` reports with when it lifts (`error_surface.resets_at`, epoch
 * seconds, or `usage_limit.resets_at_ms`), and the prompt that turn answered ([before]'s last one).
 */
internal fun gevLimitHit(payload: JsonObject?, before: ChatState): GevLimitHit? {
    if (payload.string("status") != "error") return null
    val surface = payload?.get("error_surface") as? JsonObject ?: return null
    val usage = surface["usage_limit"] as? JsonObject
    val resetsAt = surface.double("resets_at")?.let { (it * 1000).toLong() }
        ?: usage.long("resets_at_ms")
        ?: usage.double("resets_at_ms")?.toLong()
        ?: return null
    val prompt = before.messages.lastOrNull { it is ChatMessage.User && !it.hidden } as? ChatMessage.User
    return GevLimitHit(
        resetsAtMillis = resetsAt,
        promptKey = prompt?.key,
        promptText = prompt?.let { it.sentText ?: it.text.takeIf { _ -> it.attachments.isEmpty() } }?.takeIf { it.isNotBlank() },
        message = usage.string("message") ?: payload.string("error"),
    )
}

/**
 * What a `session.resume` says for this area: the prompts a restart lost and whether a Stop holds the queue (session
 * authority only), a terminal read still open, the credential warning of its `info`, and, after a [reconnected] resume
 * that finds the turn [before] watched no longer running, a card to pick it back up. [before] is the state the resume
 * replaces, whose reply still holds the steps the turn finished.
 */
fun ChatState.gevWithSnapshot(result: JsonObject, sessionAuthority: Boolean, reconnected: Boolean, before: ChatState): ChatState {
    val pending = (result["pending"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    val lost = if (!sessionAuthority) emptyList() else pending.mapNotNull { row ->
        if (row.string("status") != "unknown") return@mapNotNull null
        val id = row.string("admission_id") ?: return@mapNotNull null
        val generation = row.long("execution_generation") ?: return@mapNotNull null
        GevLostTurn(id, generation, row.string("text"))
    }
    val held = sessionAuthority && result.boolean("queue_held") == true
    val heldCount = if (held) pending.count { it.string("status") == "queued" } else 0
    val reads = (result["open_requests"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { open ->
        if (open.string("method") != GEV_TERMINAL_READ) return@mapNotNull null
        val id = open.string("id") ?: return@mapNotNull null
        val params = open["params"] as? JsonObject
        GevTerminalRead(id, params.int("start"), params.int("count"))
    }
    val stopped = reconnected && before.running && !running
    val interrupted = when {
        lost.isNotEmpty() -> before.gevInterruptedTurn(restart = true)
        stopped -> before.gevInterruptedTurn(restart = false)
        running -> null
        else -> gev.interrupted
    }
    return copy(gev = gev.copy(
        lostTurns = lost,
        queueHeld = held && heldCount > 0,
        heldCount = heldCount,
        terminalReads = (gev.terminalReads + reads).distinctBy { it.id },
        interrupted = interrupted,
        // A fresh attach is a fresh live session; reclaimed or resuming, that's over.
        resumeProgress = gev.resumeProgress.takeIf { running },
        lastActivityAtMillis = gev.lastActivityAtMillis.takeIf { running },
        moa = gev.moa.takeIf { running },
    ).withCredentialFrom(result["info"] as? JsonObject))
}

/** The card for a turn that stopped partway, from what this state's last reply and plan finished. */
internal fun ChatState.gevInterruptedTurn(restart: Boolean): GevInterruptedTurn {
    val reply = messages.lastOrNull { it is ChatMessage.Assistant } as? ChatMessage.Assistant
    val step = reply?.tools?.lastOrNull { it.completed && !it.running && !it.failed }
    val todo = todos?.items?.lastOrNull { it.status == TodoStatus.Completed }?.content
    return GevInterruptedTurn(step, todo, restart)
}

/**
 * Whether the stopped turn's card still stands: the chat as read now ends without a finished reply (its prompt last,
 * or a reply with no words, or one that ended in an error or a stop). One that finished after all needs no card.
 */
fun ChatState.gevShowsInterrupted(): Boolean {
    val card = gev.interrupted ?: return false
    if (running) return false
    if (card.restart) return true
    val last = messages.lastOrNull { it is ChatMessage.User || it is ChatMessage.Assistant } ?: return false
    return when (last) {
        is ChatMessage.User -> true
        is ChatMessage.Assistant -> last.text.isBlank() || last.outcome == TurnOutcome.Interrupted || last.outcome == TurnOutcome.Error
        else -> false
    }
}

/** A `terminal.read` asked of this chat, added once. */
fun ChatState.gevWithTerminalRead(id: String, params: JsonObject?, nowMillis: Long): ChatState {
    if (gev.terminalReads.any { it.id == id }) return this
    val read = GevTerminalRead(id, params.int("start"), params.int("count"), nowMillis)
    return copy(gev = gev.copy(terminalReads = gev.terminalReads + read))
}

/** The `terminal.read` answer: `{value: <JSON text>}` as Hermes Desktop sends it, `""` for nothing to show. */
fun gevTerminalReadAnswer(value: String): JsonObject = buildJsonObject { put("value", value) }

/**
 * What the agent receives for [lines] of a terminal: the shape Hermes Desktop's reader answers with
 * (`{total_lines, start, end, viewport_rows, cursor_row, text}`), the window [start]/[count] asked for, else the
 * last [viewportRows] lines. Trailing blank lines are dropped, as Desktop does. Empty when there's nothing.
 */
fun gevTerminalReadValue(lines: List<String>, start: Int?, count: Int?, viewportRows: Int = lines.size): String {
    if (lines.isEmpty()) return ""
    val total = lines.size
    val rows = viewportRows.coerceAtLeast(1)
    val from = (start ?: (total - rows)).coerceIn(0, total)
    val to = (from + (count ?: rows).coerceAtLeast(1)).coerceIn(from, total)
    val window = lines.subList(from, to).map { it.trimEnd() }.dropLastWhile { it.isBlank() }
    val obj = buildJsonObject {
        put("total_lines", total)
        put("start", from)
        put("end", to)
        put("viewport_rows", rows)
        put("cursor_row", total - 1)
        put("text", window.joinToString("\n"))
    }
    return obj.toString()
}

/** Pasted text as a terminal read: the same shape, its lines all of it. */
fun gevTerminalReadPasted(text: String): String {
    val lines = text.replace("\r\n", "\n").split('\n')
    return if (text.isBlank()) "" else gevTerminalReadValue(lines, start = 0, count = lines.size, viewportRows = lines.size)
}

/** The stalled-turn notice's clock: how long (ms) the running turn has sent nothing, or null while it can't stall. */
fun ChatState.gevSilenceMillis(nowMillis: Long): Long? {
    if (!running) return null
    // A tool at work, or a question waiting on the person, isn't the model hanging.
    if (messages.any { it is ChatMessage.Assistant && it.streaming && it.tools.any { t -> t.running } }) return null
    if (inputRequests.isNotEmpty() || connectionRequest != null || gev.terminalReads.isNotEmpty()) return null
    val since = listOfNotNull(gev.lastActivityAtMillis, turnStartedAtMillis).maxOrNull() ?: return null
    return (nowMillis - since).coerceAtLeast(0)
}

/** The reclaim of [event] is of [liveRuntimeId], the runtime this chat is attached to. */
fun gevReclaimedHere(event: GatewayEvent, liveRuntimeId: String?): Boolean {
    if (event.type != GEV_SESSION_RECLAIMED || liveRuntimeId == null) return false
    val payload = event.payload as? JsonObject
    return payload.string("session_id") == liveRuntimeId
}

/** The reason of a `session.reclaimed`, for its banner. */
fun gevReclaimReason(event: GatewayEvent): String = (event.payload as? JsonObject).string("reason").orEmpty()
