package dev.hermeskotlin.core.voice.qwen

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/*
 * Qwen-Audio realtime (Alibaba Cloud Model Studio / DashScope), speech to speech over one WebSocket. Events follow
 * https://docs.qwencloud.com/api-reference/qwen-audio-realtime/client-events and .../server-events. The documented
 * model ids are `qwen-audio-3.1-realtime-plus` and `qwen-audio-3.1-realtime-flash` (the console's
 * "Qwen-Audio-3.1-Realtime" is a label, not an id).
 *
 * Audio in is PCM 16 kHz 16-bit mono; audio out is PCM 24 kHz 16-bit mono. The model calls functions, so a request it
 * can't answer itself goes to Hermes as an `ask_hermes` call, as GPT-Live hands one over ([QwenLiveBridge]).
 *
 * Ported from BookahCoding/Hikyaku-for-Android 6d6569f5009f (MIT): core/qwen/QwenRealtime.kt.
 */

/** PCM the phone sends: one chunk is about 100 ms (16 kHz × 16-bit × 0.1 s). */
const val QWEN_INPUT_SAMPLE_RATE = 16_000
const val QWEN_INPUT_CHUNK_SAMPLES = 1_600

/** PCM the model streams back. */
const val QWEN_OUTPUT_SAMPLE_RATE = 24_000

/** The function the voice calls to hand a request to Hermes. */
const val QWEN_HERMES_TOOL = "ask_hermes"

private val qwenJson = Json { ignoreUnknownKeys = true }

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.long(key: String): Long? = text(key)?.toDoubleOrNull()?.toLong()

/** One server event, the parts Luna acts on. Audio stays raw PCM for the player. */
sealed interface QwenServerEvent {
    data class SessionCreated(val model: String?) : QwenServerEvent
    data object SessionUpdated : QwenServerEvent
    data class SpeechStarted(val itemId: String?, val audioStartMs: Long?) : QwenServerEvent
    data class SpeechStopped(val itemId: String?, val audioEndMs: Long?) : QwenServerEvent
    /** The person's words were taken as a turn; its transcript follows. */
    data class InputCommitted(val itemId: String) : QwenServerEvent
    data class InputTranscript(val itemId: String, val text: String) : QwenServerEvent
    data class InputTranscriptFailed(val itemId: String) : QwenServerEvent
    data class OutputDelta(val itemId: String, val delta: String) : QwenServerEvent
    data class ResponseCreated(val id: String?) : QwenServerEvent
    data class ResponseDone(val id: String?, val status: String) : QwenServerEvent
    data class FunctionCall(val callId: String, val name: String, val arguments: String) : QwenServerEvent
    data class Failure(val message: String, val fatal: Boolean, val code: String?) : QwenServerEvent
    class Audio(val responseId: String?, val pcm: ByteArray) : QwenServerEvent
    data object Ignored : QwenServerEvent
}

