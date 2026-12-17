package dev.hermeskotlin.core.magpie

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.ceil

// The Playground tab: `GET /playground` lists the chat models (with prices) and speech models it can try;
// `POST /playground/chat` sends one prompt to up to three models, `POST /playground/speech` speaks a short text.
// Both POSTs cost money and run only from an explicit tap; their results stay in memory, never saved.

/** `/playground`: the chat models Hermes's key lists, the speech models, and Hermes's own model. */
@Serializable
data class PlaygroundReply(
    val chat: List<PlaygroundChatModel> = emptyList(),
    val speech: List<PlaygroundSpeechModel> = emptyList(),
    @SerialName("hermes_model") val hermesModel: String = "",
) {
    fun model(id: String): PlaygroundChatModel? = chat.firstOrNull { it.id == id }
}

/**
 * A chat model: its [id], display [name] (blank when it's the id), list prices per 1M tokens in and out (null when
 * Magpie lists none) and its [context] window. The plugin sends each as a row `[id, name, in, out, context]`.
 */
@Serializable(with = PlaygroundChatModelSerializer::class)
data class PlaygroundChatModel(
    val id: String = "",
    val name: String = "",
    val priceIn: Double? = null,
    val priceOut: Double? = null,
    val context: Long? = null,
) {
    val label: String get() = name.ifBlank { id }
    val priced: Boolean get() = priceIn != null || priceOut != null
}

@Serializable
data class PlaygroundSpeechModel(val id: String = "", val name: String = "", val free: Boolean = false)

/** `/playground/chat`'s reply: one result per model asked, and the output limit it used. */
@Serializable
data class PlaygroundChatReply(
    val results: List<PlaygroundResult> = emptyList(),
    @SerialName("max_tokens") val maxTokens: Int = 0,
)

/** One model's answer: the [text], how long it took ([ms]), tokens in and out, speed, [cost], or the [error]. */
@Serializable
data class PlaygroundResult(
    val model: String = "",
    val ok: Boolean = false,
    val ms: Double? = null,
    val text: String = "",
    /** Whether the model thought before answering. */
    val reasoning: Boolean = false,
    @SerialName("in") val tokensIn: Long = 0,
    @SerialName("out") val tokensOut: Long = 0,
    val cached: Long = 0,
    /** Output tokens per second over the whole request. */
    val tps: Double? = null,
    val cost: Double? = null,
    /** `stop`, `length` (cut at the output limit)… */
    val finish: String = "",
    /** The model that actually answered, when Magpie routed elsewhere. */
    val served: String = "",
    val error: String = "",
) {
    val answered: Boolean get() = ok && text.isNotBlank()
    val cutOff: Boolean get() = finish == "length"
}

/** `/playground/speech`'s reply: the audio as base64 with its type, size and how long it took. */
@Serializable
data class PlaygroundSpeechReply(
    val ok: Boolean = false,
    val mime: String = "audio/mpeg",
    val bytes: Long = 0,
    val ms: Double? = null,
    val audio: String = "",
) {
    /** The audio decoded, or null when there's none or it isn't base64. */
    @OptIn(ExperimentalEncodingApi::class)
    fun audioBytes(): ByteArray? = audio.takeIf { ok && it.isNotBlank() }?.let { runCatching { Base64.decode(it) }.getOrNull() }
}

object Playground {
    const val ROUTE = "playground"
    const val CHAT_ROUTE = "playground/chat"
    const val SPEECH_ROUTE = "playground/speech"
    const val MAX_MODELS = 3
    const val PROMPT_MAX = 8000
    const val SYSTEM_MAX = 4000
    const val SPEECH_MAX = 300
    val OUTPUT_LIMITS = listOf(200, 400, 1000, 2000)
    val VOICES = listOf("alloy", "echo", "fable", "nova", "onyx", "shimmer")

    /** The chat run's body; `run: true` is what tells the plugin a person pressed Run. */
    fun chatBody(models: List<String>, prompt: String, system: String, maxTokens: Int): JsonObject = buildJsonObject {
        put("run", true)
        putJsonArray("models") { models.filter { it.isNotBlank() }.take(MAX_MODELS).forEach { add(JsonPrimitive(it)) } }
        put("prompt", prompt.take(PROMPT_MAX))
        put("system", system.take(SYSTEM_MAX))
        put("max_tokens", maxTokens.coerceIn(1, OUTPUT_LIMITS.last()))
    }

