package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.engines.KOKORO4_ON_PHONE
import kotlinx.coroutines.CancellationException

/*
 * No reply goes silent when This phone's Kokoro can't voice it (round 4, voicefix4). With This phone picked
 * (kokoro4) or a speech server that's out of reach (voice4), AudioApi.speak fails for what that voice can't make, and
 * never asks the gateway. Read aloud and the voice chat hand that to the phone's own voice (DeviceSpeech). The paths
 * that only take clips (the watch's replies read on the phone, the watch's own clips, the car's replies) get the
 * phone's own voice as a clip instead, from [PhoneVoiceClips]: Kokoro stays first, the gateway is never asked.
 */

/** Clips in the phone's own voice (Android's text-to-speech), for the paths that only play clips: the watch, the car. */
fun interface PhoneVoiceClips {
    /** [text] said by the phone's own voice, as a clip; null where there's no engine or it failed. */
    suspend fun clip(text: String): SpokenAudio?
}

/**
 * Whether [result] is a speak the phone's own voice takes over: This phone's Kokoro couldn't voice it
 * ([KOKORO4_ON_PHONE]), or the speech server picked is out of reach ([SPEECH_SERVER_DOWN]). Any other failure stays
 * what it was.
 */
fun phoneVoiceTakesOver(result: ApiResult<*>): Boolean =
    result is ApiResult.Failed && (result.message == KOKORO4_ON_PHONE || result.message == SPEECH_SERVER_DOWN)

/**
 * [text] as a clip, for a path that only plays clips: the picked voice's ([AudioApi.speak]); where that's This phone's
 * Kokoro or a speech server that can't voice it ([phoneVoiceTakesOver]), the phone's own voice's from [clips]. Null when
 * there's no clip (the caller does what it did before).
 */
suspend fun AudioApi.speakClip(gateway: GatewayUrl, text: String, profile: String?, clips: PhoneVoiceClips?): SpokenAudio? =
    when (val result = speak(gateway, text, profile)) {
        is ApiResult.Success -> result.value
        else -> if (clips != null && phoneVoiceTakesOver(result)) phoneVoiceClip(clips, text) else null
    }

/** [clips]' clip of [text]; null when it failed. */
suspend fun phoneVoiceClip(clips: PhoneVoiceClips, text: String): SpokenAudio? = try {
    clips.clip(text)?.takeIf { it.bytes.isNotEmpty() }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/**
 * The type of a clip the phone's engine wrote ([bytes]' first bytes): WAV, Ogg or MP3; null for anything else, or for a
 * clip with no sound in it (a WAV no longer than its header).
 */
fun phoneVoiceClipType(bytes: ByteArray): String? {
    fun starts(vararg head: Int) = bytes.size >= head.size && head.indices.all { bytes[it].toInt() and 0xFF == head[it] }
    return when {
        starts('R'.code, 'I'.code, 'F'.code, 'F'.code) -> if (bytes.size > WAV_HEADER_BYTES) "audio/wav" else null
        starts('O'.code, 'g'.code, 'g'.code, 'S'.code) -> "audio/ogg"
        starts('I'.code, 'D'.code, '3'.code) -> "audio/mpeg"
        bytes.size >= 2 && bytes[0].toInt() and 0xFF == 0xFF && bytes[1].toInt() and 0xE0 == 0xE0 -> "audio/mpeg"
        else -> null
    }
}

private const val WAV_HEADER_BYTES = 44
