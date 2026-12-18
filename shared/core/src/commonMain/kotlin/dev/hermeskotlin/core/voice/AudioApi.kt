package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.auth.SignInGate
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.apiCall
import dev.hermeskotlin.core.network.map
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** A synthesized reply: audio bytes and their type (`audio/mpeg`, `audio/ogg`, …). */
class SpokenAudio(val bytes: ByteArray, val mimeType: String)

@Serializable
private data class TranscribeRequest(@SerialName("data_url") val dataUrl: String, @SerialName("mime_type") val mimeType: String)

@Serializable
private data class TranscribeResponse(val transcript: String = "")

@Serializable
private data class SpeakRequest(val text: String)

@Serializable
private data class SpeakResponse(@SerialName("data_url") val dataUrl: String = "", @SerialName("mime_type") val mimeType: String? = null)

@Serializable
private data class LeaseRequest(val lease: String, val active: Boolean)

/**
 * Which voice chat the profile picked (`voice.voice_chat_mode`): Desktop's chained listen → send → read
 * aloud, or GPT-Live, and whether GPT-Live can start (an OpenAI key resolves on the gateway).
 */
@Serializable
data class VoiceLiveStatus(
    val mode: String = "chained",
    val available: Boolean = false,
    val reason: String? = null,
    val model: String? = null,
    val voice: String? = null,
    /** What the profile's config says (`auto` stays `auto`; [mode] is it resolved). Absent on older gateways. */
    val selected: String? = null,
    /** `voice.greeting` is on: the voice says a short line once the call connects. */
    val greeting: Boolean = false,
) {
    /** GPT-Live is picked (or `auto` resolved to it) and can start. */
    val live: Boolean get() = mode == "gpt-live" && available
}

@Serializable
private data class LiveSessionRequest(val sdp: String, val history: List<LiveHistoryMessage>, val engine: String = "gpt-live")

@Serializable
private data class LiveTransport(val sdp: String = "")

@Serializable
private data class LiveSessionResponse(
    val transport: LiveTransport? = null,
    val protocol: String? = null,
    val engine: String? = null,
    @SerialName("release_id") val releaseId: String? = null,
    val greeting: String? = null,
    @SerialName("auth_fallback") val authFallback: JsonElement? = null,
)

@Serializable
private data class LiveReleaseRequest(val engine: String, @SerialName("release_id") val releaseId: String)

/**
 * GPT-Live's answer to this device's offer: the SDP, and the dialect the call's events speak. [releaseId]: the session
 * the gateway opened on the user's behalf (GPT-Live on Nous credits), to end at hang-up ([AudioApi.releaseVoiceLive]).
 * [greeting]: `voice.greeting`'s line, for the voice to say once the call connects ("" when it's off). [authFallback]:
 * the call moved off a credential that couldn't take it.
 */
data class LiveAnswer(
    val sdp: String,
    val protocol: LiveWireProtocol = LiveWireProtocol.Live,
    val engine: String = "gpt-live",
    val releaseId: String? = null,
    val greeting: String = "",
    val authFallback: LiveAuthFallback? = null,
)

/**
 * The gateway's voice relay, the endpoints Desktop's voice chat uses: speech-to-text and
 * text-to-speech run with the profile's configured providers (hermes_cli/web_routers/audio.py).
 */
