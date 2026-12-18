package dev.hermeskotlin.core.apiserver

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.voice.SpokenAudio
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/*
 * endpoints4: gateway voice on the API server. The api_server serves no audio routes of its own; the hermes-audio-api
 * plugin (server-patches/port4-endpoints4) adds the dashboard's three (`/api/audio/speak`, `/transcribe`,
 * `/voice-config`) and mirrors them under `/v1/audio/` for proxies that pass only `/v1`. The app asks which (if any)
 * once a page opens, as romeomile/Hermes-Android-Linux's HermesVoice.kt does (MIT), and falls back to the phone.
 */

/** Whether an API server has Hermes's voices. */
sealed interface ApiServerVoiceSupport {
    /** The plugin answers under [base] (`api/audio` or `v1/audio`). [tts]/[stt]: the providers it names, if any. */
    data class Routes(val base: String, val tts: String? = null, val stt: String? = null) : ApiServerVoiceSupport

    /** Neither `/api/audio/voice-config` nor `/v1/audio/voice-config` is there: the plugin isn't installed. */
    data object Missing : ApiServerVoiceSupport

    /** The server didn't say (unreachable, an error): tried again next time. */
    data class Unknown(val reason: String) : ApiServerVoiceSupport
}

/**
 * Another engine that voices replies in place of the gateway, as Settings › Voice picks it: voice4's OpenAI-compatible
 * speech server or a Wyoming server (SpeechEngines). Null from [voice] means none is picked, or it failed; [exclusive]
 * means the user picked one that must not fall back to the gateway (voice4's speech server: the phone's voice instead).
 */
interface ApiServerPickedVoice {
    suspend fun voice(access: ApiServerAccess, text: String): SpokenAudio?

    fun exclusive(): Boolean = false

    /** Writes a recording down where the picked engine can (a Wyoming or on-phone model); null for the server's. */
    suspend fun transcribe(access: ApiServerAccess, audio: ByteArray, mimeType: String): String? = null
}

/** The API server's voice routes (the hermes-audio-api plugin), behind its key, with [picked] tried first. */
class ApiServerVoice(private val client: HttpClient, private val picked: ApiServerPickedVoice? = null) {

    /** Asks `/api/audio/voice-config`, then `/v1/audio/voice-config`; a 404 or 405 on both means the plugin is missing. */
    suspend fun support(access: ApiServerAccess): ApiServerVoiceSupport {
        var missing = 0
        for (base in BASES) {
            val response = try {
                client.get(access.url.resolve("$base/voice-config")) {
                    header(HttpHeaders.Authorization, "Bearer ${access.key}")
                    timeout { requestTimeoutMillis = CONFIG_MS }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return ApiServerVoiceSupport.Unknown(e.message ?: e::class.simpleName.orEmpty())
            }
            val code = response.status.value
            if (code == 404 || code == 405) {
                missing++
                continue
            }
            if (!response.status.isSuccess()) return ApiServerVoiceSupport.Unknown("HTTP $code")
            val json = runCatching { HermesJson.parseToJsonElement(response.bodyAsText()) as? JsonObject }.getOrNull()
                ?: return ApiServerVoiceSupport.Unknown("not JSON")
            return ApiServerVoiceSupport.Routes(base, json.obj("tts")?.str("provider"), json.obj("stt")?.str("provider"))
        }
        return if (missing == BASES.size) ApiServerVoiceSupport.Missing else ApiServerVoiceSupport.Unknown("")
    }

    /**
     * [text] as speech: the engine picked in Settings first, then the server's own voice when [support] has its routes.
     * Null: read it with the phone's own voice.
     */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun speak(access: ApiServerAccess, support: ApiServerVoiceSupport, text: String): SpokenAudio? {
        picked?.voice(access, text)?.let { return it }
        if (picked?.exclusive() == true) return null
        val routes = support as? ApiServerVoiceSupport.Routes ?: return null
        val response = client.post(access.url.resolve("${routes.base}/speak")) {
            header(HttpHeaders.Authorization, "Bearer ${access.key}")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("text", text) }.toString())
            timeout { requestTimeoutMillis = SLOW_MS; socketTimeoutMillis = SLOW_MS }
        }
        if (!response.status.isSuccess()) throw ApiServerException("The server couldn’t voice this (HTTP ${response.status.value}).", response.status.value)
        val json = HermesJson.parseToJsonElement(response.bodyAsText()) as? JsonObject ?: throw ApiServerException("The server answered without audio.")
        val dataUrl = json.str("data_url").orEmpty()
        if (!dataUrl.startsWith("data:") || "base64," !in dataUrl) throw ApiServerException("The server answered without audio.")
        val mime = json.str("mime_type") ?: dataUrl.substringAfter("data:").substringBefore(';').ifBlank { "audio/mpeg" }
        return SpokenAudio(Base64.decode(dataUrl.substringAfter("base64,")), mime)
    }

    /** What was said in [audio]: the picked engine first, then the server's speech-to-text. Null when neither can. */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun transcribe(access: ApiServerAccess, support: ApiServerVoiceSupport, audio: ByteArray, mimeType: String): String? {
        picked?.transcribe(access, audio, mimeType)?.let { return it.trim() }
        val routes = support as? ApiServerVoiceSupport.Routes ?: return null
        val response = client.post(access.url.resolve("${routes.base}/transcribe")) {
            header(HttpHeaders.Authorization, "Bearer ${access.key}")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("data_url", "data:$mimeType;base64,${Base64.encode(audio)}")
                put("mime_type", mimeType)
            }.toString())
            timeout { requestTimeoutMillis = SLOW_MS; socketTimeoutMillis = SLOW_MS }
        }
        if (!response.status.isSuccess()) throw ApiServerException("The server couldn’t write this down (HTTP ${response.status.value}).", response.status.value)
        val json = HermesJson.parseToJsonElement(response.bodyAsText()) as? JsonObject
        return json?.str("transcript").orEmpty().trim()
    }

    private companion object {
        val BASES = listOf("api/audio", "v1/audio")
        const val CONFIG_MS = 10_000L
        const val SLOW_MS = 120_000L
    }
}