/** Reads one server event; anything Luna doesn't act on, or that isn't JSON, is [QwenServerEvent.Ignored]. */
fun parseQwenServerEvent(raw: String): QwenServerEvent {
    val event = runCatching { qwenJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return QwenServerEvent.Ignored
    return when (event.text("type")) {
        "session.created" -> QwenServerEvent.SessionCreated((event["session"] as? JsonObject)?.text("model"))
        "session.updated" -> QwenServerEvent.SessionUpdated
        "input_audio_buffer.speech_started" -> QwenServerEvent.SpeechStarted(event.text("item_id"), event.long("audio_start_ms"))
        "input_audio_buffer.speech_stopped" -> QwenServerEvent.SpeechStopped(event.text("item_id"), event.long("audio_end_ms"))
        "input_audio_buffer.committed" -> event.text("item_id")?.let(QwenServerEvent::InputCommitted) ?: QwenServerEvent.Ignored
        "conversation.item.input_audio_transcription.completed" ->
            QwenServerEvent.InputTranscript(event.text("item_id") ?: "input", event.text("transcript").orEmpty())
        "conversation.item.input_audio_transcription.failed" -> QwenServerEvent.InputTranscriptFailed(event.text("item_id") ?: "input")
        "response.audio_transcript.delta", "response.text.delta" -> {
            val delta = event.text("delta").orEmpty()
            if (delta.isEmpty()) QwenServerEvent.Ignored
            else QwenServerEvent.OutputDelta(event.text("item_id") ?: event.text("response_id") ?: "reply", delta)
        }
        "response.created" -> QwenServerEvent.ResponseCreated((event["response"] as? JsonObject)?.text("id"))
        "response.done" -> (event["response"] as? JsonObject).let { r ->
            QwenServerEvent.ResponseDone(r?.text("id"), r?.text("status") ?: "completed")
        }
        "response.function_call_arguments.done" -> {
            val callId = event.text("call_id")
            if (callId.isNullOrBlank()) QwenServerEvent.Ignored
            else QwenServerEvent.FunctionCall(callId, event.text("name").orEmpty(), event.text("arguments").orEmpty())
        }
        "response.audio.delta" -> decodeAudio(event)
        "error" -> {
            val error = event["error"] as? JsonObject
            QwenServerEvent.Failure(
                error?.text("message")?.takeIf { it.isNotBlank() } ?: "The realtime session failed.",
                fatal = error?.text("type") == "server_error",
                code = error?.text("code"),
            )
        }
        else -> QwenServerEvent.Ignored
    }
}

@OptIn(ExperimentalEncodingApi::class)
private fun decodeAudio(event: JsonObject): QwenServerEvent {
    val delta = event.text("delta").orEmpty()
    if (delta.isBlank()) return QwenServerEvent.Ignored
    val pcm = runCatching { Base64.decode(delta) }.getOrNull() ?: return QwenServerEvent.Ignored
    if (pcm.isEmpty()) return QwenServerEvent.Ignored
    return QwenServerEvent.Audio(event.text("response_id"), pcm)
}

/** What the person asked in an `ask_hermes` call's arguments; empty when it can't be read. */
fun qwenToolRequest(arguments: String): String = runCatching {
    (qwenJson.parseToJsonElement(arguments).jsonObject["request"] as? JsonPrimitive)?.contentOrNull
}.getOrNull().orEmpty().trim()

/** Client events Luna sends. */
object QwenClientEvents {
    @OptIn(ExperimentalEncodingApi::class)
    fun appendAudio(pcm: ByteArray): String = buildJsonObject {
        put("type", "input_audio_buffer.append")
        put("audio", Base64.encode(pcm))
    }.toString()

    /**
     * The session's setup: what the voice is told, the Hermes hand-off as a function, and server turn detection
     * (the 3.1 quick start's). [voice] only when one is set: the model's own default otherwise.
     */
    fun sessionUpdate(instructions: String, voice: String?): String = buildJsonObject {
        put("type", "session.update")
        put("session", buildJsonObject {
            put("modalities", buildJsonArray { add(JsonPrimitive("text")); add(JsonPrimitive("audio")) })
            voice?.trim()?.takeIf { it.isNotEmpty() }?.let { put("voice", it) }
            put("instructions", instructions)
            put("tools", buildJsonArray { add(hermesTool()) })
            put("turn_detection", buildJsonObject {
                put("type", "server_vad")
                put("threshold", 0.5)
                put("silence_duration_ms", 800)
            })
        })
    }.toString()

    /** New instructions for the rest of the call (the voice's own settings stay). */
    fun instructions(instructions: String): String = buildJsonObject {
        put("type", "session.update")
        put("session", buildJsonObject { put("instructions", instructions) })
    }.toString()

    /** A message put into the conversation: history, or what Hermes says. [role]: user, assistant or system. */
    fun message(role: String, text: String): String = buildJsonObject {
        put("type", "conversation.item.create")
        put("item", buildJsonObject {
            put("type", "message")
            put("role", role)
            put("content", buildJsonArray {
                add(buildJsonObject {
                    put("type", if (role == "assistant") "output_text" else "input_text")
                    put("text", text)
                })
            })
        })
    }.toString()

    /** The answer to a function call. */
    fun functionOutput(callId: String, output: String): String = buildJsonObject {
        put("type", "conversation.item.create")
        put("item", buildJsonObject {
            put("type", "function_call_output")
            put("call_id", callId)
            put("output", output)
        })
    }.toString()

    fun responseCreate(): String = """{"type":"response.create"}"""

    fun responseCancel(): String = """{"type":"response.cancel"}"""

    private fun hermesTool() = buildJsonObject {
        put("type", "function")
        put("function", buildJsonObject {
            put("name", QWEN_HERMES_TOOL)
            put(
                "description",
                "Hand a request to Hermes, the user's assistant with tools, files, memory, messages and the internet. " +
                    "Use it for anything you can't answer from this conversation alone.",
            )
            put("parameters", buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("request", buildJsonObject {
                        put("type", "string")
                        put("description", "What the user asked, in their words.")
                    })
                })
                put("required", JsonArray(listOf(JsonPrimitive("request"))))
            })
        })
    }
}