    /** The voice preview's body. */
    fun speechBody(model: String, voice: String, text: String): JsonObject = buildJsonObject {
        put("run", true)
        put("model", model)
        put("voice", voice.trim().take(60).ifBlank { VOICES.first() })
        put("text", text.trim().take(SPEECH_MAX))
    }

    /** The models picked first: Hermes's own and the next in the list, or the list's first two. */
    fun defaultModels(reply: PlaygroundReply): List<String> {
        val hermes = reply.model(reply.hermesModel)?.id
        val others = reply.chat.map { it.id }.filter { it != hermes }
        return (listOfNotNull(hermes) + others).take(2)
    }

    /** Up to [limit] chat models whose id or name holds [needle]; none for a blank needle. */
    fun search(models: List<PlaygroundChatModel>, needle: String, limit: Int = 8): List<PlaygroundChatModel> {
        val text = needle.trim().lowercase()
        if (text.isEmpty()) return emptyList()
        return models.filter { text in it.id.lowercase() || text in it.name.lowercase() }.take(limit)
    }

    /** Tokens for [text], at about four characters a token. */
    fun estimateTokens(text: String): Long = ceil(text.length / 4.0).toLong()

    /**
     * What a run may cost at most: the prompt's tokens (plus a few for the message frame) at each model's input price,
     * and the full output limit at its output price; [unknown] models without a listed price.
     */
    fun estimate(models: List<PlaygroundChatModel?>, prompt: String, system: String, maxTokens: Int): PlaygroundEstimate {
        val tokensIn = estimateTokens(prompt) + estimateTokens(system) + 8
        var cost = 0.0
        var unknown = 0
        models.forEach { m ->
            if (m != null && m.priced) cost += (tokensIn * (m.priceIn ?: 0.0) + maxTokens * (m.priceOut ?: 0.0)) / 1_000_000
            else unknown += 1
        }
        return PlaygroundEstimate(tokensIn, cost, unknown)
    }

    /** The fastest and cheapest of a run's answers, when there's more than one to compare. */
    fun best(results: List<PlaygroundResult>): PlaygroundBest {
        val answered = results.filter { it.answered }
        val timed = answered.filter { it.ms != null }
        val costed = answered.filter { it.cost != null }
        return PlaygroundBest(
            fastest = if (timed.size > 1) timed.minBy { it.ms!! }.model else null,
            cheapest = if (costed.size > 1) costed.minBy { it.cost!! }.model else null,
        )
    }
}

data class PlaygroundEstimate(val tokensIn: Long, val cost: Double, val unknown: Int)

data class PlaygroundBest(val fastest: String?, val cheapest: String?)

/** Reads a chat model from the plugin's row `[id, name, in, out, context]`, or from an object with those names. */
internal object PlaygroundChatModelSerializer : KSerializer<PlaygroundChatModel> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): PlaygroundChatModel {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return PlaygroundChatModel()
        return when (element) {
            is JsonArray -> PlaygroundChatModel(
                id = element.getOrNull(0).playgroundText(),
                name = element.getOrNull(1).playgroundText(),
                priceIn = element.getOrNull(2).playgroundNumber(),
                priceOut = element.getOrNull(3).playgroundNumber(),
                context = element.getOrNull(4).playgroundNumber()?.toLong()?.takeIf { it > 0 },
            )
            is JsonObject -> PlaygroundChatModel(
                id = element["id"].playgroundText(),
                name = element["name"].playgroundText(),
                priceIn = element["in"].playgroundNumber(),
                priceOut = element["out"].playgroundNumber(),
                context = element["context"].playgroundNumber()?.toLong()?.takeIf { it > 0 },
            )
            else -> PlaygroundChatModel(id = element.playgroundText())
        }
    }

    override fun serialize(encoder: Encoder, value: PlaygroundChatModel) {
        val row = buildJsonArray {
            add(JsonPrimitive(value.id))
            add(JsonPrimitive(value.name))
            add(value.priceIn?.let(::JsonPrimitive) ?: JsonNull)
            add(value.priceOut?.let(::JsonPrimitive) ?: JsonNull)
            add(value.context?.let(::JsonPrimitive) ?: JsonNull)
        }
        (encoder as? JsonEncoder)?.encodeJsonElement(row) ?: encoder.encodeString(row.toString())
    }
}

internal fun JsonElement?.playgroundText(): String = ((this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull).orEmpty()

internal fun JsonElement?.playgroundNumber(): Double? =
    (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }
