package dev.hermeskotlin.core.voice

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * How long the voice takes per character, learned from what it has already said: the cushion a streamed reply waits
 * for ([StreamedSpeechCushion]) is sized from the projected length of the text still to be voiced, and a fixed guess
 * undershoots slow voices. Each finished stream's audio ÷ characters feeds an average; projections carry [HEADROOM],
 * since holding a little too long costs one longer breath and holding too short costs a dozen chops.
 *
 * After keryx's SpeechPace (MIT).
 */
class StreamedSpeechPace(initialMsPerChar: Double = DEFAULT_MS_PER_CHAR) {
    var msPerChar: Double = initialMsPerChar
        private set

    /** Projected length of [chars] characters of speech, with headroom; 0 for nothing. */
    fun expectedMs(chars: Int): Long = if (chars <= 0) 0L else (chars * msPerChar * HEADROOM).toLong()

    /**
     * [chars] of text became [audioMs] of sound. Short ones are skipped (a one-word "Yes." carries a fixed onset that
     * isn't pace), and a runaway rendering isn't pace either.
     */
    fun learn(chars: Int, audioMs: Long) {
        if (chars < MIN_CHARS || audioMs <= 0) return
        val sample = audioMs.toDouble() / chars
        if (sample > RUNAWAY_MS_PER_CHAR || sample < MIN_MS_PER_CHAR) return
        msPerChar = msPerChar * (1 - WEIGHT) + sample * WEIGHT
    }

    companion object {
        const val DEFAULT_MS_PER_CHAR = 65.0
        const val HEADROOM = 1.15
        const val WEIGHT = 0.4
        const val MIN_CHARS = 12
        const val RUNAWAY_MS_PER_CHAR = 150.0
        /** Faster than this, the text wasn't what was voiced (a short spoken reply for a long written one). */
        const val MIN_MS_PER_CHAR = 15.0

        /** The pace learned on this device so far, shared by every streamed reply while the app runs. */
        val shared: StreamedSpeechPace = StreamedSpeechPace()
    }
}

/**
 * How much lead a stretch of speech needs before its held audio is let go (keryx's SentenceLead, MIT): lead is the audio
 * still queued in the player plus what's held back, and it has to cover the projected shortfall. At an arrival [rate]
 * r < 1 (audio ms per wall ms), every second of audio still to come lands (1 − r) seconds late, so `remaining` ms to come
 * needs `remaining × (1 − r)` of lead on top of [baseMs]. A stretch that ran dry has disproved its estimate: each dry
 * assumes at least [ASSUMED_REMAINING_MS] more, doubling, and the base breath doubles too, so a slow stretch costs a few
 * deliberate pauses rather than a chop every few hundred milliseconds. Never more than [maxMs].
 */
object StreamedSpeechLead {
    const val ASSUMED_REMAINING_MS = 1_000L

    fun neededMs(baseMs: Long, rate: Double, remainingMs: Long, dryCount: Int, maxMs: Long): Long {
        val dries = max(0, dryCount)
        val assumed = if (dries == 0) 0L else ASSUMED_REMAINING_MS shl min(dries - 1, 4)
        val remaining = max(remainingMs, assumed)
        val shortfall = 1.0 - min(rate, 1.0)
        val base = baseMs shl min(dries, 3)
        return min(maxMs, (remaining * shortfall).roundToLong() + base)
    }
}

/**
 * Holds a streamed reply's audio back until there's enough of it to play without stuttering (keryx's PcmPlayer rule 4,
 * MIT): before the first word, and again whenever the player is about to run dry while the stream is still coming,
 * enough is held to cover what's projected to arrive late at the measured rate, sized from the text sent to the voice
 * ([textChars]) at the learned [pace]. A stream that pauses for longer than [NEW_STRETCH_MS] (the agent working between
 * sentences) starts a new stretch, with its own rate and no count of dries: that pause isn't a stall.
 *
 * Pure: the player feeds it each chunk with how much audio it still has queued, and writes what it returns. Bytes are
 * input bytes ([bytesPerSecond] of them a second).
 */
