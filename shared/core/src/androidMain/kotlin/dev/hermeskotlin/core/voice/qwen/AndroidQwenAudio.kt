package dev.hermeskotlin.core.voice.qwen

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import dev.hermeskotlin.core.voice.AndroidLiveCall
import dev.hermeskotlin.core.voice.LiveCallRouting
import org.koin.mp.KoinPlatform
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

actual fun qwenLivePlatform(): QwenLivePlatform? {
    val context = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Context>() }.getOrNull() ?: return null
    return JvmQwenLivePlatform(OkHttpQwenSockets()) { AndroidQwenAudio(context) }
}

/**
 * A Qwen call's sound on the phone, routed as a GPT-Live call is ([LiveCallRouting]: a call headset, else other
 * earphones as media, else the speaker): the voice-communication microphone with the phone's echo canceller and noise
 * suppressor, and the voice's PCM through an [AudioTrack] fed from a queue that [flush] empties when the person cuts in.
 *
 * Ported from BookahCoding/Hikyaku-for-Android 6d6569f5009f (MIT): core/qwen/AndroidQwenLiveEngine.kt.
 */
class AndroidQwenAudio(context: Context) : QwenAudio {
    private val appContext = context.applicationContext
    private val route = LiveCallRouting(appContext)
    private var systemRouting = false
    private var lost: (() -> Unit)? = null

    @Volatile private var closed = false
    @Volatile private var micLevel = 0f
    @Volatile private var record: AudioRecord? = null
    @Volatile private var track: AudioTrack? = null
    private var recorder: Thread? = null
    private var playerThread: Thread? = null
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val generation = AtomicInteger()
    /** Frames written to the track; the voice is speaking while it hasn't played them all. */
    @Volatile private var written = 0L
    private val trackLock = Any()

    override fun useSystemAudioRouting() {
        systemRouting = true
    }

    override fun onOutputLost(lost: () -> Unit) {
        this.lost = lost
    }

    @SuppressLint("MissingPermission") // The voice chat asks for the microphone before any call starts.
    override fun start(onFrame: (ByteArray) -> Unit) {
        if (!systemRouting) route.route { lost?.invoke() }
        val playout = if (systemRouting) null else route.playout()
        startTrack(playout)
        val minBuffer = AudioRecord.getMinBufferSize(QWEN_INPUT_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val made = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            QWEN_INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, QWEN_INPUT_CHUNK_SAMPLES * 2 * 4),
        )
        if (made.state != AudioRecord.STATE_INITIALIZED) {
            made.release()
            close()
            error("The microphone isn't available.")
        }
        record = made
        val effects = buildList {
            if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(made.audioSessionId) }.getOrNull()?.let(::add)
            if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(made.audioSessionId) }.getOrNull()?.let(::add)
        }
        effects.forEach { runCatching { it.enabled = true } }
        made.startRecording()
        if (made.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            effects.forEach { runCatching { it.release() } }
            close()
            error("The microphone didn't start.")
        }
        recorder = thread(name = "qwen-live-mic", isDaemon = true) {
            val chunk = ByteArray(QWEN_INPUT_CHUNK_SAMPLES * 2)
            try {
                while (!closed) {
                    val read = made.read(chunk, 0, chunk.size)
                    if (read <= 0) continue
                    val pcm = chunk.copyOf(read)
                    micLevel = AndroidLiveCall.level(pcm)
                    onFrame(pcm)
                }
            } catch (_: Exception) {
                // The recorder was released under it: the call is ending.
            } finally {
                effects.forEach { runCatching { it.release() } }
                micLevel = 0f
            }
        }
    }

    private fun startTrack(playout: AudioAttributes?) {
        val min = AudioTrack.getMinBufferSize(QWEN_OUTPUT_SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val made = AudioTrack.Builder()
            .setAudioAttributes(
                playout ?: AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(QWEN_OUTPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(min, QWEN_OUTPUT_SAMPLE_RATE))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        made.play()
        track = made
        playerThread = thread(name = "qwen-live-voice", isDaemon = true) {
            try {
                while (!closed) {
                    val chunk = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    write(made, chunk, generation.get())
                }
            } catch (_: InterruptedException) {
            } catch (_: Exception) {
                // Released under it: the call is ending.
            }
        }
    }

    private fun write(track: AudioTrack, chunk: ByteArray, gen: Int) {
        var offset = 0
        while (offset < chunk.size && !closed) {
            val wrote = synchronized(trackLock) {
                if (gen != generation.get()) return
                track.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_NON_BLOCKING)
            }
            if (wrote < 0) return
            if (wrote == 0) Thread.sleep(10) else {
                offset += wrote
                written += wrote / 2
            }
        }
    }

    override fun play(pcm: ByteArray) {
        if (!closed && pcm.isNotEmpty()) queue.offer(pcm)
    }

    override fun flush() {
        generation.incrementAndGet()
        queue.clear()
        synchronized(trackLock) {
            track?.let {
                runCatching { it.pause() }
                runCatching { it.flush() }
                runCatching { it.play() }
                // A flushed track starts its head again at 0.
                written = 0
            }
        }
    }

    override fun speaking(): Boolean {
        if (queue.isNotEmpty()) return true
        val head = runCatching { track?.playbackHeadPosition?.toLong() ?: 0L }.getOrDefault(0L) and 0xFFFFFFFFL
        return written - head > SPEAKING_TAIL_FRAMES
    }

    override fun micLevel(): Float = micLevel

    override fun close() {
        if (closed) return
        closed = true
        generation.incrementAndGet()
        queue.clear()
        record?.let { runCatching { it.stop() }; runCatching { it.release() } }
        record = null
        synchronized(trackLock) {
            track?.let {
                runCatching { it.pause() }
                runCatching { it.flush() }
                runCatching { it.release() }
            }
            track = null
        }
        playerThread?.interrupt()
        if (!systemRouting) runCatching { route.unroute() }
    }

    private companion object {
        /** A pause shorter than this between pieces still counts as speaking (about 80 ms at 24 kHz). */
        const val SPEAKING_TAIL_FRAMES = 2_000L
    }
}
