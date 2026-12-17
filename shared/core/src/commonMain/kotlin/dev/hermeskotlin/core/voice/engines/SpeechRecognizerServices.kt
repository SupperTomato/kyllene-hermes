package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.settings.AppSettings

/** The [AppSettings.speechRecognizerService] that picks Android's on-device recognizer. */
const val ON_DEVICE_RECOGNIZER = "on-device"

/**
 * Which of the phone's speech recognizers dictation uses ([service]: blank for the device's own order,
 * [ON_DEVICE_RECOGNIZER], or a service's flattened component name), and whether it's asked to keep the audio on the
 * phone ([offline]).
 */
data class SpeechRecognizerChoice(val service: String = "", val offline: Boolean = false) {
    companion object {
        fun of(prefs: AppSettings) = SpeechRecognizerChoice(prefs.speechRecognizerService, prefs.speechRecognizerOffline)
    }
}

/** A speech recognizer the phone has, as Settings lists it. */
data class SpeechRecognizerOption(val id: String, val label: String)

/** Whether the on-device recognizer has a language's pack. */
enum class OnDeviceLanguageStatus {
    /** Installed: recognition in it can stay on the phone. */
    Installed,

    /** The recognizer can download it. */
    Downloadable,

    /** Asked for and on its way. */
    Downloading,

    /** The on-device recognizer has no such language. */
    Unsupported,

    /** It can't be told on this phone (older than Android 13, or no on-device recognizer). */
    Unknown,
}

/** The phone's speech recognition services, for Settings › Voice. */
interface SpeechRecognizerServices {
    /** Every recognizer the phone has, Android's on-device one first where it has it; the device default isn't one. */
    fun options(): List<SpeechRecognizerOption>

    /** Whether [language] (a BCP 47 tag; null, the phone's own) is installed for on-device recognition. */
    suspend fun languageStatus(language: String?): OnDeviceLanguageStatus

    /** Asks the system to download [language]'s pack for on-device recognition; false where it can't. */
    fun downloadLanguage(language: String?): Boolean
}
