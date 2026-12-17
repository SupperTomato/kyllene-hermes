package dev.hermeskotlin.android.speech

import org.koin.dsl.module

/**
 * Speech engines on the phone, `foss` flavor: speech models need sherpa-onnx's prebuilt native library, which this
 * flavor leaves out, so it has none.
 */
val speechEnginesPlatformModule = module { }
