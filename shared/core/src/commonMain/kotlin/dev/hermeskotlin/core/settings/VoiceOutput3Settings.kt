package dev.hermeskotlin.core.settings

import dev.hermeskotlin.wearlink.SpokenLanguageMode
import kotlinx.serialization.Serializable

/**
 * Read-aloud settings that hold on every device ([AppSettings.voiceOutput3]): how a reply's language picks its voice,
 * the read-aloud player's speed and follow-along line, and keeping replies that didn't play for a Replay.
 */
@Serializable
data class VoiceOutput3Settings(
    /** How the phone's voice follows a reply's language: per sentence by default, so English isn't read in Chinese. */
    val languageMode: SpokenLanguageMode = SpokenLanguageMode.Sentence,
    /** Read aloud's playback speed, 0.75 to 2; changed from the player under a reply. */
    val readAloudSpeed: Float = 1f,
    /** The read-aloud player shows the line being read, with the one before and after it. */
    val followAlong: Boolean = true,
    /** A reply whose reading broke off (earphones gone, an error, the app closed) is kept on this device for a Replay. */
    val keepUnplayed: Boolean = true,
    /** Pieces in a language the gateway's voice can't speak are read by the phone's voice in that language. */
    val gatewayLanguageFallback: Boolean = true,
    /** Clips in a chat show their waveform and length. */
    val waveforms: Boolean = true,
)

/**
 * Read-aloud settings that only mean something on a phone ([AppSettings.voiceOutput3Phone]): which installed voice reads
 * each language and each bot, the streamed-speech cushion, Kokoro, and what notifications may be read aloud.
 */
@Serializable
data class VoiceOutput3PhoneSettings(
    /** Language code (`en`, `zh`) → the phone voice (Android voice name) that reads it; missing: automatic. */
    val languageVoices: Map<String, String> = emptyMap(),
    /** `gateway|profile` → the phone voice that reads that bot's replies ([voiceOutput3BotKey]). */
    val botVoices: Map<String, String> = emptyMap(),
    /**
     * Streamed speech waits for a measured cushion before each sentence, so a slow voice doesn't stutter. Off by
     * default: it plays streamed replies through a new path (48 kHz stereo, its own start threshold) that hasn't been
     * heard on a phone yet, while the default path is the one the voice fixes were made on.
     */
    val streamCushion: Boolean = false,
    /** Kokoro (downloaded) reads in place of the phone's own voice for the languages it has (English, Chinese). */
    val kokoro: Boolean = false,
    /** Kokoro's speaker for English. */
    val kokoroEnglishVoice: Int = KOKORO_DEFAULT_ENGLISH,
    /** Kokoro's speaker for Chinese. */
    val kokoroChineseVoice: Int = KOKORO_DEFAULT_CHINESE,
    /** Notifications that look like codes, sign-ins or banking are never read aloud. */
    val noticePrivacy: Boolean = true,
    /** More apps (package names) whose notifications are never read aloud. */
    val noticePrivateApps: List<String> = emptyList(),
    /** More words or phrases that keep a notification from being read aloud. */
    val noticePrivateWords: List<String> = emptyList(),
    /** Notifications are read as who they're from, never what they say. */
    val noticeSenderOnly: Boolean = false,
) {
    companion object {
        const val KOKORO_DEFAULT_ENGLISH = 0
        const val KOKORO_DEFAULT_CHINESE = 3
    }
}

/** Where [VoiceOutput3PhoneSettings.botVoices] keeps the voice for [profile] (null: the launch profile) on [gateway]. */
fun voiceOutput3BotKey(gateway: String, profile: String?): String = "$gateway|${profile.orEmpty()}"
