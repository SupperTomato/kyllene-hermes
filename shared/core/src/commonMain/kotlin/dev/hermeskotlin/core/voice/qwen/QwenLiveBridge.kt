package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.voice.LiveHistoryMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * What the voice is told for the whole call. Hermes does the work; the voice talks, and calls [QWEN_HERMES_TOOL]
 * for anything it can't answer from the conversation, as GPT-Live hands a request over.
 */
const val QWEN_LIVE_INSTRUCTIONS =
    "You are the voice of Hermes, the user's assistant, on a live call in the Luna app. Speak naturally, in short " +
        "spoken sentences, in the user's language. For anything you can't answer from this conversation alone (the " +
        "user's files, messages, calendar, memory, devices, the web, running a task, or any fact you are not sure of), " +
        "call $QWEN_HERMES_TOOL with the request in the user's words, say briefly that you're on it, and when the answer " +
        "comes back, tell it in your own words. Never make up what Hermes found. When the user says stop or goodbye, " +
        "say goodbye briefly."

/**
 * Turns one Qwen-Audio realtime session into the live-call events [dev.hermeskotlin.ui.voice.LiveConversation] reads
 * (the GPT-Live `session.*` dialect, [dev.hermeskotlin.core.voice.parseLiveEvent]) and what it sends back into Qwen's
 * client events, so a Qwen call runs through the same call screen, transcript, mute, tasks and watch as GPT-Live.
 *
 * - The voice's [QWEN_HERMES_TOOL] call is a hand-off (`session.delegation.created`); the first thing Hermes says for it
 *   goes back as the call's output, the rest as notes for the voice to say. Each needs a `response.create`, which Qwen
 *   refuses while a reply is being made: they wait for the reply to end ([QwenServerEvent.ResponseDone]).
 * - A hand-off waits for the person's own words to be written down ([HOLD_MS] at most), since Luna reads the request
 *   from the transcript, as it does on GPT-Live.
 * - Quiet progress (`session.thinking.append`) isn't said; mute is the microphone's (QwenLiveCall).
 *
 * Not thread-safe: one caller at a time.
 */
