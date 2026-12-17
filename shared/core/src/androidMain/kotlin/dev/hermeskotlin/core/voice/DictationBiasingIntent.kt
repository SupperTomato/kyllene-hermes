package dev.hermeskotlin.core.voice

import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent

/**
 * Tells the recognizer to expect [terms] (Settings' names and the words learned from corrections, [DictationBiasing]),
 * on Android 13 and later, which take biasing strings; earlier versions and an empty list pass nothing.
 */
internal fun Intent.withDictationBiasing(terms: List<String> = DictationBiasing.terms): Intent {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && terms.isNotEmpty()) {
        putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(terms))
    }
    return this
}
