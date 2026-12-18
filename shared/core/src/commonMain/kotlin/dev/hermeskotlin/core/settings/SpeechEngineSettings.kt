package dev.hermeskotlin.core.settings

/**
 * Who writes down what's recorded for the gateway (dictation with Hermes, a voice chat's turns, the watch's questions):
 * [Hermes], the gateway's own speech-to-text; [Wyoming], a self-hosted Whisper server speaking the Wyoming protocol
 * (the one Home Assistant uses); [OnDevice], a speech model downloaded to this phone. Both of the others fall back to
 * the gateway when they can't (the server is out of reach, no model is downloaded).
 */
enum class SpeechInputSource { Hermes, Wyoming, OnDevice }

/**
 * Who voices replies: [Hermes], the gateway's text-to-speech, [Wyoming], a self-hosted Piper server, or [SpeechServer],
 * any server speaking OpenAI's `/v1/audio/speech` (voice4, SpeechServer.kt), with the phone's own voice when it fails.
 */
enum class SpeechOutputSource {
    Hermes,
    Wyoming,
    SpeechServer,
    /**
     * Kokoro on this phone for English and Mandarin, the phone's own voice for the rest; never the gateway (round 4,
     * engines4 and kokoro4: Engines4PhoneVoice.kt, Kokoro4PhoneVoice.kt). Hermes's voice where there's no Kokoro.
     */
    OnPhone,
}

/** The Wyoming speech-to-text (Whisper) port, used when an address gives none or is left blank. */
const val WYOMING_STT_PORT = 10300

/** The Wyoming text-to-speech (Piper) port, used when an address gives none or is left blank. */
const val WYOMING_TTS_PORT = 10200
