package dev.hermeskotlin.core.voice

import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import dev.hermeskotlin.wearlink.spokenLanguageCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The phone's languages from its settings, most preferred first, as codes (`zh`, `en`), each once. */
internal fun androidSpokenLanguages(): List<String> = runCatching {
    val locales = LocaleList.getDefault()
    (0 until locales.size()).map { spokenLanguageCode(locales[it].toLanguageTag()) }.filter { it.isNotEmpty() }.distinct()
}.getOrDefault(emptyList())

/**
 * Android's own language detection (TextClassifier, Android 10+) for each of [texts]: the most likely language when it
 * is at least [MIN_CONFIDENCE] sure, null otherwise or where there's no classifier. Run on a worker thread, as the
 * classifier asks. Short texts (a word or two) aren't asked: a guess there is no better than the reply around them.
 */
internal suspend fun androidDetectLanguages(context: Context, texts: List<String>): List<String?> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return texts.map { null }
    return withContext(Dispatchers.Default) {
        val classifier = runCatching { context.getSystemService(TextClassificationManager::class.java)?.textClassifier }.getOrNull()
            ?: return@withContext texts.map { null }
        texts.map { text ->
            if (text.trim().length < MIN_CHARS) return@map null
            runCatching {
                val detected = classifier.detectLanguage(TextLanguage.Request.Builder(text.take(MAX_CHARS)).build())
                if (detected.localeHypothesisCount == 0) return@runCatching null
                val locale = detected.getLocale(0)
                locale.takeIf { detected.getConfidenceScore(it) >= MIN_CONFIDENCE }?.toLanguageTag()?.let(::spokenLanguageCode)
            }.getOrNull()
        }
    }
}

/** How sure the classifier must be (the threshold hobcrew-app reads phrases at). */
private const val MIN_CONFIDENCE = 0.75f
private const val MIN_CHARS = 12
private const val MAX_CHARS = 600
