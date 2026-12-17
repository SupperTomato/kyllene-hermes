package dev.hermeskotlin.wear

import android.os.LocaleList
import android.speech.tts.TextToSpeech
import dev.hermeskotlin.wearlink.SpokenLanguageMode
import dev.hermeskotlin.wearlink.planSpokenPhrases
import dev.hermeskotlin.wearlink.spokenLanguageCode
import java.util.Locale

/**
 * [text] as the watch reads it: sentence by sentence in the language each is written in ([planSpokenPhrases]), each
 * piece at most [most] characters, with the language code it's read in (null: the watch's own).
 */
internal fun watchSpokenPieces(text: String, most: Int, preferred: List<String> = watchLanguages()): List<Pair<String, String?>> =
    planSpokenPhrases(text, preferred, SpokenLanguageMode.Sentence).flatMap { phrase ->
        phrase.text.chunked(most.coerceAtLeast(1)).map { it to phrase.language }
    }

/**
 * The locale to read a piece in [language] (a code; null, the watch's own): that language where the engine has it
 * ([available] says), else the watch's own language as before.
 */
internal fun watchSpeechLocale(language: String?, available: (Locale) -> Int): Locale {
    val own = Locale.getDefault()
    if (language == null || spokenLanguageCode(own.toLanguageTag()) == language) return own
    val wanted = Locale.forLanguageTag(language)
    return if (available(wanted) >= TextToSpeech.LANG_AVAILABLE) wanted else own
}

/** The watch's languages from its settings, most preferred first. */
private fun watchLanguages(): List<String> = runCatching {
    val locales = LocaleList.getDefault()
    (0 until locales.size()).map { spokenLanguageCode(locales[it].toLanguageTag()) }.filter { it.isNotEmpty() }.distinct()
}.getOrDefault(emptyList())
