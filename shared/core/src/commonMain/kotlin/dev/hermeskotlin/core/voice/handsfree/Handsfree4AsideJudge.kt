package dev.hermeskotlin.core.voice.handsfree

import dev.hermeskotlin.core.connection.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The quick check for room asides (R4-1-4; Radio's Judge, Apache-2.0, asked one closed question): was this line said to
 * Hermes, or to someone in the room? One `llm.oneshot` on the gateway's small task model, with no session, so nothing
 * is added to any chat; null on a timeout ([TIMEOUT_MS]), an error, an unclear answer or no connection, and the
 * phone's own rules decide instead.
 *
 * Cost: one auxiliary-model call per line that doesn't call Hermes by name: the instructions (~120 tokens), the line and
 * the last reply's end (at most [MAX_REPLY_CHARS] characters), and one word back.
 */
class Handsfree4AsideJudge(private val request: suspend (method: String, params: JsonObject, timeoutMs: Long) -> JsonObject?) {
    suspend fun judge(line: String, lastReply: String?, profile: String?): Handsfree4Verdict? {
        if (line.isBlank()) return null
        val params = buildJsonObject {
            put("task", TASK)
            put("instructions", INSTRUCTIONS)
            put("input", judgeInput(line, lastReply))
            put("max_tokens", 4)
            put("temperature", 0.0)
            profile?.let { put("profile", it) }
        }
        val reply = try {
            withTimeoutOrNull(TIMEOUT_MS) { request("llm.oneshot", params, TIMEOUT_MS + 1_000) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        val said = runCatching { reply["text"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: return null
        return verdictOf(said)
    }

    companion object {
        /** The auxiliary task the gateway picks its model by: the cheap one titles are written with. */
        const val TASK = "title_generation"
        const val TIMEOUT_MS = 3_000L
        const val MAX_REPLY_CHARS = 300
        const val MAX_LINE_CHARS = 600

        val INSTRUCTIONS = listOf(
            "You sort single lines a phone's microphone heard during a hands-free voice conversation with an AI assistant called Hermes.",
            "Decide whether LINE was said to the assistant, or to someone else (a person in the room, someone on another call, a TV).",
            "A question, request or answer that follows on from the assistant's last reply is for the assistant.",
            "Talk addressed to a named person, small talk with someone present, or a remark not meant as a request is for the room.",
            "Answer with exactly one word: ASSISTANT or ROOM.",
        ).joinToString(" ")

        fun judgeInput(line: String, lastReply: String?): String = buildString {
            lastReply?.trim()?.takeIf { it.isNotEmpty() }?.let { append("Assistant's last reply (end): ").append(it.takeLast(MAX_REPLY_CHARS)).append('\n') }
            append("LINE: ").append(line.trim().take(MAX_LINE_CHARS))
        }

        /** The one word read back; null when it isn't clearly one of the two. */
        fun verdictOf(said: String): Handsfree4Verdict? {
            val upper = said.uppercase()
            val room = "ROOM" in upper
            val hermes = "ASSISTANT" in upper
            return when {
                room && !hermes -> Handsfree4Verdict.Room
                hermes && !room -> Handsfree4Verdict.ForHermes
                else -> null
            }
        }

        /** Over the app's gateway connection; null answers while it isn't connected. */
        fun over(connection: GatewayConnection): Handsfree4AsideJudge = Handsfree4AsideJudge { method, params, timeoutMs ->
            val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return@Handsfree4AsideJudge null
            client.request(method, params, timeoutMs = timeoutMs) as? JsonObject
        }
    }
}
