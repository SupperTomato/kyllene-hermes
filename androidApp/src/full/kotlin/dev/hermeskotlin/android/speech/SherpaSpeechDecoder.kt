package dev.hermeskotlin.android.speech

import android.os.Build
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeechUnsupported
import dev.hermeskotlin.core.voice.engines.SpeechModelDecoder
import dev.hermeskotlin.core.voice.engines.SpeechModelKind
import dev.hermeskotlin.core.voice.engines.SpeechModelSpec
import java.io.File

/**
 * Runs downloaded speech models with sherpa-onnx, on 64-bit ARM phones (the only ABI the app ships its library for).
 * One model stays loaded between recordings; [release] lets go of it, as the caller does once it's been idle a while
 * (Parakeet holds most of a gigabyte).
 */
internal class SherpaSpeechDecoder : SpeechModelDecoder {
    private var loaded: Loaded? = null

    private val libraryLoads: Boolean by lazy {
        runCatching { System.loadLibrary(LIBRARY) }.isSuccess
    }

    override fun unsupported(): OnDeviceSpeechUnsupported? = when {
        ARM64 !in Build.SUPPORTED_ABIS -> OnDeviceSpeechUnsupported.NotArm64
        !libraryLoads -> OnDeviceSpeechUnsupported.EngineMissing
        else -> null
    }

    @Synchronized
    override fun decode(model: SpeechModelSpec, dir: File, samples: FloatArray, sampleRate: Int, language: String?): String {
        // Whisper takes its language when it loads; Parakeet only hears English.
        val key = model.id + "|" + if (model.english) "" else language.orEmpty()
        val recognizer = loaded?.takeIf { it.key == key }?.recognizer ?: run {
            release()
            OfflineRecognizer(null, config(model, dir, language)).also { loaded = Loaded(key, it) }
        }
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, sampleRate)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    @Synchronized
    override fun release() {
        loaded?.recognizer?.release()
        loaded = null
    }

    private fun config(model: SpeechModelSpec, dir: File, language: String?): OfflineRecognizerConfig {
        fun path(role: String) = File(dir, model.file(role).name).absolutePath
        val modelConfig = OfflineModelConfig().apply {
            when (model.kind) {
                SpeechModelKind.Whisper -> whisper = OfflineWhisperModelConfig().apply {
                    encoder = path("encoder")
                    decoder = path("decoder")
                    // Blank: Whisper works out the language itself.
                    this.language = language.orEmpty()
                    task = "transcribe"
                }
                SpeechModelKind.NemoTransducer -> {
                    transducer = OfflineTransducerModelConfig().apply {
                        encoder = path("encoder")
                        decoder = path("decoder")
                        joiner = path("joiner")
                    }
                    modelType = "nemo_transducer"
                }
            }
            tokens = path("tokens")
            numThreads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, MAX_THREADS)
            provider = "cpu"
        }
        return OfflineRecognizerConfig().apply {
            featConfig = FeatureConfig().apply {
                sampleRate = SAMPLE_RATE
                featureDim = FEATURE_DIM
            }
            this.modelConfig = modelConfig
            decodingMethod = "greedy_search"
        }
    }

    private class Loaded(val key: String, val recognizer: OfflineRecognizer)

    private companion object {
        const val LIBRARY = "sherpa-onnx-jni"
        const val ARM64 = "arm64-v8a"
        const val SAMPLE_RATE = 16_000
        const val FEATURE_DIM = 80
        const val MAX_THREADS = 4
    }
}
