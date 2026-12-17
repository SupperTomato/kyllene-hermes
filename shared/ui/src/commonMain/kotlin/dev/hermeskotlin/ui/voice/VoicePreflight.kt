package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.LIVE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.wav
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The voice call preflight (R3-9-3), after iris's chainedPreflight (Apache-2.0, shreyas-kamat @8e340f4): before a
 * chained voice chat listens, it checks the gateway, then speech-to-text (300 ms of silence, which passes with an empty
 * transcript), then text-to-speech (a word voiced), each within a time limit. The first that fails names itself, and the
 * chat doesn't start: a broken speech service shows before anyone has spoken, not after.
 */

/** The checks a preflight makes, on the gateway's own endpoints; tests give their own. */
internal interface VoicePreflightChecks {
    suspend fun agent(): Boolean

    suspend fun hears(): Boolean

    suspend fun speaks(): Boolean
}

/** [VoicePreflightChecks] on [audio] for [gateway]'s [profile]. */
internal class GatewayVoicePreflight(private val audio: AudioApi, private val gateway: GatewayUrl, private val profile: String?) : VoicePreflightChecks {
    override suspend fun agent(): Boolean = audio.voiceLiveStatus(gateway, profile) is ApiResult.Success

    override suspend fun hears(): Boolean = audio.transcribe(gateway, silentWav(), "audio/wav", profile) is ApiResult.Success

    override suspend fun speaks(): Boolean = audio.speak(gateway, PREFLIGHT_PHRASE, profile).let { it is ApiResult.Success && it.value.bytes.isNotEmpty() }
}

/**
 * Runs [checks] in order, each within [budgetMs]; the part that failed first, or null when all passed. [deviceVoice]:
 * the phone's own voice speaks when the gateway can't, so a failed text-to-speech doesn't stop the chat.
 */
internal suspend fun voicePreflight(checks: VoicePreflightChecks, deviceVoice: Boolean, budgetMs: Long = PREFLIGHT_BUDGET_MS): VoicePreflightPart? {
    suspend fun passes(check: suspend () -> Boolean): Boolean = try {
        withTimeoutOrNull(budgetMs) { check() } == true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
    if (!passes(checks::agent)) return VoicePreflightPart.Agent
    if (!passes(checks::hears)) return VoicePreflightPart.SpeechToText
    if (!deviceVoice && !passes(checks::speaks)) return VoicePreflightPart.TextToSpeech
    return null
}

/** The server a preflight names: [gateway]'s host. */
internal fun preflightServer(gateway: GatewayUrl): String =
    gateway.value.substringAfter("://").substringBefore('/').substringBefore('?').ifEmpty { gateway.value }

/** 300 ms of silence as a WAV, at the rate the microphone records. */
internal fun silentWav(): ByteArray = wav(ByteArray(LIVE_SAMPLE_RATE * 2 * 3 / 10), LIVE_SAMPLE_RATE)

private const val PREFLIGHT_PHRASE = "Ready."
private const val PREFLIGHT_BUDGET_MS = 10_000L