class StreamedSpeechCushion(
    private val bytesPerSecond: Int,
    private val textChars: () -> Int = { 0 },
    private val pace: StreamedSpeechPace = StreamedSpeechPace.shared,
    private val clock: () -> Long,
) {
    private val held = ArrayList<ByteArray>()
    private var heldBytes = 0L
    /** Holding back: before the first sound, and again after a dry. */
    var holding = true
        private set
    private var started = false
    /** Wall time of this stretch's first byte, the rate's clock. */
    private var stretchStart = 0L
    /** Audio of this stretch let go so far, in ms. */
    private var stretchReleasedMs = 0L
    private var dries = 0
    private var lastChunkAt = -1L
    /** All the audio let go, in ms, for learning the pace. */
    private var totalMs = 0L

    /** How many times the player was about to run dry and the audio was held again. */
    var dryCount = 0
        private set

    /**
     * Takes [chunk]; returns what to write now (all that was held with it, once there's enough), or null to hold on.
     * [queuedMs] is the audio the player still has to play.
     */
    fun offer(chunk: ByteArray, queuedMs: Long): ByteArray? {
        val now = clock()
        val paused = lastChunkAt >= 0 && now - lastChunkAt > NEW_STRETCH_MS
        lastChunkAt = now
        if (started && paused) {
            // The agent worked a while between sentences: the next one gets its breath, as a new stretch.
            newStretch()
            holding = true
        } else if (!holding && started && queuedMs < DRY_MS) {
            // About to run dry mid-stream: hold again and build the lead back up.
            dries++
            dryCount++
            holding = true
        }
        if (!holding) return release(listOf(chunk), chunk.size.toLong())
        if (stretchStart == 0L) stretchStart = now
        held += chunk
        heldBytes += chunk.size
        val haveMs = heldBytes * 1000 / bytesPerSecond
        val queued = if (started) queuedMs else 0L
        val base = if (started) LEAD_MS else PREBUFFER_MS
        val lead = haveMs + queued
        if (lead < base) return null
        val elapsed = max(1L, now - stretchStart)
        val rate = (stretchReleasedMs + haveMs).toDouble() / elapsed
        val remainingMs = max(0L, pace.expectedMs(textChars()) - totalMs - haveMs)
        if (lead < StreamedSpeechLead.neededMs(base, rate, remainingMs, dries, MAX_HOLD_MS)) return null
        return letGo()
    }

    /** The stream ended: everything still held plays now. */
    fun finish(): ByteArray? = if (heldBytes > 0) letGo() else null

    /** What the stream was, for the pace: [chars] of text became all the audio let go. */
    fun learn(chars: Int) = pace.learn(chars, totalMs)

    private fun newStretch() {
        stretchStart = 0
        stretchReleasedMs = 0
        dries = 0
    }

    private fun letGo(): ByteArray {
        holding = false
        started = true
        val chunks = held.toList()
        val bytes = heldBytes
        held.clear()
        heldBytes = 0
        return release(chunks, bytes)
    }

    private fun release(chunks: List<ByteArray>, bytes: Long): ByteArray {
        val ms = bytes * 1000 / bytesPerSecond
        stretchReleasedMs += ms
        totalMs += ms
        if (chunks.size == 1) return chunks[0]
        val out = ByteArray(bytes.toInt())
        var at = 0
        for (c in chunks) {
            c.copyInto(out, at)
            at += c.size
        }
        return out
    }

    companion object {
        /** The cushion before the first word. */
        const val PREBUFFER_MS = 400L
        /** The lead a later stretch needs; a gap this short between sentences is a breath, not a stall. */
        const val LEAD_MS = 250L
        /** Under this much queued audio mid-stream, the player is about to run dry. */
        const val DRY_MS = 60L
        /** Never hold longer than this: a pause past it reads as a hang. */
        const val MAX_HOLD_MS = 2_500L
        /** A silence in the stream this long is the agent working, and starts a new stretch. */
        const val NEW_STRETCH_MS = 1_500L
    }
}

/**
 * 16-bit little-endian PCM at [inRate] with [inChannels] (1 or 2) → 16-bit stereo at [outRate], an integer multiple of
 * it, interpolating linearly between input frames (keryx's PcmUpsampler, MIT, with stereo input too). A phone's audio
 * server is happiest with the 48 kHz stereo music apps feed it; a 24 kHz mono track was seen to stop taking data after
 * its first underrun on a Galaxy. Chunks may split a frame: the rest waits for the next one.
 */
class StreamedPcmUpsampler(private val inRate: Int, private val outRate: Int, private val inChannels: Int = 1) {
    init {
        require(inChannels == 1 || inChannels == 2) { "Can't upsample $inChannels-channel speech." }
        require(outRate % inRate == 0 && outRate >= inRate) { "outRate must be a multiple of inRate" }
    }

    private val factor = outRate / inRate
    private val frameBytes = 2 * inChannels
    private var carry = ByteArray(0)
    private var prevLeft: Int? = null
    private var prevRight: Int? = null

    /** One chunk of input as stereo output. */
    fun convert(input: ByteArray): ByteArray {
        val bytes = if (carry.isEmpty()) input else carry + input
        val usable = bytes.size - bytes.size % frameBytes
        carry = bytes.copyOfRange(usable, bytes.size)
        val frames = usable / frameBytes
        if (frames == 0) return ByteArray(0)
        val out = ByteArray(frames * factor * 4)
        var o = 0
        for (k in 0 until frames) {
            val at = k * frameBytes
            val left = sample(bytes, at)
            val right = if (inChannels == 2) sample(bytes, at + 2) else left
            val pl = prevLeft ?: left
            val pr = prevRight ?: right
            for (f in 0 until factor) {
                val l = pl + (left - pl) * (f + 1) / factor
                val r = pr + (right - pr) * (f + 1) / factor
                out[o++] = (l and 0xFF).toByte(); out[o++] = ((l shr 8) and 0xFF).toByte()
                out[o++] = (r and 0xFF).toByte(); out[o++] = ((r shr 8) and 0xFF).toByte()
            }
            prevLeft = left
            prevRight = right
        }
        return out
    }

    private fun sample(bytes: ByteArray, at: Int): Int = ((bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() shl 8)).toShort().toInt()

    companion object {
        /**
         * The rate a track plays [inRate] at: 48 kHz where it divides it, 44.1 kHz where that does (Piper's 22.05 kHz),
         * else its own rate, unconverted.
         */
        fun trackRate(inRate: Int): Int = when {
            inRate <= 0 -> inRate
            48_000 % inRate == 0 -> 48_000
            44_100 % inRate == 0 -> 44_100
            else -> inRate
        }
    }
}

/**
 * A player that streamed replies can ask to cushion ([StreamedSpeechCushion]) and play as 48 kHz stereo: the next
 * [SpeechPlayer.playPcm] call does, with [textChars] saying how much text has been sent to the voice so far. Other
 * calls (cues, tones) play as they always did.
 */
interface CushionedSpeechPlayer {
    fun cushionNextStream(textChars: () -> Int)
}
