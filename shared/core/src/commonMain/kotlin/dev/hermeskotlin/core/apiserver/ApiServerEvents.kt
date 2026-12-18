package dev.hermeskotlin.core.apiserver

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** What a streamed turn on the API server says, whichever of its three ways the turn went. */
sealed interface ApiServerEvent {
    /** More of the reply. */
    data class Text(val delta: String) : ApiServerEvent

    /** The agent thinking (a reasoning summary), shown apart from the reply. */
    data class Reasoning(val delta: String) : ApiServerEvent

    /** A tool began; [callId] matches its [ToolDone]. */
    data class ToolStarted(val callId: String?, val name: String, val preview: String = "") : ApiServerEvent

    data class ToolDone(val callId: String?, val name: String, val failed: Boolean = false) : ApiServerEvent

    /**
     * The agent wants a command approved (Runs only): answer with one of [choices] (`once`, `session`, `always`,
     * `deny`) on `POST /v1/runs/{id}/approval`.
     */
    data class Approval(val requestId: String?, val command: String, val description: String, val choices: List<String>) : ApiServerEvent

    /** A status line from the gateway (a provider wait, a fallback). */
    data class Status(val text: String) : ApiServerEvent

    /** The turn ended. [output]: the whole reply when the stream gave it; [responseId]: what the next turn chains to. */
    data class Done(val output: String? = null, val responseId: String? = null, val cancelled: Boolean = false) : ApiServerEvent

    data class Failed(val message: String) : ApiServerEvent
}

/** One server-sent event: its `event:` name (null when it gave none) and its `data:` lines joined. */
data class SseFrame(val event: String?, val data: String, val id: String? = null)

/**
 * Reads server-sent events a line at a time (the WHATWG rules the gateway's `_sse_frame` writes to): `event:`, `data:`
 * and `id:` fields, comments (`:`) skipped, a blank line ending the frame.
 */
class SseReader {
    private var event: String? = null
    private var id: String? = null
    private val data = StringBuilder()
    private var hasData = false

    /** Takes one line (without its line break); returns the frame a blank line finished, if any. */
    fun line(line: String): SseFrame? {
        if (line.isEmpty()) return flush()
        if (line.startsWith(":")) return null
        val field = line.substringBefore(':')
        var value = if (':' in line) line.substringAfter(':') else ""
        if (value.startsWith(' ')) value = value.substring(1)
        when (field) {
            "event" -> event = value
            "id" -> id = value
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }
        }
        return null
    }

    /** What's left when the stream ends without a blank line. */
    fun flush(): SseFrame? {
        val frame = if (hasData) SseFrame(event, data.toString(), id) else null
        event = null
        id = null
        data.clear()
        hasData = false
        return frame
    }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/**
 * `/v1/responses` with `stream: true` (api_server_openai_routes.py): `response.output_text.delta`, reasoning summary
 * deltas, `function_call` items as tools, `hermes.status`, and the terminal `response.completed|failed|incomplete`
 * whose `response.id` the next turn chains to as `previous_response_id`.
 */
fun responsesEvent(frame: SseFrame, json: JsonObject): ApiServerEvent? {
    val type = json.str("type") ?: frame.event ?: return null
    return when (type) {
        "response.output_text.delta" -> json.str("delta")?.let(ApiServerEvent::Text)
        "response.reasoning_summary_text.delta" -> json.str("delta")?.let(ApiServerEvent::Reasoning)
        "response.output_item.added" -> json.obj("item")?.takeIf { it.str("type") == "function_call" }?.let {
            ApiServerEvent.ToolStarted(it.str("call_id"), it.str("name").orEmpty())
        }
        "response.output_item.done" -> json.obj("item")?.takeIf { it.str("type") == "function_call" }?.let {
            ApiServerEvent.ToolDone(it.str("call_id"), it.str("name").orEmpty())
        }
        "response.completed" -> ApiServerEvent.Done(responseOutput(json.obj("response")), json.obj("response")?.str("id"))
        "response.incomplete" -> ApiServerEvent.Done(responseOutput(json.obj("response")), json.obj("response")?.str("id"), cancelled = true)
        "response.failed" -> ApiServerEvent.Failed(
            json.obj("response")?.obj("error")?.str("message") ?: json.obj("error")?.str("message") ?: "The agent run failed.",
        )
        "hermes.status" -> (json.str("message") ?: json.str("text"))?.let(ApiServerEvent::Status)
        else -> if (frame.event == "hermes.status") (json.str("message") ?: json.str("text"))?.let(ApiServerEvent::Status) else null
    }
}