class AudioApi(
    private val client: HttpClient,
    /** The speech engines picked in Settings › Voice (a Wyoming server, a phone model); null: the gateway's only. */
    private val engines: SpeechEngines? = null,
) {

    /**
     * Transcribes a recording; an empty transcript means nothing was said. The engine picked in Settings writes it
     * down where it can, the gateway otherwise.
     */
    suspend fun transcribe(url: GatewayUrl, audio: ByteArray, mimeType: String, profile: String?): ApiResult<String> =
        engines?.transcribe(url, audio, mimeType)?.let { ApiResult.Success(it.trim()) } ?: transcribeOnGateway(url, audio, mimeType, profile)

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun transcribeOnGateway(url: GatewayUrl, audio: ByteArray, mimeType: String, profile: String?): ApiResult<String> = apiCall {
        client.post(url.resolve("api/audio/transcribe")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(TranscribeRequest("data:$mimeType;base64,${Base64.encode(audio)}", mimeType))
            // Remote providers and long clips take a while.
            waitUpTo(SLOW_MS)
        }
    }.map { it.body<TranscribeResponse>().transcript.trim() }

    /** Voices [text]: by the engine picked in Settings where it can, the gateway otherwise. */
    suspend fun speak(url: GatewayUrl, text: String, profile: String?): ApiResult<SpokenAudio> =
        engines?.speak(url, text)?.let { ApiResult.Success(it) }
            // The speech server picked but out of reach: the phone's own voice reads it, not the gateway (voice4).
            ?: if (engines?.speechServerPicked() == true) ApiResult.Failed(503, SPEECH_SERVER_DOWN)
            // This phone picked (kokoro4): what Kokoro can't voice, the phone's own voice says, never the gateway.
            else if (engines?.phoneVoicePicked() == true) ApiResult.Failed(503, dev.hermeskotlin.core.voice.engines.KOKORO4_ON_PHONE)
            else speakOnGateway(url, text, profile)

    /** How many transcripts were dropped as Whisper's phantoms so far (WhisperPhantoms.kt); 0 without the engines. */
    fun droppedNoise(): Int = engines?.droppedNoise ?: 0

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun speakOnGateway(url: GatewayUrl, text: String, profile: String?): ApiResult<SpokenAudio> = apiCall {
        client.post(url.resolve("api/audio/speak")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(SpeakRequest(text))
            waitUpTo(SLOW_MS)
        }
    }.map { response ->
        val body = response.body<SpeakResponse>()
        val mime = body.mimeType ?: body.dataUrl.substringAfter("data:").substringBefore(';').ifBlank { "audio/mpeg" }
        SpokenAudio(Base64.decode(body.dataUrl.substringAfter("base64,")), mime)
    }

    /**
     * Whether the gateway takes a spoken turn's `voice_playback` note (`GET /api/audio/playback-feedback`, which a
     * gateway change adds alongside it). A gateway without it would refuse the field, so it's only sent where this is true.
     */
    suspend fun playbackFeedback(url: GatewayUrl, profile: String?): Boolean = apiCall {
        client.get(url.resolve("api/audio/playback-feedback")) {
            profile?.let { parameter("profile", it) }
        }
    } is ApiResult.Success

    /** The profile's voice chat mode; a failed read means chained. */
    suspend fun voiceLiveStatus(url: GatewayUrl, profile: String?): ApiResult<VoiceLiveStatus> = apiCall {
        client.get(url.resolve("api/audio/voice-live/status")) {
            profile?.let { parameter("profile", it) }
        }
    }.map { it.body<VoiceLiveStatus>() }

    /**
     * Trades this device's WebRTC offer for GPT-Live's answer. The gateway makes the call with the OpenAI key,
     * which never reaches the phone, and opens the call with [history], the chat so far. A blank SDP: no answer
     * came. The protocol is what the gateway named (`protocol`), the Live API's when it named none.
     *
     * [authority]: the sign-in ([SignInGate]) the history's earlier calls were read for. The request then goes only while
     * nobody can sign in or out, and only if nobody has since; after a sign-in or sign-out it isn't sent at all
     * ([ApiResult.SessionExpired]).
     */
    suspend fun startVoiceLive(
        url: GatewayUrl,
        offerSdp: String,
        history: List<LiveHistoryMessage>,
        profile: String?,
        authority: Long? = null,
    ): ApiResult<LiveAnswer> {
        if (authority == null) return postVoiceLive(url, offerSdp, history, profile)
        // Earlier calls in [history] were read for one sign-in: sent only while that one still holds.
        return SignInGate.holding { epoch -> if (epoch != authority) ApiResult.SessionExpired else postVoiceLive(url, offerSdp, history, profile) }
    }

    private suspend fun postVoiceLive(url: GatewayUrl, offerSdp: String, history: List<LiveHistoryMessage>, profile: String?): ApiResult<LiveAnswer> {
        var rejected: String? = null
        return apiCall {
            client.post(url.resolve("api/audio/voice-live/session")) {
                profile?.let { parameter("profile", it) }
                contentType(ContentType.Application.Json)
                setBody(LiveSessionRequest(offerSdp, history))
                waitUpTo(LIVE_SESSION_MS)
            }.also { response ->
                // A refused key comes back structured (`{kind: api_key_rejected, message, key}`), which the usual
                // error reading can't take: read here, while the body is at hand (Ktor keeps it for a second read).
                if (!response.status.isSuccess()) rejected = liveKeyRejection(runCatching { response.bodyAsText() }.getOrNull())
            }
        }.map { response ->
            val body = response.body<LiveSessionResponse>()
            LiveAnswer(
                body.transport?.sdp.orEmpty(),
                LiveWireProtocol.parse(body.protocol),
                engine = body.engine?.takeIf { it.isNotBlank() } ?: "gpt-live",
                releaseId = body.releaseId?.takeIf { it.isNotBlank() },
                greeting = body.greeting?.trim().orEmpty(),
                authFallback = parseLiveAuthFallback(body.authFallback),
            )
        }.withKeyRejection(rejected)
    }

    /**
     * Ends the session [releaseId] names on [engine] at hang-up (`POST /api/audio/voice-live/release`), so a call
     * billed on Nous credits stops being billed. Best effort: the gateway answers `unknown` for nothing to release.
     */
    suspend fun releaseVoiceLive(url: GatewayUrl, engine: String, releaseId: String, profile: String?): ApiResult<Unit> = apiCall {
        client.post(url.resolve("api/audio/voice-live/release")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(LiveReleaseRequest(engine, releaseId))
            waitUpTo(LEASE_MS)
        }
    }.map { }

    /**
     * Tells the gateway voice input is opening, so it loads a local speech-to-text model before the first
     * transcription rather than inside its timeout (`POST /api/audio/stt-lease`). Releasing is a no-op there: the
     * model is shared and unloads on its own idle timer. A warm-up failure still answers 200.
     */
    suspend fun sttLease(url: GatewayUrl, profile: String?): ApiResult<Unit> = apiCall {
        client.post(url.resolve("api/audio/stt-lease")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(LeaseRequest(STT_LEASE, true))
            waitUpTo(LEASE_MS)
        }
    }.map { }

    /**
     * Tells the gateway a voice surface is active, so it warms the speech engine before the first
     * reply (a local model load would otherwise be dead air), and releases it after.
     */
    suspend fun ttsLease(url: GatewayUrl, active: Boolean, profile: String?): ApiResult<Unit> = apiCall {
        client.post(url.resolve("api/audio/tts-lease")) {
            profile?.let { parameter("profile", it) }
            contentType(ContentType.Application.Json)
            setBody(LeaseRequest(LEASE, active))
            waitUpTo(LEASE_MS)
        }
    }.map { }

    /**
     * Gives the call [millis] in all, silence included: these answers come only once the work is done, and
     * the engine's own read timeout (10 s on OkHttp) would cut them off long before.
     */
    private fun HttpRequestBuilder.waitUpTo(millis: Long) = timeout {
        requestTimeoutMillis = millis
        socketTimeoutMillis = millis
    }

    /**
     * Whether talking over a reply cuts in, and how readily: the profile's `voice.barge_in`,
     * `voice.barge_in_threshold_multiplier` and `voice.barge_in_grace_seconds`. Where they can't be read (offline,
     * say), Hermes's defaults: on, at the stock levels.
     */
    suspend fun bargeIn(url: GatewayUrl, profile: String?): BargeInSettings {
        val config = apiCall {
            client.get(url.resolve("api/config")) {
                profile?.let { parameter("profile", it) }
            }
        }.map { it.body<JsonObject>() }
        val voice = ((config as? ApiResult.Success)?.value?.get("voice") as? JsonObject) ?: return BargeInSettings()
        fun value(key: String) = voice[key] as? JsonPrimitive
        return BargeInSettings(
            enabled = value("barge_in")?.booleanOrNull ?: true,
            multiplier = value("barge_in_threshold_multiplier")?.doubleOrNull,
            graceMs = value("barge_in_grace_seconds")?.doubleOrNull?.takeIf { it >= 0 }?.let { (it * 1000).toLong() }
                ?: BargeInSettings.DEFAULT_GRACE_MS,
        )
    }

    private companion object {
        const val SLOW_MS = 120_000L
        const val LEASE_MS = 180_000L
        const val LIVE_SESSION_MS = 45_000L
        const val LEASE = "android:conversation"
        const val STT_LEASE = "android:voice-input"
    }
}

/** Why the gateway didn’t voice something with the speech server picked but out of reach: the phone’s own voice says it (voice4). */
const val SPEECH_SERVER_DOWN = "The speech server couldn’t voice this."

/** A failed result carries the gateway's sentence about a refused key instead of the bare status. */
private fun <T> ApiResult<T>.withKeyRejection(sentence: String?): ApiResult<T> = when {
    sentence == null || this is ApiResult.Success -> this
    else -> ApiResult.Failed((this as? ApiResult.Failed)?.status ?: 502, sentence)
}
