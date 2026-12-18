package dev.hermeskotlin.core.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Plays silence on [attributes]' stream from construction until [close] (voice4, [ReplyOutputPrimer] decides when).
 *
 * On a Galaxy, while the phone is locked, Samsung keeps a process on the small CPU cores until it plays audio, and moves
 * it to the big ones within half a second once it does. A reply is made (on-device Kokoro, say) before it plays, so
 * without this its first sentence is made on the small cores. Silence is written 20 ms at a time from its own thread, so
 * the real reply's track can start the moment its first audio is ready: nothing queued here delays it.
 *
 * Any thread may [close] it, more than once: every caller returns with the track paused, without waiting for the
 * writer, and only the writer frees the track once it's out of `write()`. A writer still stuck in `write()`
 * [releaseBackstopMs] after a close has the track released from outside, which wakes it.
 *
 * Adapted from radio's OutputPrimer (https://github.com/beejsbj/radio @03b79c3, Apache-2.0, by Burooj).
 */
class AndroidOutputPrimer internal constructor(
    attributes: AudioAttributes,
    private val releaseBackstopMs: Long = RELEASE_BACKSTOP_MS,
    newTrack: (AudioAttributes) -> AudioTrack,
) : PrimingSilence {
    constructor(attributes: AudioAttributes) : this(attributes, newTrack = { silenceTrack(it) })

    private val lock = Any()
    @Volatile private var running = true
    private var released = false
    private var backstop: ScheduledFuture<*>? = null
    private val written = AtomicLong()

    /** Counted down when the writer has left, after the track was freed. */
    internal val writerLeft = CountDownLatch(1)

    /** Frames of silence written so far. */
    val framesWritten: Long get() = written.get()

    private val track: AudioTrack? = runCatching { newTrack(attributes) }.getOrNull()

    init {
        val t = track
        if (t == null) {
            running = false
            writerLeft.countDown()
        } else {
            Thread({
                val zeros = ByteArray(RATE / 50 * 2)
                try {
                    // Not once closed: close() may have run before this thread got going.
                    val started = synchronized(lock) { running.also { if (it) t.play() } }
                    while (started && running) {
                        // close() pauses the track, which makes a blocking write return. A track that takes nothing
                        // ends the primer rather than spin: it only ever helps.
                        val n = t.write(zeros, 0, zeros.size)
                        if (n <= 0) break
                        val more = synchronized(lock) { running.also { if (it) written.addAndGet(n / 2L) } }
                        if (!more) break
                    }
                } catch (_: Exception) {
                    // The primer only ever helps; the reply's own track still plays.
                } finally {
                    synchronized(lock) {
                        running = false
                        backstop?.cancel(false)
                        release(t)
                    }
                    writerLeft.countDown()
                }
            }, "LunaOutputPrimer").apply {
                isDaemon = true
                start()
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (!running) return
            running = false
            track?.let { t ->
                runCatching { t.pause(); t.flush() }
                backstop = REAPER.schedule({ synchronized(lock) { release(t) } }, releaseBackstopMs, TimeUnit.MILLISECONDS)
            }
        }
    }

    /** Frees [t] once, whichever of the writer and the backstop gets here first. Under [lock]. */
    private fun release(t: AudioTrack) {
        if (released) return
        released = true
        runCatching { t.release() }
    }

    private companion object {
        const val RATE = 24_000
        const val RELEASE_BACKSTOP_MS = 500L

        val REAPER = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "LunaPrimerReaper").apply { isDaemon = true } }

        fun silenceTrack(attributes: AudioAttributes): AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT))
            .build()
    }
}
