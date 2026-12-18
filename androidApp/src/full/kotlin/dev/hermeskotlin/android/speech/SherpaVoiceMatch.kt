package dev.hermeskotlin.android.speech

import android.os.Build
import android.util.Log
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.handsfree.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Voice Match on the phone (`full` flavour): speaker embeddings from 3D-Speaker's CAM++ model run with sherpa-onnx
 * ([HandsFreePacks.speaker], downloaded when it's switched on), and the voice print as a small file in [dir] (the
 * app's no-backup folder: never in a backup, never sent anywhere). Each decision is logged without audio, words or
 * vectors.
 */
internal class SherpaVoiceMatch(
    private val pack: HandsFreeModelPack,
    private val settings: SettingsStore,
    private val dir: File,
) : VoiceMatcher, VoiceMatchGate {
    private val print = File(dir, PRINT_FILE)
    private val _enrolled = MutableStateFlow(print.isFile)
    override val enrolled: StateFlow<Boolean> = _enrolled.asStateFlow()
    private val _last = MutableStateFlow<VoiceMatchDecision?>(null)
    override val lastDecision: StateFlow<VoiceMatchDecision?> = _last.asStateFlow()

    private var extractor: SpeakerEmbeddingExtractor? = null
    private var failed = false

    override fun available(): Boolean = pack.state.value == HandsFreePackState.Installed && ARM64 in Build.SUPPORTED_ABIS && load() != null

    @Synchronized
    private fun load(): SpeakerEmbeddingExtractor? {
        extractor?.let { return it }
        if (failed || pack.state.value != HandsFreePackState.Installed || ARM64 !in Build.SUPPORTED_ABIS) return null
        return try {
            val config = SpeakerEmbeddingExtractorConfig(
                model = File(pack.folder, HandsFreePacks.SPEAKER_FILE).absolutePath,
                numThreads = 1,
                debug = false,
                provider = "cpu",
            )
            SpeakerEmbeddingExtractor(config = config).also { extractor = it }
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't load the speaker model", e)
            failed = true
            null
        }
    }

    @Synchronized
    private fun embed(samples: FloatArray): FloatArray? {
        val model = load() ?: return null
        return try {
            val stream = model.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                stream.inputFinished()
                if (model.isReady(stream)) model.compute(stream) else null
            } finally {
                stream.release()
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Speaker embedding failed", e)
            null
        }
    }

    override fun check(samples: FloatArray): VoiceMatchDecision {
        // No audio at all (the recognizer kept its own microphone): nothing to check, as without Voice Match.
        if (samples.isEmpty()) return VoiceMatchDecision(VoiceMatchVerdict.Unavailable)
        val profile = readPrint() ?: return VoiceMatchDecision(VoiceMatchVerdict.NotEnrolled)
        val speech = voiceMatchSpeechMs(samples)
        if (speech < VoiceMatchMath.MIN_SPEECH_MS) return VoiceMatchDecision(VoiceMatchVerdict.TooShort)
        val threshold = settings.settings.value?.wakeListening3?.voiceMatchThreshold ?: VOICE_MATCH_THRESHOLD_DEFAULT
        return VoiceMatchMath.evaluate(profile, embed(samples), threshold, speech)
    }

    override fun enroll(sentences: List<FloatArray>): Boolean {
        if (sentences.size < VoiceMatchMath.ENROLL_SAMPLES) return false
        if (sentences.any { voiceMatchSpeechMs(it) < VoiceMatchMath.ENROLL_MIN_SPEECH_MS }) return false
        val embeddings = sentences.map { embed(it) ?: return false }
        writePrint(VoiceMatchMath.profile(embeddings))
        _enrolled.value = true
        return true
    }

    override fun delete() {
        print.delete()
        _enrolled.value = false
        _last.value = null
    }

    override fun accepts(use: VoiceMatchUse, samples: FloatArray): Boolean {
        val all = settings.settings.value ?: return true
        val prefs = all.wakeListening3
        val on = when (use) {
            VoiceMatchUse.Wake -> prefs.voiceMatch && prefs.voiceMatchWake
            VoiceMatchUse.CutIn -> prefs.voiceMatch && prefs.voiceMatchCutIn
            // Its own switch (Settings › Voice › Voice chat), with or without Voice Match's other uses (handsfree4).
            VoiceMatchUse.Line -> all.handsfree4.ownVoiceGate
        }
        if (!on) return true
        val decision = check(samples)
        _last.value = decision
        // The decision only: never the words, the audio or the vectors.
        Log.i(TAG, "${use.name}: ${decision.verdict}${decision.score?.let { " %.2f".format(it) } ?: ""}")
        return decision.passesFor(use)
    }

    /** Lets go of the model (its pack is being deleted). */
    @Synchronized
    fun release() {
        runCatching { extractor?.release() }
        extractor = null
        failed = false
    }

    private fun readPrint(): FloatArray? = runCatching {
        if (!print.isFile) return null
        val buffer = ByteBuffer.wrap(print.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.int != MAGIC) return null
        val size = buffer.int
        if (size <= 0 || size > MAX_DIM || buffer.remaining() < size * 4) return null
        FloatArray(size) { buffer.float }
    }.getOrNull()

    private fun writePrint(profile: FloatArray) {
        dir.mkdirs()
        val buffer = ByteBuffer.allocate(8 + profile.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(MAGIC).putInt(profile.size)
        profile.forEach { buffer.putFloat(it) }
        val part = File(dir, "$PRINT_FILE.part")
        part.writeBytes(buffer.array())
        if (!part.renameTo(print)) {
            part.delete()
            error("Couldn't save the voice print")
        }
    }

    private companion object {
        const val TAG = "VoiceMatch"
        const val ARM64 = "arm64-v8a"
        const val SAMPLE_RATE = 16_000
        const val PRINT_FILE = "voice-print.bin"
        const val MAGIC = 0x564d5031 // "VMP1"
        const val MAX_DIM = 4_096
    }
}
