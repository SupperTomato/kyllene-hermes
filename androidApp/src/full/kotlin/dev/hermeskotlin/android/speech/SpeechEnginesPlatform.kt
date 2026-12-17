package dev.hermeskotlin.android.speech

import android.content.Context
import android.net.ConnectivityManager
import dev.hermeskotlin.core.voice.engines.AndroidSpeechRecognizerServices
import dev.hermeskotlin.core.voice.engines.KokoroVoice
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeech
import dev.hermeskotlin.core.voice.engines.phoneKokoroVoice
import dev.hermeskotlin.core.voice.engines.SpeechRecognizerServices
import dev.hermeskotlin.core.voice.engines.phoneSpeechModels
import kotlinx.coroutines.CoroutineScope
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File

/**
 * Speech engines on the phone, `full` flavor: the recognition services Settings lists, and speech models downloaded
 * on demand and run with sherpa-onnx (its native library is only in this flavor, for 64-bit ARM).
 */
val speechEnginesPlatformModule = module {
    single<SpeechRecognizerServices> { AndroidSpeechRecognizerServices(androidContext()) }
    single<OnDeviceSpeech> {
        val context = androidContext()
        phoneSpeechModels(
            root = File(context.filesDir, "speech-models"),
            decoder = SherpaSpeechDecoder(),
            scope = get<CoroutineScope>(),
            isMetered = { context.metered() },
        )
    }
    // Kokoro's offline voice pack, downloaded only when asked (Settings › Voice › Kokoro offline voice).
    single<KokoroVoice> {
        val context = androidContext()
        phoneKokoroVoice(File(context.filesDir, "speech-models/kokoro-multi-lang-v1_1"), SherpaKokoroSynth(), get<CoroutineScope>()) { context.metered() }
    }
}

private fun Context.metered(): Boolean = getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
