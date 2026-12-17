package dev.hermeskotlin.core.voice.engines

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import dev.hermeskotlin.core.voice.recognizerIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * The phone's recognition services (Google's, Samsung's, …) as Settings lists them, and the on-device recognizer's
 * language packs (Android 13+): whether the dictation language is installed, and asking the system to download it.
 */
class AndroidSpeechRecognizerServices(private val context: Context) : SpeechRecognizerServices {

    override fun options(): List<SpeechRecognizerOption> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            add(SpeechRecognizerOption(ON_DEVICE_RECOGNIZER, ON_DEVICE_LABEL))
        }
        val packages = context.packageManager
        runCatching { packages.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0) }.getOrDefault(emptyList())
            .mapNotNull { it.serviceInfo }
            // Never Herald's own: as the digital assistant it is a recognizer that only turns requests away.
            .filter { it.packageName != context.packageName }
            .forEach { info ->
                val app = runCatching { packages.getApplicationLabel(packages.getApplicationInfo(info.packageName, 0)).toString() }.getOrNull()
                val service = runCatching { info.loadLabel(packages).toString() }.getOrNull()
                val label = listOfNotNull(app, service?.takeIf { it != app && it.isNotBlank() }).joinToString(" · ").ifBlank { info.packageName }
                add(SpeechRecognizerOption(ComponentName(info.packageName, info.name).flattenToString(), label))
            }
    }

    override suspend fun languageStatus(language: String?): OnDeviceLanguageStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return OnDeviceLanguageStatus.Unknown
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return OnDeviceLanguageStatus.Unknown
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(CHECK_MS) { check(language) } ?: OnDeviceLanguageStatus.Unknown
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun check(language: String?): OnDeviceLanguageStatus {
        val recognizer = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull() ?: return OnDeviceLanguageStatus.Unknown
        val tag = languageTag(language)
        return try {
            suspendCancellableCoroutine { continuation ->
                recognizer.checkRecognitionSupport(
                    recognizerIntent(context.packageName, tag),
                    context.mainExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            if (continuation.isActive) continuation.resume(onDeviceLanguageStatus(tag, support))
                        }

                        override fun onError(error: Int) {
                            if (continuation.isActive) continuation.resume(OnDeviceLanguageStatus.Unknown)
                        }
                    },
                )
            }
        } catch (_: RuntimeException) {
            OnDeviceLanguageStatus.Unknown
        } finally {
            recognizer.destroy()
        }
    }

    override fun downloadLanguage(language: String?): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return false
        // The recognizer lives on the main thread; Settings asks from there.
        val recognizer = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull() ?: return false
        return try {
            recognizer.triggerModelDownload(recognizerIntent(context.packageName, languageTag(language)))
            true
        } catch (_: RuntimeException) {
            false
        } finally {
            recognizer.destroy()
        }
    }

    private fun languageTag(language: String?): String = language?.takeIf { it.isNotBlank() } ?: Locale.getDefault().toLanguageTag()

    private companion object {
        const val ON_DEVICE_LABEL = "Android on-device"
        const val CHECK_MS = 5_000L
    }
}

/** Where [tag] stands in what the on-device recognizer reported, a language matching on its first part. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun onDeviceLanguageStatus(tag: String, support: RecognitionSupport): OnDeviceLanguageStatus =
    onDeviceLanguageStatus(tag, support.installedOnDeviceLanguages, support.pendingOnDeviceLanguages, support.supportedOnDeviceLanguages)

/** Where [tag] stands among the [installed], [pending] and [supported] language tags a recognizer reported. */
internal fun onDeviceLanguageStatus(tag: String, installed: List<String>, pending: List<String>, supported: List<String>): OnDeviceLanguageStatus {
    val wanted = Locale.forLanguageTag(tag)
    fun List<String>.has(): Boolean {
        val locales = map { Locale.forLanguageTag(it) }
        // The exact region where it's there, the language alone otherwise (en-GB is fine for en-US dictation).
        return locales.any { it == wanted } || locales.any { it.language == wanted.language }
    }
    return when {
        installed.has() -> OnDeviceLanguageStatus.Installed
        pending.has() -> OnDeviceLanguageStatus.Downloading
        supported.has() -> OnDeviceLanguageStatus.Downloadable
        else -> OnDeviceLanguageStatus.Unsupported
    }
}
