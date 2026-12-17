package dev.hermeskotlin.core.voice.handsfree

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.math.sqrt

/**
 * The microphone opened the moment a listen starts, before the phone's recognizer has bound (R3-29-1): on Android 13+
 * its audio is handed to [android.speech.SpeechRecognizer] through [RecognizerIntent.EXTRA_AUDIO_SOURCE], so words
 * said while the recognition service is still starting are written down too ("turn off the…" rather than "off
 * the…"). Everything heard since it opened is kept (up to [KEEP_MS]), so a recognizer tried after another one failed
 * still gets the start. Its level drives the meter, and [tap] sees every frame (Voice Match listens there).
 *
 * Behaviour after kirel/hermes-pixel-assistant-poc's VoiceInteractionSession (no licence: written fresh).
 */
class PreBufferedMic private constructor(
    private val record: AudioRecord,
    private val onLevel: (Float) -> Unit,
    private val tap: ((ShortArray, Int) -> Unit)?,
) {
    private val lock = ReentrantLock()
    private val more = lock.newCondition()
    private val chunks = ArrayList<ByteArray>()
    /** Chunks dropped from the front once [KEEP_MS] was full: [chunks]' first is this one, counted from the start. */
    private var dropped = 0
    @Volatile private var closed = false
    private var current: Pipe? = null

    /** How long the level has stood at speech, in ms: a recognizer that heard nothing while this did ignored the pipe. */
    @Volatile var speechMs = 0L
        private set

    private val reader = thread(name = "PreBufferedMic", isDaemon = true) { readLoop() }

    private fun readLoop() {
        val frame = ShortArray(FRAME)
        try {
            while (!closed) {
                val n = record.read(frame, 0, frame.size)
                if (n < 0) break
                if (n == 0) continue
                var sum = 0.0
                val bytes = ByteArray(n * 2)
                for (i in 0 until n) {
                    val v = frame[i].toInt()
                    sum += v.toDouble() * v
                    bytes[2 * i] = (v and 0xFF).toByte()
                    bytes[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                }
                val level = (sqrt(sum / n) / 256.0 / 42.0).coerceIn(0.0, 1.0).toFloat()
                if (level >= SPEECH_LEVEL) speechMs += n * 1000L / RATE
                runCatching { onLevel(level) }
                tap?.let { runCatching { it(frame, n) } }
                lock.withLock {
                    chunks.add(bytes)
                    if (chunks.size > KEEP_CHUNKS) {
                        chunks.removeAt(0)
                        dropped++
                    }
                    more.signalAll()
                }
            }
        } finally {
            lock.withLock {
                closed = true
                more.signalAll()
            }
        }
    }

    /**
     * [intent] asking for this microphone's audio instead of the recognizer's own: a fresh pipe that starts with
     * everything kept so far. The one handed out before is closed.
     */
    fun inject(intent: Intent): Intent {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val pipe = Pipe(write)
        lock.withLock {
            current?.stop()
            current = pipe
        }
        thread(name = "PreBufferedMic.pipe", isDaemon = true) { pipe.pump() }
        return intent
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
    }

    /** Stops handing audio to the recognizer (it falls back to its own microphone next). */
    fun detach() {
        lock.withLock { current?.stop(); current = null }
    }

    fun close() {
        closed = true
        detach()
        runCatching { record.stop() }
        runCatching { reader.join(JOIN_MS) }
        record.release()
    }

    private inner class Pipe(write: ParcelFileDescriptor) {
        private val out = ParcelFileDescriptor.AutoCloseOutputStream(write)
        @Volatile private var stopped = false

        fun pump() {
            var next = lock.withLock { dropped }
            try {
                while (true) {
                    val chunk = lock.withLock {
                        while (!stopped && !closed && next >= dropped + chunks.size) more.await()
                        when {
                            stopped -> null
                            next >= dropped + chunks.size -> null
                            else -> {
                                if (next < dropped) next = dropped
                                chunks[next - dropped]
                            }
                        }
                    } ?: break
                    out.write(chunk)
                    next++
                }
            } catch (_: IOException) {
                // The recognizer closed its end: it's done.
            } catch (_: InterruptedException) {
            } finally {
                runCatching { out.close() }
            }
        }

        fun stop() {
            stopped = true
            lock.withLock { more.signalAll() }
            runCatching { out.close() }
        }
    }

    companion object {
        const val RATE = 16_000
        private const val FRAME = RATE / 50
        /** Up to half a minute is kept for a recognizer tried after another; a longer dictation goes on live. */
        const val KEEP_MS = 30_000L
        private const val KEEP_CHUNKS = (KEEP_MS / 20).toInt()
        private const val SPEECH_LEVEL = 0.06f
        private const val JOIN_MS = 500L

        /** Whether this phone can hand a recognizer its own audio (Android 13+). */
        val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        /**
         * Opens the microphone now, or null when it can't (before Android 13, no permission, a call holding the audio's
         * routing, the microphone busy): the recognizer then listens with its own, as before.
         */
        @SuppressLint("MissingPermission")
        fun open(context: Context, onLevel: (Float) -> Unit = {}, tap: ((ShortArray, Int) -> Unit)? = null): PreBufferedMic? {
            if (!supported) return null
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
            // A call's routing (a chained voice chat, a phone call) picks the microphone: the recognizer's own follows it.
            if (context.getSystemService(AudioManager::class.java)?.mode?.let { it != AudioManager.MODE_NORMAL } == true) return null
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val record = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME * 2 * 8))
            } catch (_: Exception) {
                return null
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return null
            }
            try {
                record.startRecording()
            } catch (_: Exception) {
                record.release()
                return null
            }
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { record.stop() }
                record.release()
                return null
            }
            return PreBufferedMic(record, onLevel, tap)
        }
    }
}

/**
 * Whether a listen that used the pre-buffered microphone should be tried again with the recognizer's own: it failed on
 * the audio or the client before anything was heard, or it heard nothing while the microphone heard someone talking
 * (a recognizer that took the pipe and ignored it).
 */
fun preBufferedRetry(error: Int?, heardAnything: Boolean, micSpeechMs: Long): Boolean = when {
    heardAnything -> false
    error == android.speech.SpeechRecognizer.ERROR_AUDIO || error == android.speech.SpeechRecognizer.ERROR_CLIENT -> true
    else -> micSpeechMs >= IGNORED_PIPE_SPEECH_MS
}

/** How much speech the microphone must have heard for "the recognizer heard nothing" to mean it ignored the pipe. */
const val IGNORED_PIPE_SPEECH_MS = 600L
