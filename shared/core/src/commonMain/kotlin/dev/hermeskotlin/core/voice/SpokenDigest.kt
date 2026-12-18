package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * Spoken answer digests and progress in Hermes's own words (voice4, opt-in). In a voice chat, instead of reading the
 * start of a long Markdown reply and pointing to the screen, the gateway's auxiliary model (one-shot, outside the
 * chat: `llm.oneshot` with no session, so the profile's auxiliary task model answers and nothing is added to the
 * transcript) writes a 2-5 sentence spoken version that gives the outcome, numbers and next step. During long turns it
 * writes 1-2 sentence updates from what the agent is doing, never repeating earlier ones, and when the agent pauses for
 * an approval it names the decision needed. The written reply in the chat is unchanged.
 *
 * Prompts, input shape and limits from hermes-workstation-os (https://github.com/CoeusInstitute/hermes-workstation-os
 * @b0b190d, src/main/voice.ts NARRATOR_INSTRUCTIONS, buildNarrateInput, cleanNarration; MIT, Coeus Institute).
 */

/** What the narrator is asked for. */
enum class NarrationKind { Progress, Final, Prompt }

/** What one narration is written from. All of it stays on the gateway, as the chat itself does. */
data class NarrationInput(
    val kind: NarrationKind,
    /** What the user asked, said aloud. */
    val request: String? = null,
    /** The reply (Final), the agent's latest thinking and findings (Progress), or the question (Prompt). */
    val text: String? = null,
    /** Recent tool activity, oldest first. */
    val tools: List<String> = emptyList(),
    /** Lines already spoken this turn, which must not be said again. */
    val earlier: List<String> = emptyList(),
)

internal const val NARRATOR_IDENTITY =
    "You are Hermes, speaking directly to the user aloud in first person (\"I\", \"I'm\", \"my\"). " +
        "Never speak in third person and never refer to yourself as \"Hermes\" as if describing someone else. " +
        "Be articulate, direct, and high-signal: omit boilerplate, trivia, file paths, command syntax, markdown, and robotic filler. " +
        "Answer in the language the user's request is in. "

internal fun narratorInstructions(kind: NarrationKind): String = NARRATOR_IDENTITY + when (kind) {
    NarrationKind.Progress ->
        "Give ONE or TWO concise, articulate spoken sentences (under 45 words) with brief context on what you are currently working on and any concrete insight, finding, or decision you just uncovered. " +
            "Draw real substance from your current thinking and findings rather than generic status chatter. " +
            "If a long process is still running from an earlier update, briefly explain what it is checking or waiting on without repeating earlier phrasing. " +
            "NEVER announce or repeat elapsed session time, timers, or how many seconds or minutes have passed. " +
            "No quotes, no raw tool names, and no filler."
    NarrationKind.Final ->
        "Deliver the real answer directly aloud in 2 to 5 articulate, natural sentences (up to 120 words). " +
            "Start with brief context on what you just did or checked, then state the actual outcome, key numbers, decisions, or next steps while leaving out anything unimportant. " +
            "NEVER punt to the screen or say the answer is in the chat response (never say \"check the chat\", \"see the written response\", or \"details are in chat\"). " +
            "Only mention a table, diff, or file briefly after you have already spoken the substantive takeaway."
    NarrationKind.Prompt ->
        "Give ONE direct, articulate spoken alert (under 25 words) letting the user know you paused and need their input or approval, with brief context on what you are doing and the exact decision needed."
}

/** Collapses whitespace and cuts [value] to [max] characters. */
private fun field(value: String?, max: Int): String = value.orEmpty().replace(WHITESPACE_RUN, " ").trim().take(max)

/** [value]'s head and tail when it's long, joined with an ellipsis. */
private fun headTail(value: String?, head: Int, tail: Int): String {
    val norm = value.orEmpty().replace(WHITESPACE_RUN, " ").trim()
    if (norm.length <= head + tail + 12) return norm
    return norm.take(head) + " … " + norm.takeLast(tail)
}

private val WHITESPACE_RUN = Regex("""\s+""")

