package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.SPEECH_SERVER_DOWN
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.engines.KOKORO4_ON_PHONE
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * A voice chat's narration lines with This phone picked (voicefix4): what Kokoro, or a speech server that's down, can't
 * voice, the phone's own voice says instead of the line being skipped; the gateway's own failures stay silent.
 */
class Voicefix4NarrationLineTest {
    private val device = object : DeviceSpeech {
        override suspend fun speakOnDevice(text: String) = true
    }

    @Test
    fun aClipThePickedVoiceMadeIsPlayed() {
        val clip = SpokenAudio(ByteArray(4), "audio/wav")
        val voice = voicefix4LineVoice(ApiResult.Success(clip), device)
        assertSame(clip, assertIs<Voicefix4LineVoice.Clip>(voice).audio)
    }

    @Test
    fun whatKokoroOrADownSpeechServerCantVoiceThePhonesOwnVoiceSays() {
        for (why in listOf(KOKORO4_ON_PHONE, SPEECH_SERVER_DOWN)) {
            val voice = voicefix4LineVoice(ApiResult.Failed(503, why), device)
            assertSame(device, assertIs<Voicefix4LineVoice.Device>(voice).device)
        }
    }

    @Test
    fun theGatewaysFailureOrNoPhoneVoiceStaysSilentAsBefore() {
        assertIs<Voicefix4LineVoice.Silent>(voicefix4LineVoice(ApiResult.Failed(500, "Text-to-speech failed."), device))
        assertIs<Voicefix4LineVoice.Silent>(voicefix4LineVoice(ApiResult.Unavailable("offline"), device))
        assertIs<Voicefix4LineVoice.Silent>(voicefix4LineVoice(ApiResult.Failed(503, KOKORO4_ON_PHONE), device = null))
    }
}
