package dev.hermeskotlin.core.media

import kotlin.math.abs
import kotlin.math.max

/** An audio clip's look in a chat: its measured length and [peaks] (0..1), or null peaks when it couldn't be decoded. */
class AudioWave(val durationMs: Long, val peaks: FloatArray?) {
    val bytes: Int get() = 48 + (peaks?.size ?: 0) * 4
}

/**
 * The loudest sample per stretch of decoded PCM, in bounded memory: when [maxWindows] fill up, neighbours merge (the
 * louder of each pair) and each window covers twice the time, so a clip of any length costs at most [maxWindows]
 * floats. After avifenesh/hermes-android-app's PeakMeter (MIT).
 */
class PeakMeter(sampleRate: Int, windowMs: Int = 10, private val maxWindows: Int = 4096) {
    init {
        require(sampleRate > 0 && windowMs > 0 && maxWindows >= 2 && maxWindows % 2 == 0)
    }

    var windowFrames: Long = max(1L, sampleRate.toLong() * windowMs / 1000)
        private set
    var frames: Long = 0
        private set
    private val windows = FloatArray(maxWindows)
    private var count = 0
    private var inWindow = 0L
    private var peak = 0f
    val windowCount: Int get() = count + if (inWindow > 0) 1 else 0

    /** Interleaved 16-bit PCM. */
    fun addPcm16(pcm: ShortArray, length: Int = pcm.size, channels: Int = 1) {
        val ch = channels.coerceAtLeast(1)
        var i = 0
        while (i + ch <= length) {
            var p = 0
            for (c in 0 until ch) p = max(p, abs(pcm[i + c].toInt()))
            frame(p / 32768f)
            i += ch
        }
    }

    /** Interleaved float PCM in -1..1. */
    fun addFloat(pcm: FloatArray, length: Int = pcm.size, channels: Int = 1) {
        val ch = channels.coerceAtLeast(1)
        var i = 0
        while (i + ch <= length) {
            var p = 0f
            for (c in 0 until ch) p = max(p, abs(pcm[i + c]))
            frame(p.coerceAtMost(1f))
            i += ch
        }
    }

    private fun frame(p: Float) {
        if (p > peak) peak = p
        frames++
        if (++inWindow >= windowFrames) close()
    }

    private fun close() {
        if (count == maxWindows) {
            for (i in 0 until maxWindows / 2) windows[i] = max(windows[2 * i], windows[2 * i + 1])
            count = maxWindows / 2
            windowFrames *= 2
            // The open window keeps its frames: it is longer now, and only a full one closes.
            if (inWindow < windowFrames) return
        }
        windows[count++] = peak
        peak = 0f
        inWindow = 0
    }

    /** [buckets] peaks scaled to the loudest; null when nothing was decoded. */
    fun finish(buckets: Int): FloatArray? {
        if (frames == 0L) return null
        val all = FloatArray(windowCount)
        windows.copyInto(all, 0, 0, count)
        if (inWindow > 0) all[count] = peak
        val out = poolPeaks(all, buckets)
        val top = out.maxOrNull() ?: 0f
        if (top > 0f) for (i in out.indices) out[i] /= top
        return out
    }
}

/** [src] as [n] values: the loudest of each group when shrinking, the nearest when stretching. */
fun poolPeaks(src: FloatArray, n: Int): FloatArray {
    if (n <= 0 || src.isEmpty()) return FloatArray(n.coerceAtLeast(0))
    val out = FloatArray(n)
    for (b in 0 until n) {
        val from = (b.toLong() * src.size / n).toInt()
        val to = max(from + 1, ((b + 1).toLong() * src.size / n).toInt())
        var m = 0f
        for (i in from until to.coerceAtMost(src.size)) if (src[i] > m) m = src[i]
        out[b] = m
    }
    return out
}

/** How many of [bars] read as played at [progress]: a bar fills once the playhead passes its middle. */
fun playedBars(progress: Float, bars: Int): Int = kotlin.math.round(progress.coerceIn(0f, 1f) * bars).toInt().coerceIn(0, bars)

/** How many bars of [barPx] with [gapPx] between fit in [widthPx]. */
fun waveBarCount(widthPx: Float, barPx: Float, gapPx: Float): Int =
    if (widthPx < barPx || barPx <= 0f) 0 else ((widthPx + gapPx) / (barPx + gapPx)).toInt()

/**
 * Waveforms by clip key, at most [maxBytes] of them; the least recently used goes first. Used on the main thread only
 * (the chat reads it while composing and fills it after a decode returns there).
 */
class AudioWaveCache(private val maxBytes: Int = 256 * 1024) {
    private val map = LinkedHashMap<String, AudioWave>()
    var bytes = 0
        private set

    fun get(key: String): AudioWave? = map.remove(key)?.also { map[key] = it }

    fun put(key: String, wave: AudioWave) {
        if (wave.bytes > maxBytes) return
        map.remove(key)?.let { bytes -= it.bytes }
        map[key] = wave
        bytes += wave.bytes
        val it = map.entries.iterator()
        while (bytes > maxBytes && it.hasNext()) {
            val e = it.next()
            if (e.key == key) continue
            bytes -= e.value.bytes
            it.remove()
        }
    }

    fun size(): Int = map.size
}

/** One turn of a decode loop: fed or drained something, nothing yet, or the stream's end. */
enum class PumpStep { Progress, Idle, End }

enum class PumpEnd { Done, Stalled, OutOfTime }

/** Bounds on a waveform's decode, so a stuck decoder or a huge file never holds a core. */
object WaveDecodeBounds {
    /** Above this a clip gets no waveform (over an hour of speech at 32 kb/s). */
    const val MAX_BYTES = 16L * 1024 * 1024

    /** Idle turns in a row before the decoder counts as stuck; a turn waits up to 20 ms, so about 6 s. */
    const val IDLE_TURNS = 300

    /** The whole decode's budget: 15 s plus a quarter of the clip; 60 s for a clip of unknown length. */
    fun budgetMs(containerMs: Long): Long = if (containerMs <= 0) 60_000 else 15_000 + containerMs / 4

    /**
     * [open]s, then runs [step] until the stream ends, the decoder stops answering for [idleTurns] turns, or [budgetMs]
     * passes on [now]. [checkActive] may throw to cancel; [close] runs on every way out, a failed [open] too.
     */
    fun pump(
        step: () -> PumpStep,
        close: () -> Unit,
        now: () -> Long,
        budgetMs: Long,
        idleTurns: Int = IDLE_TURNS,
        checkActive: () -> Unit = {},
        open: () -> Unit = {},
    ): PumpEnd {
        try {
            open()
            val start = now()
            var idle = 0
            while (true) {
                checkActive()
                if (now() - start > budgetMs) return PumpEnd.OutOfTime
                when (step()) {
                    PumpStep.End -> return PumpEnd.Done
                    PumpStep.Progress -> idle = 0
                    PumpStep.Idle -> if (++idle >= idleTurns) return PumpEnd.Stalled
                }
            }
        } finally {
            close()
        }
    }
}

/** Decodes a clip for its waveform; the platform's ([PlaySource] is how the chat's player reaches it). */
interface AudioWaveDecoder {
    /** [source]'s waveform with [buckets] peaks; never throws (a clip it can't read gives null peaks). */
    suspend fun decode(source: PlaySource, buckets: Int = WAVE_BUCKETS): AudioWave

    companion object {
        const val WAVE_BUCKETS = 64
    }
}

const val WAVE_BUCKETS = AudioWaveDecoder.WAVE_BUCKETS
