package dev.hermeskotlin.android.speech

import android.os.Build
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dev.hermeskotlin.core.voice.engines.KokoroSynth
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeechUnsupported
import java.io.File

/**
 * Kokoro with sherpa-onnx (`full` flavour, 64-bit ARM), English and Mandarin from one load: both lexicons, jieba's
 * dictionary and the Chinese number, date and phone rules, as k2-fsa's multilingual example sets it up. Pauses at
 * sherpa's natural length (Signal_Grove and dudan both found its default shortening makes Kokoro sound rushed).
 */
internal class SherpaKokoroSynth : KokoroSynth {
    private var loaded: Pair<String, OfflineTts>? = null

    private val libraryLoads: Boolean by lazy { runCatching { System.loadLibrary("sherpa-onnx-jni") }.isSuccess }

    override fun unsupported(): OnDeviceSpeechUnsupported? = when {
        "arm64-v8a" !in Build.SUPPORTED_ABIS -> OnDeviceSpeechUnsupported.NotArm64
        !libraryLoads -> OnDeviceSpeechUnsupported.EngineMissing
        else -> null
    }

    override fun sampleRate(dir: File): Int = engine(dir).sampleRate()

    override fun generate(dir: File, text: String, speaker: Int, speed: Float): Pair<FloatArray, Int> {
        val audio = engine(dir).generate(text, speaker, speed.coerceIn(0.5f, 2f))
        return audio.samples to audio.sampleRate
    }

    override fun release() {
        loaded?.second?.release()
        loaded = null
    }

    private fun engine(dir: File): OfflineTts {
        loaded?.let { (path, tts) -> if (path == dir.path) return tts }
        release()
        fun path(name: String) = File(dir, name).path
        val kokoro = OfflineTtsKokoroModelConfig(
            model = path("model.int8.onnx"),
            voices = path("voices.bin"),
            tokens = path("tokens.txt"),
            dataDir = path("espeak-ng-data"),
            lexicon = "${path("lexicon-us-en.txt")},${path("lexicon-zh.txt")}",
            dictDir = path("dict"),
        )
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(kokoro = kokoro, numThreads = THREADS, debug = false, provider = "cpu"),
            ruleFsts = listOf("phone-zh.fst", "date-zh.fst", "number-zh.fst").joinToString(",") { path(it) },
            maxNumSentences = 1,
            silenceScale = 1.0f,
        )
        return OfflineTts(null, config).also { loaded = dir.path to it }
    }

    private companion object {
        /** More than four barely speeds Kokoro up on a phone, and keeps the rest of it responsive. */
        const val THREADS = 4
    }
}
