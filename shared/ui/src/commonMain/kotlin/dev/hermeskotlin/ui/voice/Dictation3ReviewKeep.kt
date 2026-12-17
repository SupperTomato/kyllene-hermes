package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.DictationReviewStore
import org.koin.mp.KoinPlatform

/**
 * Settings › Voice › Keep dictations to review: a gateway dictation's recording and what was heard, kept on the device
 * (DictationReviewStore) when the setting is on. Off, or without a store (tests), nothing is kept.
 */
internal object Dictation3ReviewKeep {
    /** The store; tests set their own. */
    var store: DictationReviewStore? = null
        get() = field ?: runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DictationReviewStore>() }.getOrNull()

    suspend fun keep(bytes: ByteArray, mimeType: String, heard: String, prefs: AppSettings) {
        if (!prefs.dictation3.keepForReview || heard.isBlank()) return
        val kept = store ?: return
        runCatching { kept.keep(bytes, mimeType, heard, dictation3WavMillis(bytes)) }
    }
}
