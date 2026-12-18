package dev.hermeskotlin.android.listen4

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import dev.hermeskotlin.core.voice.handsfree.HandsFreeModelPack
import dev.hermeskotlin.core.voice.handsfree.HandsFreePackState
import dev.hermeskotlin.core.voice.handsfree.phoneHandsFreePack
import dev.hermeskotlin.core.voice.listen4.Listen4Models
import dev.hermeskotlin.core.voice.listen4.Listen4Packs
import dev.hermeskotlin.wearlink.Listen4KeywordModel
import dev.hermeskotlin.wearlink.Listen4KeywordSensitivity
import dev.hermeskotlin.wearlink.Listen4KeywordStream
import dev.hermeskotlin.wearlink.Listen4KeywordTokens
import kotlinx.coroutines.CoroutineScope
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File

/** listen4's keyword model (`full` flavour): its pack, downloaded only when picked, and sherpa-onnx's keyword spotter. */
val listen4PlatformModule = module {
    single {
        val context = androidContext()
        val root = File(context.filesDir, "speech-models/${Listen4Packs.keywords.id}")
        Listen4Models(
            keywords = phoneHandsFreePack(Listen4Packs.keywords, root, get<CoroutineScope>(), { context.metered() }) {
                getOrNull<SherpaKeywordModel>()?.release()
            },
        )
    }
    single { SherpaKeywordModel(get<Listen4Models>().keywords!!, File(androidContext().noBackupFilesDir, "listen4")) }
    single<Listen4KeywordModel> { get<SherpaKeywordModel>() }
}

private fun Context.metered(): Boolean = getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

/**
 * sherpa-onnx's keyword spotter over [pack] (GigaSpeech KWS Zipformer, Listen4Packs.keywords): typed phrases are spelled
 * in the model's pieces (Listen4KeywordTokens, from the pack's own sentencepiece model) and written to a keywords file
 * in [dir]; one spotter is kept per set of phrases (the wake phrases, the voice-chat commands). Each decision logs
 * only that a phrase was heard, never audio.
 */
internal class SherpaKeywordModel(private val pack: HandsFreeModelPack, private val dir: File) : Listen4KeywordModel {
    private var spelling: Listen4KeywordTokens? = null
    private var known: Set<String> = emptySet()
    private var failed = false
    private val spotters = LinkedHashMap<String, Held>()

    /** A loaded spotter; [alive] goes false (under its own lock) once it's released, so no stream touches it after. */
    private class Held(val spotter: KeywordSpotter) {
        var alive = true
    }

    override fun ready(): Boolean =
        pack.state.value == HandsFreePackState.Installed && ARM64 in Build.SUPPORTED_ABIS && spelling() != null

    @Synchronized
    private fun spelling(): Listen4KeywordTokens? {
        spelling?.let { return it }
        if (failed || pack.state.value != HandsFreePackState.Installed) return null
        return try {
            val tokens = File(pack.folder, Listen4Packs.TOKENS).readLines().mapNotNull { line -> line.substringBeforeLast(' ', "").takeIf { it.isNotEmpty() } }.toSet()
            Listen4KeywordTokens.parse(File(pack.folder, Listen4Packs.SPELLING).readBytes()).also {
                known = tokens
                spelling = it
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the keyword model's spelling", e)
            failed = true
            null
        }
    }

    override fun open(phrases: List<String>, sensitivity: Listen4KeywordSensitivity): Listen4KeywordStream? {
        val spell = spelling() ?: return null
        // Only phrases every piece of which the model has: one unknown piece fails the whole keywords file.
        val spelled = phrases.mapNotNull { phrase -> spell.encode(phrase)?.takeIf { pieces -> pieces.all { it in known } }?.let { phrase to it } }
        if (spelled.isEmpty()) return null
        val lines = spelled.mapIndexed { i, (_, pieces) -> "${pieces.joinToString(" ")} :${sensitivity.boost} #${sensitivity.threshold} @$i" }
        val held = spotter(lines.joinToString("\n", postfix = "\n"), sensitivity) ?: return null
        val stream = synchronized(held) { if (held.alive) held.spotter.createStream() else null } ?: return null
        return SherpaKeywordStream(held, stream, spelled.map { it.first })
    }

    @Synchronized
    private fun spotter(keywords: String, sensitivity: Listen4KeywordSensitivity): Held? {
        spotters[keywords]?.let { return it }
        if (failed) return null
        return try {
            dir.mkdirs()
            val file = File(dir, "keywords-${keywords.hashCode().toUInt().toString(16)}.txt")
            file.writeText(keywords)
            val folder = pack.folder
            val config = KeywordSpotterConfig().apply {
                featConfig = FeatureConfig().apply {
                    sampleRate = SAMPLE_RATE
                    featureDim = 80
                }
                modelConfig = OnlineModelConfig().apply {
                    transducer = OnlineTransducerModelConfig().apply {
                        encoder = File(folder, Listen4Packs.ENCODER).absolutePath
                        decoder = File(folder, Listen4Packs.DECODER).absolutePath
                        joiner = File(folder, Listen4Packs.JOINER).absolutePath
                    }
                    tokens = File(folder, Listen4Packs.TOKENS).absolutePath
                    numThreads = 1
                    provider = "cpu"
                    modelType = "zipformer2"
                    debug = false
                }
                maxActivePaths = 4
                keywordsFile = file.absolutePath
                keywordsScore = sensitivity.boost
                keywordsThreshold = sensitivity.threshold
                numTrailingBlanks = 1
            }
            val made = KeywordSpotter(config = config)
            // A few sets at most (the wake phrases, the commands); an older one goes when the phrases change.
            while (spotters.size >= MAX_SPOTTERS) {
                val oldest = spotters.keys.first()
                spotters.remove(oldest)?.let(::drop)
            }
            Held(made).also { spotters[keywords] = it }
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't load the keyword model", e)
            failed = true
            null
        }
    }

    /** Lets go of the model (its pack is being deleted). */
    @Synchronized
    fun release() {
        spotters.values.forEach(::drop)
        spotters.clear()
        spelling = null
        known = emptySet()
        failed = false
    }

    private fun drop(held: Held) = synchronized(held) {
        held.alive = false
        runCatching { held.spotter.release() }
    }

    private class SherpaKeywordStream(private val held: Held, private val stream: OnlineStream, private val phrases: List<String>) : Listen4KeywordStream {
        private var closed = false

        override fun accept(samples: FloatArray, count: Int): String? {
            synchronized(held) {
                if (closed || !held.alive) return null
                return hear(held.spotter, samples, count)
            }
        }

        private fun hear(spotter: KeywordSpotter, samples: FloatArray, count: Int): String? {
            stream.acceptWaveform(if (count == samples.size) samples else samples.copyOf(count), SAMPLE_RATE)
            while (spotter.isReady(stream)) {
                spotter.decode(stream)
                val keyword = spotter.getResult(stream).keyword
                if (keyword.isNotBlank()) {
                    // Ready for the next one.
                    spotter.reset(stream)
                    Log.i(TAG, "Heard a keyword")
                    return phrases.getOrNull(keyword.trim().toIntOrNull() ?: -1)
                }
            }
            return null
        }

        override fun close() {
            synchronized(held) {
                if (closed) return
                closed = true
                runCatching { stream.release() }
            }
        }
    }

    private companion object {
        const val TAG = "Listen4Keywords"
        const val ARM64 = "arm64-v8a"
        const val SAMPLE_RATE = 16_000
        const val MAX_SPOTTERS = 3
    }
}
