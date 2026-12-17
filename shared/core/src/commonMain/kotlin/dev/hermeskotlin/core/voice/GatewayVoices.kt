package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** One voice a picker offers: the [id] the gateway's config stores, a [label], and the [language] it speaks (null: many). */
data class GatewayVoiceChoice(val id: String, val label: String, val language: String? = null)

/**
 * The gateway's text-to-speech as its config has it for one profile: the [provider] (`tts.provider`), the voice
 * ([voice], under [voiceKey]) and the model, where the provider has one.
 */
data class GatewayVoiceSetup(val provider: String, val voice: String, val model: String) {
    val voiceKey: String? get() = GatewayVoiceCatalog.voiceKey(provider)

    /** Whether this voice can speak [language] (a code); true when it isn't known not to. */
    fun speaks(language: String?): Boolean = language == null || GatewayVoiceCatalog.languagesOf(provider, voice, model)?.contains(language) ?: true
}

/**
 * The voices the app can offer for each provider without asking the gateway (after Iris's voice catalogue, Apache-2.0),
 * where each is written in config (`tts.<provider>.voice`, or `voice_id` for the id-keyed ones), and which languages a
 * voice speaks, as far as its name or model says (R3-5-2's warning). ElevenLabs' voices come from the gateway.
 */
object GatewayVoiceCatalog {
    private val ID_KEYED = setOf("elevenlabs", "xai", "mistral", "minimax")

    /** The config key under `tts.<provider>.` that holds the voice; null for a provider with none known. */
    fun voiceKey(provider: String): String? {
        val p = provider.trim().lowercase()
        if (p.isEmpty() || p == "neutts") return null
        return if (p in ID_KEYED) "voice_id" else "voice"
    }

    /** The config key under `tts.<provider>.` that holds its model. */
    fun modelKey(provider: String): String = if (provider.trim().lowercase() == "elevenlabs") "model_id" else "model"

    fun builtIn(provider: String): List<GatewayVoiceChoice> = when (provider.trim().lowercase()) {
        "openai" -> OPENAI.map { GatewayVoiceChoice(it, label(it)) }
        "edge" -> EDGE.map { GatewayVoiceChoice(it, label(it), edgeLanguage(it)) }
        "gemini" -> GEMINI.map { GatewayVoiceChoice(it, it) }
        "piper" -> PIPER.map { GatewayVoiceChoice(it, it, piperLanguage(it)) }
        else -> emptyList()
    }

    /** The voices of GPT-Live calls (`voice.gpt_live.voice`). */
    val gptLive: List<GatewayVoiceChoice> get() = GPT_LIVE.map { GatewayVoiceChoice(it, label(it)) }

    /**
     * The languages [voice] of [provider] speaks, by its name (an Edge or Piper voice names its locale) or its [model]
     * (ElevenLabs' English-only models, KittenTTS); null when it speaks many, or isn't known.
     */
    fun languagesOf(provider: String, voice: String, model: String = ""): Set<String>? = when (provider.trim().lowercase()) {
        "edge" -> if (voice.contains("Multilingual", ignoreCase = true)) null else edgeLanguage(voice)?.let(::setOf)
        "piper" -> piperLanguage(voice)?.let(::setOf)
        "kittentts", "neutts" -> setOf("en")
        "elevenlabs" -> if (model.trim().lowercase().let { it.startsWith("eleven_monolingual") || it.startsWith("eleven_english") || it == "eleven_turbo_v2" || it == "eleven_flash_v2" }) setOf("en") else null
        else -> null
    }

    /** "marin" → "Marin"; "en-US-AriaNeural" → "Aria (en-US)". */
    fun label(id: String): String {
        val locale = Regex("^([a-z]{2,3}-[A-Z]{2})-(.+)$").find(id)
        if (locale != null) {
            val name = locale.groupValues[2].removeSuffix("Neural").ifEmpty { id }
            return "$name (${locale.groupValues[1]})"
        }
        return id.replaceFirstChar { it.uppercase() }
    }