/**
 * The WebSocket for an address typed in Settings. `http(s)` becomes `ws(s)`; a bare host gets `ws://` and the
 * Luna proxy's path. A full DashScope address (`wss://…/api-ws/v1/realtime?model=…`) is kept as it is. Null when it
 * isn't an address.
 */
fun qwenLiveWebSocketUrl(input: String): String? {
    val raw = input.trim()
    // A trailing slash is an empty path. Don't eat the slashes in "ws://".
    val trimmed = if (raw.endsWith("/") && !raw.endsWith("://")) raw.trimEnd('/') else raw
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
    val withScheme = when {
        trimmed.startsWith("ws://") || trimmed.startsWith("wss://") -> trimmed
        trimmed.startsWith("http://") -> "ws://" + trimmed.removePrefix("http://")
        trimmed.startsWith("https://") -> "wss://" + trimmed.removePrefix("https://")
        "://" in trimmed -> return null
        else -> "ws://$trimmed"
    }
    val schemeEnd = withScheme.indexOf("://")
    val scheme = withScheme.substring(0, schemeEnd)
    val rest = withScheme.substring(schemeEnd + 3)
    if (rest.isEmpty() || rest.startsWith("/") || rest.startsWith("?")) return null
    val pathAt = rest.indexOf('/')
    val queryAt = rest.indexOf('?')
    val authorityEnd = listOf(pathAt, queryAt).filter { it >= 0 }.minOrNull() ?: rest.length
    val authority = rest.substring(0, authorityEnd)
    if (authority.isBlank() || authority.startsWith(":") || '@' in authority) return null
    val host = if (authority.startsWith("[")) {
        val end = authority.indexOf(']')
        if (end < 0) return null
        authority.substring(0, end + 1)
    } else {
        authority.substringBefore(':')
    }
    if (host.isBlank()) return null
    val port = authority.removePrefix(host)
    if (port.isNotEmpty() && (!port.startsWith(":") || port.drop(1).toIntOrNull()?.takeIf { it in 1..65535 } == null)) return null
    val tail = rest.substring(authorityEnd)
    val path = if (tail.isEmpty() || tail.startsWith("?")) "$QWEN_PROXY_PATH$tail" else tail
    return "$scheme://$host$port$path"
}

/** Where the Luna proxy (server-patches/port4-engines4) takes calls. */
const val QWEN_PROXY_PATH = "/v1/qwen/realtime"

/**
 * Drops audio from a reply the person already cut into, until the next `response.created`: a late delta from the
 * cancelled reply must not play over the next one.
 */
class QwenPlaybackGate {
    private var responseId: String? = null
    private var suppressed = false

    fun onResponseCreated(id: String?) {
        responseId = id
        suppressed = false
    }

    fun interrupt() {
        suppressed = true
        responseId = null
    }

    fun shouldPlay(responseId: String?): Boolean {
        if (suppressed) return false
        val current = this.responseId
        return current == null || responseId == null || responseId == current
    }
}

/** A socket failure in one sentence. The key is never part of an address, so it can't be in here. */
fun friendlyQwenError(message: String?): String {
    val text = message?.trim().orEmpty()
    return when {
        text.contains("401") -> "The Qwen server refused the key (401). Check the key under Settings › Voice › Live call engine."
        text.contains("403") || text.contains("bad token", ignoreCase = true) || text.contains("1008") ->
            "The Qwen server refused the connection. Check the key under Settings › Voice › Live call engine."
        text.contains("Unable to resolve host", ignoreCase = true) || text.contains("UnknownHost") ->
            "Can’t find the Qwen server. Check its address under Settings › Voice › Live call engine."
        text.contains("Connection refused", ignoreCase = true) || text.contains("ECONNREFUSED") ->
            "The Qwen server isn’t running at that address."
        text.contains("timeout", ignoreCase = true) || text.contains("timed out", ignoreCase = true) ->
            "The Qwen server didn’t answer in time."
        text.isBlank() -> "The Qwen live connection failed."
        else -> "The Qwen live connection failed: ${text.take(200)}"
    }
}
