package dev.hermeskotlin.core.voice

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Levels one spoken line as its 16-bit PCM goes to the player, so a line that comes out quiet (a whisper or soft
 * voice tag, a quiet voice from the provider) is as audible as a normal one. A line at or over [TARGET_DB] isn't
 * touched: its bytes go through as they came.
 *
 * The line's level is its RMS over the 20 ms blocks that hold speech (blocks under [GATE_DB] are silence between words),
 * from the start of the line. A quiet line gets one gain that brings it to the target, at most [MAX_GAIN_DB]. The gain
 * follows the whole line so far, not the last syllable, and rises by at most [RELEASE_DB_PER_SECOND], so it doesn't pump;
 * a stretch [SEGMENT_DROP_DB] under the line for [SEGMENT_SECONDS] (a whisper half way) is levelled on its own. A loud
 * passage pulls the gain down within [ATTACK_SECONDS], the gain never lifts the last second's peaks past [CEILING], and
 * what's raised goes through a soft limiter that stays under full scale.
 *
 * One per line: [process] each chunk in order. [channels] interleaved samples are treated as one stream.
 */
class SpokenLineLeveler(sampleRate: Int, channels: Int = 1) {
    private val rate = (if (sampleRate > 0) sampleRate else 24_000) * channels.coerceAtLeast(1)
    private val blockFrames = max(1, (rate * BLOCK_SECONDS).toInt())
    private val attackFrames = max(1, (rate * ATTACK_SECONDS).toInt())
    private val minSpeechFrames = max(1, (rate * MIN_SPEECH_SECONDS).toInt())
    private val windowFrames = max(1, (rate * WINDOW_SECONDS).toInt())
    private val segmentFrames = max(1, (rate * SEGMENT_SECONDS).toInt())

    private class Block(val energy: Double, val frames: Int, val peak: Float, val speech: Boolean)

    private var energy = 0.0
    private var speechFrames = 0
    private var lineEnergy = 0.0
    private var lineSpeechFrames = 0
    private val window = ArrayDeque<Block>()
    private var windowTotal = 0
    private var acquired = false
    private var processed = 0L
    /** An odd byte a chunk ended on, waiting for its other half. */
    private var carry: Byte? = null

    /** The gain in effect at the end of what was processed so far. */
    var gain: Float = 1f
        private set

    /** The line's speech level as it arrived, in dBFS; null while no speech was measured. */
    val levelDb: Double?
        get() = if (lineSpeechFrames > 0) 10 * log10(max(lineEnergy / lineSpeechFrames, 1e-12)) else null

    /** [chunk] (16-bit little-endian PCM), levelled. A line that needs nothing comes back as the same bytes. */
    fun process(chunk: ByteArray): ByteArray {
        if (chunk.isEmpty()) return chunk
        val bytes = carry?.let { byteArrayOf(it) + chunk } ?: chunk
        val whole = bytes.size - bytes.size % 2
        carry = if (whole < bytes.size) bytes[bytes.size - 1] else null
        val count = whole / 2
        if (count == 0) return ByteArray(0)
        val samples = FloatArray(count) { i -> sample(bytes, i) }
        val out = process(samples)
        if (out === samples && carry == null && bytes === chunk) return chunk
        val result = ByteArray(whole)
        for (i in 0 until count) {
            val v = (out[i] * 32768f).toInt().coerceIn(-32768, 32767)
            result[2 * i] = (v and 0xFF).toByte()
            result[2 * i + 1] = (v shr 8 and 0xFF).toByte()
        }
        return result
    }

    /** [samples] (-1..1), levelled: the same array when nothing changed. */
    fun process(samples: FloatArray): FloatArray {
        val count = samples.size
        if (count == 0) return samples
        val wanted = ArrayList<Float>(count / blockFrames + 1)
        var acquiredAt = -1
        var start = 0
        while (start < count) {
            val end = min(count, start + blockFrames)
            measure(samples, start, end)
            if (!acquired && speechFrames >= minSpeechFrames) {
                acquired = true
                acquiredAt = wanted.size
            }
            wanted += if (acquired) wantedGain() else 1f
            start = end
        }
        // The line's first speech was measured in this chunk, none of which has played: it all gets that gain, from
        // its first sample when it opens the line, else moving there over the chunk's first block.
        var settingIn = false
        if (acquiredAt >= 0) {
            val first = wanted[acquiredAt]
            for (i in 0 until acquiredAt) wanted[i] = first
            if (processed == 0L) gain = first else settingIn = true
        }
        processed += count
        if (gain == 1f && wanted.all { it == 1f }) return samples
        val out = samples.copyOf()
        val risePerBlock = 10.0.pow(RELEASE_DB_PER_SECOND * BLOCK_SECONDS / 20).toFloat()
        start = 0
        var block = 0
        while (start < count) {
            val end = min(count, start + blockFrames)
            val target = wanted[block]
            if (!(gain == 1f && target == 1f)) {
                val from = gain
                // Down within the attack; up no faster than the release.
                val to = if (target < from || settingIn) target else min(target, from * risePerBlock)
                val ramp = if (target < from) min(attackFrames, end - start) else end - start
                settingIn = false
                for (i in start until end) {
                    val step = i - start
                    val now = if (step >= ramp) to else from + (to - from) * (step + 1) / ramp
                    out[i] = limit(samples[i] * now)
                }
                gain = to
            }
            start = end
            block++
        }
        return out
    }