    private fun edgeLanguage(voice: String): String? = Regex("^([a-z]{2,3})-[A-Z]{2}-").find(voice)?.groupValues?.get(1)?.let { if (it == "cmn") "zh" else it }

    private fun piperLanguage(voice: String): String? = Regex("^([a-z]{2,3})_[A-Z]{2}-").find(voice)?.groupValues?.get(1)

    private val OPENAI = listOf("alloy", "ash", "ballad", "cedar", "coral", "echo", "fable", "marin", "nova", "onyx", "sage", "shimmer", "verse")
    private val GPT_LIVE = listOf("marin", "cedar", "alloy", "ash", "ballad", "coral", "echo", "sage", "shimmer", "verse")
    private val EDGE = listOf(
        "en-US-AriaNeural", "en-US-JennyNeural", "en-US-GuyNeural", "en-US-AndrewNeural", "en-US-BrianNeural", "en-US-EmmaNeural",
        "en-US-AvaMultilingualNeural", "en-US-AndrewMultilingualNeural", "en-GB-SoniaNeural", "en-GB-RyanNeural",
        "zh-CN-XiaoxiaoNeural", "zh-CN-XiaoyiNeural", "zh-CN-YunxiNeural", "zh-CN-YunjianNeural", "zh-TW-HsiaoChenNeural", "zh-HK-HiuMaanNeural",
        "ja-JP-NanamiNeural", "ko-KR-SunHiNeural", "de-DE-KatjaNeural", "fr-FR-DeniseNeural", "es-ES-ElviraNeural",
        "hu-HU-NoemiNeural", "pt-BR-FranciscaNeural",
    )
    private val GEMINI = listOf("Kore", "Puck", "Charon", "Fenrir", "Aoede", "Leda", "Orus", "Zephyr")
    private val PIPER = listOf(
        "en_US-lessac-medium", "en_US-amy-medium", "en_US-ryan-medium", "en_GB-alba-medium", "zh_CN-huayan-medium",
        "de_DE-thorsten-medium", "fr_FR-siwis-medium", "es_ES-davefx-medium", "hu_HU-anna-medium", "pt_BR-faber-medium",
    )
}

/** [values] (`GET /api/config`) read for its text-to-speech; null when it names no provider. */
fun gatewayVoiceSetup(values: JsonObject): GatewayVoiceSetup? {
    val tts = (values["tts"] as? JsonObject) ?: return null
    val provider = (tts["provider"] as? JsonPrimitive)?.content?.trim().orEmpty()
    if (provider.isEmpty()) return null
    val section = tts[provider] as? JsonObject
    val key = GatewayVoiceCatalog.voiceKey(provider)
    val voice = key?.let { (section?.get(it) as? JsonPrimitive)?.content }.orEmpty()
    val model = (section?.get(GatewayVoiceCatalog.modelKey(provider)) as? JsonPrimitive)?.content.orEmpty()
    return GatewayVoiceSetup(provider, voice, model)
}

/** The change to `PUT /api/config` that makes [voice] the voice of [provider]. */
fun gatewayVoicePatch(provider: String, voice: String): JsonObject? {
    val key = GatewayVoiceCatalog.voiceKey(provider) ?: return null
    return buildJsonObject { put("tts", buildJsonObject { put(provider, buildJsonObject { put(key, voice) }) }) }
}

/** [current] first when the list doesn't have it (a voice typed into config), then [choices]. */
fun gatewayVoiceChoices(choices: List<GatewayVoiceChoice>, current: String): List<GatewayVoiceChoice> =
    if (current.isBlank() || choices.any { it.id == current }) choices else listOf(GatewayVoiceChoice(current, current)) + choices