/** The model's input for [input]: the request, recent activity, what was said already, and the text. */
fun buildNarrationInput(input: NarrationInput): String {
    val parts = ArrayList<String>()
    field(input.request, 300).takeIf { it.isNotEmpty() }?.let { parts += "User request: $it" }
    val tools = input.tools.map { field(it, 140) }.filter { it.isNotEmpty() }.takeLast(12)
    if (tools.isNotEmpty()) parts += "Recent activity:\n- " + tools.joinToString("\n- ")
    val earlier = input.earlier.map { field(it, 160) }.filter { it.isNotEmpty() }.takeLast(4)
    if (earlier.isNotEmpty()) parts += "Already spoken (do NOT repeat):\n- " + earlier.joinToString("\n- ")
    val text = headTail(input.text, 2_200, 3_300)
    if (text.isNotEmpty()) {
        parts += when (input.kind) {
            NarrationKind.Prompt -> "Pause prompt: $text"
            NarrationKind.Progress -> "Current thinking and findings:\n$text"
            NarrationKind.Final -> "Assistant output:\n$text"
        }
    }
    return parts.joinToString("\n\n")
}

/** What the model wrote, as the voice says it: no quotes around it, no Markdown marks, single spaces. */
fun cleanNarration(raw: String): String = raw
    .trim()
    .trim('"', '\'', '`', '“', '”')
    .replace(NARRATION_MARKS, "")
    .replace(WHITESPACE_RUN, " ")
    .trim()

private val NARRATION_MARKS = Regex("""[*_~`#]""")

/**
 * Whether a finished reply is worth a digest rather than being read as it is: it's long to hear ([DIGEST_MIN_CHARS]
 * of speakable text), or it holds what a voice can't read well (a table, a code block, a list of many items).
 */
fun digestWorthy(reply: String): Boolean {
    val spoken = speakableText(reply)
    if (spoken.length >= DIGEST_MIN_CHARS) return true
    if ("```" in reply) return true
    if (reply.lineSequence().count { it.trimStart().startsWith("|") } >= 2) return true
    return reply.lineSequence().count { LIST_ITEM.containsMatchIn(it) } >= 4
}

private val LIST_ITEM = Regex("""^\s*(?:[-*+]|\d+[.)])\s+""")

/** A reply shorter than this, in speakable characters, is read as it is: about 20 seconds of speech. */
const val DIGEST_MIN_CHARS = 320

/**
 * Asks the gateway's one-shot model for spoken lines ([NarrationKind]). Every call has its own deadline (12 s for a
 * progress line, 16 s for a digest, 10 s for an alert, as the source's) and answers null on a timeout, an error, or no
 * gateway connection: the voice then says what it would have said without it.
 *
 * Cost: one auxiliary-model call per digest (up to ~5,500 characters in, 420 tokens out), and one per model-written
 * progress line (180 tokens out; at most [MAX_PROGRESS_CALLS] a turn) or pause alert (180 out).
 */
class SpokenNarrator(private val request: suspend (method: String, params: JsonObject, timeoutMs: Long) -> JsonObject?) {
    suspend fun narrate(input: NarrationInput, profile: String?): String? {
        val text = buildNarrationInput(input)
        if (text.isBlank()) return null
        val limit = when (input.kind) {
            NarrationKind.Progress -> PROGRESS_MS
            NarrationKind.Final -> FINAL_MS
            NarrationKind.Prompt -> PROMPT_MS
        }
        val params = buildJsonObject {
            put("task", TASK)
            put("instructions", narratorInstructions(input.kind))
            put("input", text)
            put("max_tokens", if (input.kind == NarrationKind.Final) 420 else 180)
            put("temperature", 0.35)
            profile?.let { put("profile", it) }
        }
        val reply = try {
            withTimeoutOrNull(limit) { request("llm.oneshot", params, limit + 2_000) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        val said = runCatching { reply["text"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: return null
        return cleanNarration(said).takeIf { hasWordsToSay(it) }?.take(MAX_SPOKEN_CHARS)
    }

    companion object {
        /** The auxiliary task the gateway picks the model by: the cheap one titles are written with. */
        const val TASK = "title_generation"
        const val PROGRESS_MS = 12_000L
        const val FINAL_MS = 16_000L
        const val PROMPT_MS = 10_000L
        const val MAX_PROGRESS_CALLS = 4
        const val MAX_SPOKEN_CHARS = 1_200

        /** Over the app's gateway connection; null (no narration) while it isn't connected. */
        fun over(connection: GatewayConnection): SpokenNarrator = SpokenNarrator { method, params, timeoutMs ->
            val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return@SpokenNarrator null
            client.request(method, params, timeoutMs = timeoutMs) as? JsonObject
        }
    }
}