class QwenLiveBridge(
    private val voice: String? = null,
    private val history: List<LiveHistoryMessage> = emptyList(),
    private val baseInstructions: String = QWEN_LIVE_INSTRUCTIONS,
) {
    /** What one server event gives: events for the conversation, events for Qwen, audio to play, playback to cut. */
    class Inbound(
        val toConversation: List<String> = emptyList(),
        val toServer: List<String> = emptyList(),
        val audio: ByteArray? = null,
        val flushPlayback: Boolean = false,
        /** A hand-off now waits for the person's words: [releaseHeld] after [HOLD_MS] if they haven't come. */
        val holding: Boolean = false,
        /** Why the session can't go on (a server error): the call closes. */
        val fatal: String? = null,
    )

    /** The session was set up ([QwenServerEvent.SessionUpdated] after ours): the call is up. */
    var started = false
        private set

    /** Why it failed before it started, for the dialling to say. */
    var setupFailure: String? = null
        private set

    private var configured = false
    private val gate = QwenPlaybackGate()
    /** A reply is being made, or one was asked for and hasn't started: another `response.create` would be refused. */
    private var responding = false
    /** Items for Qwen that wait for the reply in progress to end, then one `response.create` for them all. */
    private val queued = ArrayList<String>()
    private var wantResponse = false
    /** Hand-offs Hermes hasn't answered yet: its first words for one are the call's output. */
    private val openCalls = LinkedHashSet<String>()
    /** Turns taken whose transcript hasn't come; hand-offs wait for them. */
    private val unwritten = LinkedHashSet<String>()
    private val held = ArrayList<Pair<String, String>>()
    /** A turn's words couldn't be written down (or weren't in time) since the last hand-off. */
    private var wordsLost = false
    /** Where each turn's speech started and stopped in the call's audio, for its transcript's times. */
    private val spans = HashMap<String, Pair<Long?, Long?>>()
    private val extraInstructions = ArrayList<String>()

    fun fromServer(event: QwenServerEvent): Inbound = when (event) {
        is QwenServerEvent.SessionCreated -> if (configured) Inbound() else {
            configured = true
            Inbound(toServer = listOf(QwenClientEvents.sessionUpdate(instructions(), voice)))
        }
        QwenServerEvent.SessionUpdated -> if (started) Inbound() else {
            started = true
            // The chat so far, then anything sent before the session was ready.
            val opening = history.mapNotNull { message ->
                val text = message.content.joinToString(" ") { it.text }.trim()
                if (text.isEmpty()) null else QwenClientEvents.message(if (message.role == "assistant") "assistant" else "user", text)
            }
            Inbound(toConversation = listOf(STARTED), toServer = opening + drain())
        }
        is QwenServerEvent.SpeechStarted -> {
            event.itemId?.let { spans[it] = event.audioStartMs to null }
            // The person talks over the voice: Qwen cancels its reply; what's queued to play goes too.
            gate.interrupt()
            Inbound(flushPlayback = true)
        }
        is QwenServerEvent.SpeechStopped -> {
            event.itemId?.let { id -> spans[id] = (spans[id]?.first) to event.audioEndMs }
            Inbound()
        }
        is QwenServerEvent.InputCommitted -> {
            unwritten += event.itemId
            Inbound()
        }
        is QwenServerEvent.InputTranscript -> {
            unwritten -= event.itemId
            val span = spans.remove(event.itemId)
            val text = event.text.trim()
            if (text.isNotEmpty()) wordsLost = false
            val said = if (text.isEmpty()) emptyList() else listOf(transcript(INPUT_DELTA, "$text ", span?.first, span?.second))
            Inbound(toConversation = said + releasedIfWritten())
        }
        is QwenServerEvent.InputTranscriptFailed -> {
            unwritten -= event.itemId
            spans.remove(event.itemId)
            // Their words are lost: a hand-off waiting on them goes with the voice's own reading of the request.
            wordsLost = true
            Inbound(toConversation = releasedIfWritten())
        }
        is QwenServerEvent.OutputDelta -> Inbound(toConversation = listOf(transcript(OUTPUT_DELTA, event.delta, null, null)))
        is QwenServerEvent.ResponseCreated -> {
            responding = true
            gate.onResponseCreated(event.id)
            Inbound()
        }
        is QwenServerEvent.ResponseDone -> {
            responding = false
            Inbound(toServer = drain())
        }
        is QwenServerEvent.FunctionCall -> functionCall(event)
        is QwenServerEvent.Failure -> when {
            event.fatal -> {
                if (!started) setupFailure = event.message
                Inbound(fatal = event.message)
            }
            // Before the call is up, a refused setup (an unknown voice, a bad model) is the call's failure.
            !started -> {
                setupFailure = event.message
                Inbound(toConversation = listOf(failure(event.message)))
            }
            // Mid-call refusals (a response asked for while one runs) are the bridge's to absorb.
            else -> Inbound()
        }
        is QwenServerEvent.Audio -> if (gate.shouldPlay(event.responseId)) Inbound(audio = event.pcm) else Inbound()
        QwenServerEvent.Ignored -> Inbound()
    }

    /** The hand-offs still waiting for words, given up waiting: they go with what was written down. */
    fun releaseHeld(): List<String> {
        if (held.isEmpty()) return emptyList()
        unwritten.clear()
        wordsLost = true
        return released()
    }

    /** Qwen client events for one event the conversation sent ([dev.hermeskotlin.core.voice.LiveCommands]). */
    fun fromConversation(event: String): List<String> {
        val parsed = runCatching { bridgeJson.parseToJsonElement(event).jsonObject }.getOrNull() ?: return emptyList()
        val content = parsed.string("content").orEmpty().trim()
        return when (parsed.string("type")) {
            "session.commentary.append" -> {
                if (content.isEmpty()) return emptyList()
                val delegation = parsed.string("delegation_id")
                val item = if (delegation != null && openCalls.remove(delegation)) {
                    QwenClientEvents.functionOutput(delegation, buildJsonObject { put("hermes", content) }.toString())
                } else {
                    QwenClientEvents.message("system", "$SAY_PREFIX$content")
                }
                respondWith(item)
            }
            "session.instructions.append" -> {
                if (content.isEmpty()) return emptyList()
                extraInstructions += content
                val update = QwenClientEvents.instructions(instructions())
                if (started) listOf(update) else emptyList()
            }
            // Progress is for GPT-Live to hint at; Qwen would read it out. Mute and close are the call's own.
            else -> emptyList()
        }
    }

    private fun functionCall(event: QwenServerEvent.FunctionCall): Inbound {
        if (event.name != QWEN_HERMES_TOOL) {
            val refusal = QwenClientEvents.functionOutput(event.callId, """{"error":"There is no function called ${event.name.take(40).filter { it.isLetterOrDigit() || it == '_' }}."}""")
            return Inbound(toServer = respondWith(refusal))
        }
        // A newer request: one Hermes never answered aloud (it finished without words, or was replaced) is closed, so
        // the voice isn't left waiting on it.
        val stale = openCalls.toList()
        openCalls.clear()
        stale.forEach { queued += QwenClientEvents.functionOutput(it, STALE_OUTPUT) }
        openCalls += event.callId
        held += event.callId to qwenToolRequest(event.arguments)
        // The person's words aren't written down yet: the hand-off waits for them.
        if (unwritten.isNotEmpty()) return Inbound(toServer = drain(), holding = true)
        return Inbound(toConversation = released(), toServer = drain())
    }

    private fun releasedIfWritten(): List<String> = if (unwritten.isEmpty()) released() else emptyList()

    private fun released(): List<String> {
        if (held.isEmpty()) return emptyList()
        // Luna reads the request from the transcript: words that never came are put there as the voice understood them.
        val out = held.flatMap { (id, request) ->
            val words = if (wordsLost && request.isNotEmpty()) listOf(transcript(INPUT_DELTA, "$request ", null, null)) else emptyList()
            words + delegation(id)
        }
        held.clear()
        wordsLost = false
        return out
    }

    /** [item] now with a reply asked for, or queued until the reply in progress ends. */
    private fun respondWith(item: String): List<String> {
        queued += item
        wantResponse = true
        return drain()
    }

    private fun drain(): List<String> {
        if (!started || responding || queued.isEmpty() && !wantResponse) return emptyList()
        val out = queued.toList()
        queued.clear()
        if (!wantResponse) return out
        wantResponse = false
        responding = true
        return out + QwenClientEvents.responseCreate()
    }

    private fun instructions(): String =
        (listOf(baseInstructions) + extraInstructions).joinToString("\n\n")

    companion object {
        /** How long a hand-off waits for the person's words to be written down. */
        const val HOLD_MS = 2_000L

        private const val STALE_OUTPUT = "{\"hermes\":\"No spoken result for this request.\"}"
        private const val SAY_PREFIX = "Hermes says, for you to tell the user in your own words: "
        private const val INPUT_DELTA = "session.input_transcript.delta"
        private const val OUTPUT_DELTA = "session.output_transcript.delta"
        private val STARTED = buildJsonObject { put("type", "session.started") }.toString()
        private val bridgeJson = Json { ignoreUnknownKeys = true }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private fun transcript(type: String, delta: String, startMs: Long?, endMs: Long?) = buildJsonObject {
            put("type", type)
            put("delta", delta)
            startMs?.let { put("start_ms", it) }
            endMs?.let { put("end_ms", it) }
        }.toString()

        private fun delegation(id: String) = buildJsonObject {
            put("type", "session.delegation.created")
            put("delegation", buildJsonObject { put("id", id) })
        }.toString()

        private fun failure(message: String) = buildJsonObject {
            put("type", "error")
            put("error", buildJsonObject { put("message", message) })
        }.toString()
    }
}
