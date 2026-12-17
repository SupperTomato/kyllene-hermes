package dev.hermeskotlin.android.speech

import dev.hermeskotlin.core.voice.engines.AndroidSpeechRecognizerServices
import dev.hermeskotlin.core.voice.engines.SpeechRecognizerServices
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * Speech engines on the phone, `foss` flavor: the recognition services Settings lists. Speech models need sherpa-onnx's
 * prebuilt native library, which this flavor leaves out, so it has none.
 */
val speechEnginesPlatformModule = module {
    single<SpeechRecognizerServices> { AndroidSpeechRecognizerServices(androidContext()) }
}