    private fun measure(samples: FloatArray, start: Int, end: Int) {
        var sum = 0.0
        var peak = 0f
        for (i in start until end) {
            val v = samples[i]
            sum += (v * v).toDouble()
            peak = max(peak, abs(v))
        }
        val frames = end - start
        val speech = sum / frames >= GATE
        if (speech) {
            energy += sum
            speechFrames += frames
            lineEnergy += sum
            lineSpeechFrames += frames
        }
        window.addLast(Block(sum, frames, peak, speech))
        windowTotal += frames
        while (window.size > 1 && windowTotal - window.first().frames >= windowFrames) windowTotal -= window.removeFirst().frames
        // A stretch well under the line so far (a whisper half way through): levelled as a line of its own.
        val (recentEnergy, recentFrames) = recentSpeech()
        if (acquired && recentFrames >= segmentFrames && speechFrames > recentFrames) {
            if (recentEnergy / recentFrames < energy / speechFrames * SEGMENT_DROP) {
                energy = recentEnergy
                speechFrames = recentFrames
            }
        }
    }

    private fun recentSpeech(): Pair<Double, Int> {
        var sum = 0.0
        var frames = 0
        for (b in window) if (b.speech) {
            sum += b.energy
            frames += b.frames
        }
        return sum to frames
    }

    /** Up to the target, never past what the last second's peaks leave room for, and never down. */
    private fun wantedGain(): Float {
        if (speechFrames <= 0) return 1f
        var level = sqrt(energy / speechFrames)
        // A passage far louder than the line so far counts at once (less 6 dB), before the line's level catches up.
        val (recentEnergy, recentFrames) = recentSpeech()
        if (recentFrames > 0) level = max(level, sqrt(recentEnergy / recentFrames) / 2)
        var wanted = (TARGET / max(level, 1e-9)).toFloat()
        val peak = window.maxOfOrNull { it.peak } ?: 0f
        if (peak > 0f) wanted = min(wanted, CEILING / peak)
        return wanted.coerceIn(1f, MAX_GAIN)
    }

    companion object {
        /** The speech level a quiet line is raised to, in dBFS. */
        const val TARGET_DB = -24.0
        /** The most a line is ever raised. */
        const val MAX_GAIN_DB = 15.0
        /** A block under this level is silence between words. */
        const val GATE_DB = -50.0
        const val BLOCK_SECONDS = 0.02
        /** Speech measured before the line's level counts: a syllable, whose soft onset alone would look quiet. */
        const val MIN_SPEECH_SECONDS = 0.15
        const val WINDOW_SECONDS = 1.0
        const val SEGMENT_SECONDS = 0.6
        const val SEGMENT_DROP_DB = 8.0
        const val RELEASE_DB_PER_SECOND = 6.0
        const val ATTACK_SECONDS = 0.005
        const val CEILING = 0.95f
        const val KNEE = 0.89f
        const val TOP = 0.99f

        private val TARGET = 10.0.pow(TARGET_DB / 20)
        private val GATE = 10.0.pow(GATE_DB / 10)
        private val SEGMENT_DROP = 10.0.pow(-SEGMENT_DROP_DB / 10)
        private val MAX_GAIN = 10.0.pow(MAX_GAIN_DB / 20).toFloat()

        /** The soft limiter: unchanged up to [KNEE], then bent so nothing reaches full scale. */
        fun limit(sample: Float): Float {
            val size = abs(sample)
            if (size <= KNEE) return sample
            val bent = KNEE + (TOP - KNEE) * tanh(((size - KNEE) / (TOP - KNEE)).toDouble()).toFloat()
            return if (sample < 0) -bent else bent
        }

        private fun sample(bytes: ByteArray, i: Int): Float =
            ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() / 32768f
    }
}

/**
 * A WAV clip's speech levelled as one line ([SpokenLineLeveler]); any other clip (MP3, Ogg), or one that needs nothing,
 * comes back as it was.
 */
fun levelSpokenClip(audio: SpokenAudio): SpokenAudio {
    if ("wav" !in audio.mimeType.lowercase()) return audio
    val format = wavFormat(audio.bytes) ?: return audio
    if (format.bits != 16) return audio
    val pcm = audio.bytes.copyOfRange(format.dataStart, format.dataEnd)
    val levelled = SpokenLineLeveler(format.sampleRate, format.channels).process(pcm)
    if (levelled === pcm) return audio
    val bytes = audio.bytes.copyOf()
    levelled.copyInto(bytes, format.dataStart)
    return SpokenAudio(bytes, audio.mimeType)
}

/** Where a WAV file's PCM is, and how it's laid out; null for anything else. */
internal class WavFormat(val sampleRate: Int, val channels: Int, val bits: Int, val dataStart: Int, val dataEnd: Int)

internal fun wavFormat(bytes: ByteArray): WavFormat? {
    fun int(at: Int) = (bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() and 0xFF shl 8) or
        (bytes[at + 2].toInt() and 0xFF shl 16) or (bytes[at + 3].toInt() and 0xFF shl 24)
    fun short(at: Int) = (bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() and 0xFF shl 8)
    fun tag(at: Int) = bytes.decodeToString(at, at + 4)
    if (bytes.size < 12 || tag(0) != "RIFF" || tag(8) != "WAVE") return null
    var at = 12
    var rate = 0
    var channels = 0
    var bits = 0
    while (at + 8 <= bytes.size) {
        val id = tag(at)
        val size = int(at + 4)
        val body = at + 8
        if (size < 0) return null
        when (id) {
            "fmt " -> if (body + 16 <= bytes.size) {
                if (short(body) != 1) return null
                channels = short(body + 2)
                rate = int(body + 4)
                bits = short(body + 14)
            }
            "data" -> {
                if (rate <= 0 || channels <= 0) return null
                val end = min(bytes.size, body + size)
                return WavFormat(rate, channels, bits, body, end - (end - body) % 2)
            }
        }
        at = body + size + size % 2
    }
    return null
}
