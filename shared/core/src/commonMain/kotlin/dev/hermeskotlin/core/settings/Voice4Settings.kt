package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Speech in and out, round 4 (voice4): one value at the end of [AppSettings] (`voice4`). The speech server's address
 * and key are not here: they are kept with the app's other credentials (SpeechServerCredentials), never in settings,
 * backups or logs.
 */
@Serializable
data class Voice4Settings(
    /**
     * A transcript from the on-device or Wyoming Whisper that is only one of Whisper's known phantom phrases ("Thanks
     * for watching", "Subtitles by…") or a pure repeat is dropped before it's sent, with a "heard only noise" hint
     * (WhisperPhantoms.kt). A plain fix: on.
     */
    val dropWhisperPhantoms: Boolean = true,
    /**
     * While the phone is locked, a voice chat plays silence on the reply's audio stream from the moment its prompt goes
     * until the first audio of the reply is ready, so Samsung moves Luna to the fast cores before the reply is made
     * (ReplyOutputPrimer.kt). A new playback path: off until it has run on the phone.
     */
    val primeLockedOutput: Boolean = false,
    /**
     * A Bluetooth headset's microphone that opens but sends only digital silence (zero samples, or no audio at all) for
     * the first seconds is left for the phone's own microphone, and the screen says so (SilentMicWatch.kt).
     * A new recording path: off until it has run on the phone.
     */
    val silentHeadsetMicFallback: Boolean = false,
    /** The OpenAI-compatible speech server's model (`model`); blank, [DEFAULT_SPEECH_SERVER_MODEL]. */
    val speechServerModel: String = "",
    /** The speech server's voice (`voice`); blank, [DEFAULT_SPEECH_SERVER_VOICE]. */
    val speechServerVoice: String = "",
    /**
     * A long reply in a voice chat is spoken as a short digest the gateway's auxiliary model writes (one `llm.oneshot`
     * per long answer), instead of its start and a pointer to the chat (SpokenDigest.kt). Opt-in.
     */
    val spokenDigest: Boolean = false,
    /**
     * While a long voice turn runs, its progress lines are written by the auxiliary model from what the agent is doing
     * (one `llm.oneshot` per line, a few per turn at most), and a pause for an approval names the decision. Opt-in.
     */
    val spokenProgressFromModel: Boolean = false,
    /**
     * Spoken replies get softer at night and louder over a noisy room (AdaptiveReplyVolume.kt). The noise is measured
     * only from the listening a voice chat already does; nothing more is recorded. Off.
     */
    val adaptiveReplyVolume: Boolean = false,
)

/** The model asked for when none is typed: OpenAI's own name, which Kokoro-FastAPI, Speaches and LocalAI also take. */
const val DEFAULT_SPEECH_SERVER_MODEL = "tts-1"

/** The voice asked for when none is typed. */
const val DEFAULT_SPEECH_SERVER_VOICE = "alloy"