/** The text of a Responses envelope's final `message` item (commentary items aside). */
internal fun responseOutput(response: JsonObject?): String? {
    val output = response?.get("output") as? JsonArray ?: return null
    val text = output.mapNotNull { it as? JsonObject }
        .filter { it.str("type") == "message" && it.str("phase") != "commentary" }
        .flatMap { (it["content"] as? JsonArray).orEmpty() }
        .mapNotNull { (it as? JsonObject)?.takeIf { part -> part.str("type") == "output_text" }?.str("text") }
        .joinToString("")
    return text.ifEmpty { null }
}

/**
 * `GET /v1/runs/{id}/events` (api_server_runs.py `_run_event`): `message.delta`, `tool.started|completed`,
 * `reasoning.available`, `approval.request` and the terminal `run.<status>` (`run.completed` carries `output`).
 */
fun runEvent(json: JsonObject): ApiServerEvent? = when (val name = json.str("event")) {
    "message.delta" -> json.str("delta")?.let(ApiServerEvent::Text)
    "reasoning.available" -> json.str("text")?.takeIf { it.isNotBlank() }?.let(ApiServerEvent::Reasoning)
    "tool.started" -> ApiServerEvent.ToolStarted(json.str("tool_call_id"), json.str("tool").orEmpty(), json.str("preview").orEmpty())
    "tool.completed" -> ApiServerEvent.ToolDone(
        json.str("tool_call_id"), json.str("tool").orEmpty(),
        failed = (json["is_error"] as? JsonPrimitive)?.booleanOrNull == true,
    )
    "approval.request" -> ApiServerEvent.Approval(
        requestId = json.str("request_id") ?: json.str("approval_id"),
        command = json.str("command").orEmpty(),
        description = json.str("description").orEmpty(),
        choices = (json["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotEmpty() }
            ?: listOf("once", "deny"),
    )
    "run.queued" -> json.str("message")?.let(ApiServerEvent::Status)
    "run.completed" -> ApiServerEvent.Done(output = json.str("output"))
    "run.cancelled", "run.interrupted" -> ApiServerEvent.Done(output = json.str("output"), cancelled = true)
    "run.failed" -> ApiServerEvent.Failed(json.str("error") ?: "The agent run failed.")
    else -> if (name != null && name.startsWith("run.") && name !in RUN_PROGRESS) {
        // Any other terminal status (incomplete, partial) ends the turn with what it said.
        json.str("error")?.let(ApiServerEvent::Failed) ?: ApiServerEvent.Done(output = json.str("output"), cancelled = true)
    } else null
}

private val RUN_PROGRESS = setOf("run.queued", "run.started", "run.running", "run.stopping", "run.steered")

/** `/v1/chat/completions` with `stream: true`: OpenAI chunks, `choices[0].delta.content`, ended by `[DONE]`. */
fun chatCompletionEvent(frame: SseFrame, json: JsonObject?): ApiServerEvent? {
    if (frame.data.trim() == "[DONE]") return ApiServerEvent.Done()
    if (json == null) return null
    json.obj("error")?.let { return ApiServerEvent.Failed(it.str("message") ?: "The agent run failed.") }
    if (frame.event == "hermes.status") return (json.str("message") ?: json.str("text"))?.let(ApiServerEvent::Status)
    val choice = (json["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    val delta = choice.obj("delta") ?: return null
    return delta.str("content")?.takeIf { it.isNotEmpty() }?.let(ApiServerEvent::Text)
        ?: delta.str("reasoning_content")?.takeIf { it.isNotEmpty() }?.let(ApiServerEvent::Reasoning)
}

internal fun JsonElement?.asText(): String? = when (this) {
    is JsonPrimitive -> contentOrNull
    is JsonArray -> mapNotNull { (it as? JsonObject)?.str("text") ?: (it as? JsonPrimitive)?.contentOrNull }.joinToString("").ifEmpty { null }
    else -> null
}
