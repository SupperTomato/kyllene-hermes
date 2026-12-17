package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Tidies dictated text with the gateway's one-shot model call (`llm.oneshot`): punctuation, capitals, false starts and
 * fillers, the words and their language kept. A live chat lends its model ([runtimeSessionId]); otherwise the
 * profile's auxiliary task model does it.
 */
class DictationTidyApi(private val connection: GatewayConnection) {

    /** [text] tidied, or null when the gateway gave nothing back. Throws [RpcException] when it can't be asked. */
    suspend fun tidy(gateway: GatewayUrl, profile: String?, runtimeSessionId: String?, text: String): String? {
        val client = (connection.state.value as? ConnectionState.Connected)?.takeIf { it.gateway == gateway }?.client
            ?: throw RpcException(0, "Not connected to the gateway.")
        val reply = client.request(
            "llm.oneshot",
            buildJsonObject {
                put("instructions", TIDY_INSTRUCTIONS)
                put("input", text)
                put("temperature", 0.0)
                put("max_tokens", (text.length * 2).coerceIn(256, 4_096))
                runtimeSessionId?.let { put("session_id", it) }
                profile?.let { put("profile", it) }
            },
            timeoutMs = TIDY_TIMEOUT_MS,
        ) as? JsonObject
        return reply?.get("text")?.jsonPrimitive?.contentOrNull?.let(::tidiedText)
    }

    private companion object {
        const val TIDY_TIMEOUT_MS = 45_000L
    }
}

/** What a model wrote back, as the composer takes it: no quotes or code fence around it; null for nothing. */
fun tidiedText(reply: String): String? {
    var text = reply.trim()
    if (text.startsWith("```")) text = text.removePrefix("```").substringAfter('\n', "").removeSuffix("```").trim()
    val quotes = listOf("\"" to "\"", "“" to "”", "「" to "」")
    // Only quotes around the whole of it: one opening quote, or for a straight quote, the pair.
    quotes.firstOrNull { (open, close) ->
        text.length > 1 && text.startsWith(open) && text.endsWith(close) && text.count { it == open[0] } == (if (open == close) 2 else 1)
    }
        ?.let { text = text.substring(1, text.length - 1).trim() }
    return text.takeIf { it.isNotEmpty() }
}

internal const val TIDY_INSTRUCTIONS =
    "You clean up dictated text. Fix punctuation, capitalisation and obvious speech-to-text mistakes; drop filler " +
        "words, false starts and repeated words. Keep the meaning, the wording and the language it was said in; " +
        "don't answer it, summarise it or add anything. Reply with the cleaned text only."
