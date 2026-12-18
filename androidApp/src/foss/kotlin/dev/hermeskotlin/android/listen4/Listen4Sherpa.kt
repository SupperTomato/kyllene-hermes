package dev.hermeskotlin.android.listen4

import dev.hermeskotlin.core.voice.listen4.Listen4Models
import org.koin.dsl.module

/**
 * listen4 in the `foss` flavour: the keyword model needs sherpa-onnx's prebuilt native library, which this flavour
 * leaves out, so it has no pack and no model; the wake phrase stays with the phone's recognizer.
 */
val listen4PlatformModule = module {
    single { Listen4Models(keywords = null) }
}
