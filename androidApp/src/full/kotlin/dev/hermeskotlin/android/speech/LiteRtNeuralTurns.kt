package dev.hermeskotlin.android.speech

import android.util.Log
import dev.hermeskotlin.core.settings.HandsFreeEndOfSpeech
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.handsfree.*
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * The neural end of speech on the phone (`full` flavour): Silero VAD and Smart Turn run with LiteRT from the pack
 * downloaded in Settings › Voice ([HandsFreePacks.endOfSpeech]). Loaded the first time a hands-free turn asks and kept
 * until the pack is deleted; each interpreter runs one thing at a time, under its own lock. Adapted from
 * 0t2/hermes-talaria-android's VoiceModels.kt (MIT). A model that won't load leaves the turn to loudness.
 */
internal class LiteRtNeuralTurns(
    private val pack: HandsFreeModelPack,
    private val settings: SettingsStore,
) : NeuralTurnSource {
    private class Loaded(val vad: Interpreter, val turn: Interpreter?)

    private var loaded: Loaded? = null
    private var failed = false

    override fun open(): NeuralTurn? {
        val engine = settings.settings.value?.wakeListening3?.endOfSpeech ?: return null
        if (engine == HandsFreeEndOfSpeech.Loudness || pack.state.value != HandsFreePackState.Installed) return null
        val models = load() ?: return null
        val judge = if (engine == HandsFreeEndOfSpeech.SmartTurn) models.turn?.let(::LiteRtSmartTurnJudge) else null
        return NeuralTurn(LiteRtSileroDetector(models.vad), judge)
    }

    @Synchronized
    private fun load(): Loaded? {
        loaded?.let { return it }
        if (failed) return null
        return try {
            // One thread each: they run a few times a second on audio, beside everything else.
            fun open(name: String) = Interpreter(map(File(pack.folder, name)), Interpreter.Options().setNumThreads(1))
            val vad = open(HandsFreePacks.SILERO_FILE)
            val turn = runCatching { open(HandsFreePacks.SMART_TURN_FILE) }.getOrNull()
            Loaded(vad, turn).also { loaded = it }
        } catch (e: Throwable) {
            Log.w(TAG, "Couldn't load the end-of-speech models; listening by loudness", e)
            failed = true
            null
        }
    }

    /** Lets go of the models (the pack is being deleted). */
    @Synchronized
    fun release() {
        loaded?.let { models ->
            synchronized(models.vad) { models.vad.close() }
            models.turn?.let { synchronized(it) { it.close() } }
        }
        loaded = null
        failed = false
    }

    private fun map(file: File): ByteBuffer = RandomAccessFile(file, "r").use { raf ->
        raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
    }

    private companion object {
        const val TAG = "HandsFreeEnd"
    }
}

private fun floats(count: Int): ByteBuffer = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())

/** Silero VAD v5 at 16 kHz: 512 new samples a frame after the last 64 of the frame before; its state per recording. */
internal class LiteRtSileroDetector(private val model: Interpreter) : NeuralSpeechDetector {
    private val audio = floats(CONTEXT + NeuralTurn.FRAME)
    private val state = floats(STATE)
    private val chance = floats(1)
    private val nextState = floats(STATE)
    private val tail = FloatArray(CONTEXT)
    private val inputs = arrayOfNulls<Any>(2)
    private val outputs = HashMap<Int, Any>()

    override fun speech(frame: FloatArray): Float {
        require(frame.size == NeuralTurn.FRAME)
        // What the last frame ended with goes first.
        audio.clear()
        audio.asFloatBuffer().put(tail).put(frame)
        frame.copyInto(tail, 0, NeuralTurn.FRAME - CONTEXT)
        synchronized(model) {
            inputs[model.getInputIndex("input")] = audio.rewind()
            inputs[model.getInputIndex("state")] = state.rewind()
            outputs[model.getOutputIndex("output")] = chance.rewind()
            outputs[model.getOutputIndex("stateN")] = nextState.rewind()
            model.runForMultipleInputsOutputs(inputs, outputs)
        }
        state.rewind()
        nextState.rewind()
        state.put(nextState)
        return chance.getFloat(0)
    }

    private companion object {
        const val CONTEXT = 64
        const val STATE = 2 * 128
    }
}

/** Smart Turn v3.2: the chance the turn is complete, from the Whisper features of its last eight seconds. */
internal class LiteRtSmartTurnJudge(private val model: Interpreter) : NeuralTurnJudge {
    private val input = floats(NeuralTurnFeatures.BANDS * NeuralTurnFeatures.FRAMES)
    private val output = floats(1)

    override fun finished(audio: FloatArray): Float {
        val features = NeuralTurnFeatures.of(audio)
        synchronized(model) {
            input.clear()
            input.asFloatBuffer().put(features)
            output.rewind()
            model.run(input, output)
            // The model ends in a sigmoid: this is already a probability.
            return output.getFloat(0)
        }
    }
}
