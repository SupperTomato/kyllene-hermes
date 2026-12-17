package dev.hermeskotlin.core.voice

/**
 * The device's own text-to-speech, for when the gateway can't voice a reply (its TTS is down, not set up, or the phone
 * is offline): Read aloud and the voice chat still talk. A [SpeechPlayer] that has one implements this too.
 */
interface DeviceSpeech {
    /**
     * Says [text] with the device's voice, to the end; cancelling stops it. False when there's no engine, or it failed,
     * so the caller says why the reply couldn't be voiced.
     */
    suspend fun speakOnDevice(text: String): Boolean
}
