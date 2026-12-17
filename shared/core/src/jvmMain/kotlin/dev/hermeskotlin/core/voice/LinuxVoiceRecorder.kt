package dev.hermeskotlin.core.voice

import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class PcmFrame(val bytes: ByteArray, val sampleRate: Int, val channels: Int)

internal interface Microphone : AutoCloseable {
    fun start(onFrame: (PcmFrame) -> Unit, onFailure: (Throwable) -> Unit)
}

/** Owns one capture at a time; native callbacks only enqueue bounded, owned PCM frames. */
internal class LinuxVoiceRecorder(private val microphone: () -> Microphone) : VoiceRecorder {
    private val current = AtomicReference<Session?>()

    // Off the caller's thread, as Android records on IO: the caller is the UI's, and any stall there longer than the
    // frame buffer would fail the recording.
    override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording =
        withContext(Dispatchers.Default) { recordHere(activity, onLevel, onSpeech, null) }

    override suspend fun recordLive(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit, onAudio: (ByteArray) -> Unit): Recording =
        withContext(Dispatchers.Default) { recordHere(activity, onLevel, onSpeech, onAudio) }

    private suspend fun recordHere(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit, onAudio: ((ByteArray) -> Unit)?): Recording {
        // A recording cancelled just now may not have released its device yet (closing it takes a moment): a new one
        // waits for that instead of failing. One that's really still running fails after the wait.
        current.get()?.let { previous -> withTimeoutOrNull(3_000) { previous.released.await() } }
        val session = Session()
        check(current.compareAndSet(null, session)) { "A recording is already in progress." }
        var device: Microphone? = null
        var failure: Throwable? = null
        try {
            runInterruptible(Dispatchers.IO) {
                microphone().also { device = it }.start(session::frame, session::fail)
            }
            val pcm = ByteArrayOutputStream()
            val detector = EndOfSpeech(activity)
            var rate = 0
            var channels = 1
            var samples = 0L
            // What's heard goes on as the gateway's live words take it: mono, at LIVE_SAMPLE_RATE.
            val live = onAudio?.let { LiveResampler() }
            while (true) {
                currentCoroutineContext().ensureActive()
                // As long as Android waits for a silent microphone, which PulseAudio can be while it starts.
                val next = withTimeoutOrNull(5_000) { session.frames.receiveCatching() }
                    ?: error("The microphone stopped delivering audio.")
                if (next.isClosed) {
                    next.exceptionOrNull()?.let { throw it }
                    break
                }
                val frame = next.getOrThrow()
                check(frame.sampleRate in 8_000..192_000 && frame.channels in 1..2 &&
                    frame.bytes.isNotEmpty() && frame.bytes.size <= 8192 && frame.bytes.size % (frame.channels * 2) == 0) {
                    "The microphone returned an unsupported audio format."
                }
                if (rate == 0) { rate = frame.sampleRate; channels = frame.channels }
                check(rate == frame.sampleRate && channels == frame.channels) { "The microphone changed audio format." }
                check(pcm.size().toLong() + frame.bytes.size <= 32L * 1024 * 1024) { "The recording is too long." }
                pcm.write(frame.bytes)
                if (live != null) onAudio(live.of(frame.bytes, rate, channels))
                samples += frame.bytes.size / (channels * 2)
                val level = level(frame.bytes)
                onLevel(level)
                val heardBefore = detector.heardSpeech
                val done = detector.onFrame(level, samples * 1000 / rate)
                if (detector.heardSpeech && !heardBefore) onSpeech()
                if (done) break
            }
            session.complete()
            if (rate == 0) rate = 16_000
            return Recording(wav(pcm.toByteArray(), rate, channels), "audio/wav",
                detector.heardSpeech || session.finished && pcm.size() > rate * channels / 2)
        } catch (caught: Throwable) {
            failure = caught
            throw caught
        } finally {
            session.stop()
            var cleanupFailure: Throwable? = null
            try {
                withContext(NonCancellable + Dispatchers.IO) { device?.close() }
            } catch (cleanup: Throwable) { cleanupFailure = cleanup }
            try { onLevel(0f) } catch (cleanup: Throwable) {
                if (cleanupFailure == null) cleanupFailure = cleanup else cleanupFailure.addSuppressed(cleanup)
            } finally {
                current.compareAndSet(session, null)
                session.released.complete(Unit)
            }
            // A device that won't stop doesn't cost the user what they already said. It goes with a failed recording;
            // after a good one, a device that's still held fails the next start with its own error.
            cleanupFailure?.let { failure?.addSuppressed(it) }
        }
    }

