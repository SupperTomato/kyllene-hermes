package dev.hermeskotlin.core.apiserver

import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.engines.SpeechEngines

/**
 * Where the API server's voice meets voice4: the engines picked in Settings › Voice (SpeechEngines.kt), so a reply on
 * an API-server chat is voiced as the user chose: voice4's OpenAI-compatible speech server
 * ([dev.hermeskotlin.core.settings.SpeechOutputSource.SpeechServer], SpeechServer.kt) or a Wyoming server first, the
 * hermes-audio-api plugin's voice when Hermes is picked, and the phone's own voice when neither answers. With the
 * speech server picked nothing falls back to the gateway, as on the dashboard ([exclusive]).
 */
class SpeechEnginesPickedVoice(private val engines: SpeechEngines) : ApiServerPickedVoice {
    override suspend fun voice(access: ApiServerAccess, text: String): SpokenAudio? = engines.speak(access.url, text)

    override fun exclusive(): Boolean = engines.speechServerPicked()

    override suspend fun transcribe(access: ApiServerAccess, audio: ByteArray, mimeType: String): String? =
        engines.transcribe(access.url, audio, mimeType)
}