/** The ElevenLabs voices the gateway's key can use (`GET /api/audio/elevenlabs/voices`); [available] false without a key. */
@Serializable
data class ElevenLabsVoices(val available: Boolean = false, val voices: List<ElevenLabsVoice> = emptyList(), val error: String? = null)

@Serializable
data class ElevenLabsVoice(@SerialName("voice_id") val voiceId: String, val name: String = "", val label: String = "")

/** A sample of a voice; [inVoice] false when the gateway played its current voice instead (one without the change). */
class GatewayVoiceSample(val audio: SpokenAudio, val inVoice: Boolean)

@Serializable
private data class SampleRequest(val text: String, val voice: String? = null, val provider: String? = null)

@Serializable
private data class SampleResponse(
    @SerialName("data_url") val dataUrl: String = "",
    @SerialName("mime_type") val mimeType: String? = null,
    val voice: String? = null,
)

/**
 * The gateway's voices: the ElevenLabs list, a sample line in a voice (`POST /api/audio/speak` with `voice`, which the
 * gateway change in server-patches/port3-voice-output3 adds; an older gateway ignores it and speaks in its current
 * voice, which [GatewayVoiceSample.inVoice] says), and reading and changing the profile's voice through its config.
 */
class GatewayVoicesApi(private val client: HttpClient, private val config: ConfigApi) {
    private val cacheLock = Mutex()
    private val setups = HashMap<String, Pair<Long, GatewayVoiceSetup?>>()

    suspend fun elevenLabsVoices(url: GatewayUrl, profile: String?): ApiResult<ElevenLabsVoices> = apiCall {
        client.get(url.resolve("api/audio/elevenlabs/voices")) { profile?.let { parameter("profile", it) } }
    }.map { HermesJson.decodeFromString(ElevenLabsVoices.serializer(), it.bodyAsText()) }

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun sample(url: GatewayUrl, profile: String?, text: String, provider: String, voice: String): ApiResult<GatewayVoiceSample> = apiCall {
        client.post(url.resolve("api/audio/speak")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(SampleRequest(text, voice, provider))
        }
    }.map { response ->
        val body = HermesJson.decodeFromString(SampleResponse.serializer(), response.bodyAsText())
        val mime = body.mimeType ?: body.dataUrl.substringAfter("data:").substringBefore(';').ifBlank { "audio/mpeg" }
        GatewayVoiceSample(SpokenAudio(Base64.decode(body.dataUrl.substringAfter("base64,")), mime), inVoice = body.voice == voice)
    }

    /** The profile's text-to-speech as its config says now. */
    suspend fun setup(url: GatewayUrl, profile: String?): ApiResult<GatewayVoiceSetup?> = config.values(url, profile).map { gatewayVoiceSetup(it) }

    /**
     * [setup], kept for [maxAgeMs] (read aloud asks before each reply); null when it can't be read. [now] is a
     * monotonic clock in ms.
     */
    suspend fun cachedSetup(url: GatewayUrl, profile: String?, now: Long, maxAgeMs: Long = 10 * 60_000L): GatewayVoiceSetup? {
        val k = key(url, profile)
        cacheLock.withLock { setups[k]?.let { (at, setup) -> if (now - at in 0..maxAgeMs) return setup } }
        val read = (setup(url, profile) as? ApiResult.Success)?.value
        cacheLock.withLock { setups[k] = now to read }
        return read
    }

    /** Makes [voice] the profile's voice for [provider]. */
    suspend fun choose(url: GatewayUrl, profile: String?, provider: String, voice: String): ApiResult<Unit> {
        val patch = gatewayVoicePatch(provider, voice) ?: return ApiResult.Failed(400, "No voice setting for $provider")
        return config.save(url, profile, patch).also { if (it is ApiResult.Success) cacheLock.withLock { setups.remove(key(url, profile)) } }
    }

    private fun key(url: GatewayUrl, profile: String?) = "${url.value}|${profile.orEmpty()}"
}
