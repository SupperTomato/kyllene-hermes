package dev.hermeskotlin.core.look4

import kotlin.concurrent.atomics.*
import kotlin.concurrent.Volatile
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * How loud the spoken reply is right now, for the avatar's mouth. The player that streams a reply hands each block of
 * PCM it writes to a [Stream] ([feed]); the avatar asks [level] up to 60 times a second, which looks up the loudness of
 * what is being heard now (the player's head position), not of what was just written ahead of it.
 *
 * Nothing is recorded while no avatar is showing ([observed] is false): [stream] then returns null and players skip it all.
 */
@OptIn(ExperimentalAtomicApi::class)
object Look4LipSync {
    /** How many avatars are on screen now. */
    private val observers = AtomicInt(0)
    val observed: Boolean get() = observers.load() > 0

    private val current = AtomicReference<Stream?>(null)

    fun watch() {
        observers.incrementAndFetch()
    }

    fun unwatch() {
        observers.decrementAndFetch()
    }

    /**
     * A new reply stream of 16-bit PCM at [sampleRate], [channels] interleaved, whose frames heard so far [head] tells;
     * null while no avatar shows. It replaces the stream before it.
     */
    fun stream(sampleRate: Int, channels: Int, head: () -> Long): Stream? {
        if (!observed || sampleRate <= 0 || channels <= 0) return null
        return Stream(sampleRate, channels, head).also { current.store(it) }
    }

    /** The loudness heard now, 0..1; null when no reply is playing with a known level (the avatar then moves by itself). */
    fun level(): Float? = current.load()?.levelNow()

    /** The level of 16-bit samples whose root mean square is [rms] (of 32768): -50 dB is closed, -12 dB wide open. */
    fun levelOf(rms: Double): Float {
        if (rms <= 0.0) return 0f
        val db = 20 * log10(rms / 32768.0)
        return ((db - QUIET_DB) / (LOUD_DB - QUIET_DB)).toFloat().coerceIn(0f, 1f)
    }

    /** One reply's loudness, a value for every [BIN_MS] of audio, written by one thread and read by another. */
    class Stream internal constructor(private val sampleRate: Int, private val channels: Int, private val head: () -> Long) {
        private val binFrames = (sampleRate * BIN_MS / 1000).coerceAtLeast(1)
        // Written before [count], so a reader that sees a count finds at least that many values in the array it reads.
        @Volatile private var bins = FloatArray(256)
        @Volatile private var count = 0
        private var sum = 0.0
        private var inBin = 0
        private var carry: Int = -1
        @Volatile private var ended = false

        /** [length] bytes of [bytes] from [offset], just handed to the player. */
        fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
            var i = offset
            val end = offset + length
            if (carry >= 0 && i < end) {
                sample(((bytes[i].toInt() shl 8) or carry).toShort().toInt())
                carry = -1
                i++
            }
            while (i + 1 < end) {
                sample(((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toInt())
                i += 2
            }
            if (i < end) carry = bytes[i].toInt() and 0xFF
        }

        private var channel = 0
        private var frameSum = 0.0

        private fun sample(value: Int) {
            frameSum += value.toDouble() * value
            channel++
            if (channel < channels) return
            sum += frameSum / channels
            frameSum = 0.0
            channel = 0
            inBin++
            if (inBin < binFrames) return
            push(levelOf(sqrt(sum / inBin)))
            sum = 0.0
            inBin = 0
        }

        private fun push(value: Float) {
            var array = bins
            val n = count
            if (n == array.size) {
                array = array.copyOf(n * 2)
                array[n] = value
                bins = array
            } else {
                array[n] = value
            }
            count = n + 1
        }

        /** The loudness at the player's head now: the bin being heard, or 0 past the end. */
        internal fun levelNow(): Float? {
            if (ended) return null
            val n = count
            val array = bins
            val at = runCatching { head() }.getOrNull() ?: return null
            val bin = (at / binFrames).toInt()
            return if (bin in 0 until n) array[bin] else 0f
        }

        /** Finish the last, partial bin of a complete buffer before playback. */
        fun finishInput() {
            if (inBin > 0) push(levelOf(sqrt(sum / inBin)))
        }

        /** The reply has stopped playing. */
        fun end() {
            ended = true
            current.compareAndSet(this, null)
        }

        /** Values so far (tests). */
        internal fun levels(): List<Float> = bins.copyOf(count).toList()
    }

    const val BIN_MS = 20
    private const val QUIET_DB = -50.0
    private const val LOUD_DB = -12.0
}