    override fun finish() { current.get()?.finish() }

    private fun level(bytes: ByteArray): Float {
        var sum = 0.0
        for (index in bytes.indices step 2) {
            val sample = ((bytes[index].toInt() and 255) or (bytes[index + 1].toInt() shl 8)).toShort().toDouble()
            sum += sample * sample
        }
        // Match the shared voice detector's Android input level.
        return (sqrt(sum / (bytes.size / 2)) / 256.0 / 42.0).coerceAtMost(1.0).toFloat()
    }

    private class Session {
        private enum class End { Completed, Finished }
        private val terminal = AtomicReference<Any?>()
        // About 2.5 s of 10 ms frames: a GC pause or a busy dispatcher mustn't end the recording.
        val frames = Channel<PcmFrame>(256)
        val finished: Boolean get() = terminal.get() == End.Finished
        /** Completes once this session's device is closed and it's no longer [current]. */
        val released = CompletableDeferred<Unit>()
        fun frame(frame: PcmFrame) {
            if (terminal.get() == null && frames.trySend(frame).isFailure) fail(IllegalStateException("The microphone couldn't keep up."))
        }
        fun fail(failure: Throwable) {
            if (terminal.compareAndSet(null, failure)) frames.close(failure)
        }
        fun finish() {
            if (terminal.compareAndSet(null, End.Finished)) frames.close()
        }
        fun complete() {
            terminal.compareAndSet(null, End.Completed)
            (terminal.get() as? Throwable)?.let { throw it }
        }
        fun stop() {
            terminal.compareAndSet(null, End.Completed)
            frames.cancel()
        }
    }
}

/**
 * PCM as the gateway's live speech-to-text takes it ([LIVE_SAMPLE_RATE], mono, 16-bit little-endian), from what a
 * desktop microphone gives (often 48 kHz stereo): the channels averaged, then sampled linearly at the new rate. Keeps
 * where it was between frames, so a frame's end runs on into the next one's start.
 */
internal class LiveResampler(private val outRate: Int = LIVE_SAMPLE_RATE) {
    /** Where the next output sample falls, in input samples from the start of the next frame (may be negative). */
    private var position = 0.0
    private var last = 0.0

    fun of(bytes: ByteArray, rate: Int, channels: Int): ByteArray {
        val frames = bytes.size / (channels * 2)
        if (frames == 0) return ByteArray(0)
        val mono = DoubleArray(frames) { f ->
            var sum = 0.0
            for (c in 0 until channels) {
                val i = (f * channels + c) * 2
                sum += ((bytes[i].toInt() and 255) or (bytes[i + 1].toInt() shl 8)).toShort().toDouble()
            }
            sum / channels
        }
        val step = rate.toDouble() / outRate
        val out = java.io.ByteArrayOutputStream(((frames / step) + 2).toInt() * 2)
        while (position < frames - 1 || position < 0) {
            val at = position
            val sample = if (at < 0) {
                // Between the last frame's final sample and this one's first.
                last + (mono[0] - last) * (at + 1)
            } else {
                val i = at.toInt()
                mono[i] + (mono[(i + 1).coerceAtMost(frames - 1)] - mono[i]) * (at - i)
            }
            val v = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.write(v and 255)
            out.write((v shr 8) and 255)
            position += step
        }
        last = mono[frames - 1]
        position -= frames
        return out.toByteArray()
    }
}
