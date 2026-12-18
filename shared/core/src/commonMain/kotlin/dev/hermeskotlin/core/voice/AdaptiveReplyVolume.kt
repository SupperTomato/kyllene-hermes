package dev.hermeskotlin.core.voice

import kotlin.concurrent.Volatile
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Adaptive spoken-reply volume (voice4, off by default): replies come out softer at night and louder over a noisy
 * room, with nothing to touch. The noise is a low percentile of the levels a voice chat's own listening already
 * measures between turns, taken only while nobody speaks and nothing of the app's sounds; no audio is recorded for it.
 * The curve follows meet_blob's volume.ts, noise.ts and night.ts (https://github.com/ArnauFauquer/meet_blob @0baee57,
 * MIT): gain = night curve by the time of day + a boost for the room's noise; chimes drop less at night than speech.
 */

/** The phone's local time of day, in minutes since midnight. */
expect fun voice4MinuteOfDay(): Int

/** What plays: a spoken reply, or a short chime or cue (which drops less at night). */
enum class AdaptiveSound { Speech, Chime }

/**
 * The room's background noise, from the levels a voice chat's listening hands over (Desktop's scale: 1.0 is loud
 * speech). Only frames where nobody speaks and the app makes no sound count ([observe]'s flags); the noise is their
 * [PERCENTILE] over the last [WINDOW_MS]. Fed from the recorder's thread; [floor] is read from any.
 */
class RoomNoiseTracker(private val now: () -> Long) {
    private val times = ArrayDeque<Long>()
    private val levels = ArrayDeque<Float>()
    private var sinceFloor = 0

    /** The room's noise now, or null while too little was heard to say. */
    @Volatile var floor: Float? = null
        private set

    /** One listening frame's [level]; [speech]: someone is talking, [appSound]: the app is playing something. */
    fun observe(level: Float, speech: Boolean, appSound: Boolean) {
        if (speech || appSound || level.isNaN() || level < 0f) return
        val at = now()
        times.addLast(at)
        levels.addLast(level)
        while (times.isNotEmpty() && at - times.first() > WINDOW_MS) {
            times.removeFirst()
            levels.removeFirst()
        }
        while (levels.size > MAX_FRAMES) {
            times.removeFirst()
            levels.removeFirst()
        }
        if (++sinceFloor >= EVERY_FRAMES || floor == null) {
            sinceFloor = 0
            floor = if (levels.size < MIN_FRAMES) null else levels.sorted()[(levels.size * PERCENTILE).toInt().coerceIn(0, levels.size - 1)]
        }
    }

    companion object {
        /** A minute of listening: the room as it is now, not as it was this morning. */
        const val WINDOW_MS = 60_000L
        const val PERCENTILE = 0.2f
        /** Two seconds of 20 ms frames before the noise counts. */
        const val MIN_FRAMES = 100
        const val MAX_FRAMES = 3_000
        const val EVERY_FRAMES = 25
    }
}

/** How much softer or louder a reply plays, in dB, at [minuteOfDay] over a room at [noise] (null: not known). */
object AdaptiveReplyVolume {
    /** Full night from 22:30 to 06:30, reached over an hour either side. */
    const val NIGHT_FROM = 22 * 60 + 30
    const val NIGHT_UNTIL = 6 * 60 + 30
    const val RAMP_MINUTES = 60

    /** How much quieter a spoken reply plays at full night, and a chime. */
    const val NIGHT_SPEECH_DB = -9f
    const val NIGHT_CHIME_DB = -4f

    /** A room at [QUIET_NOISE] or under gets nothing; at [LOUD_NOISE] or over, the whole [MAX_BOOST_DB]. */
    const val QUIET_NOISE = 0.04f
    const val LOUD_NOISE = 0.25f
    const val MAX_BOOST_DB = 9f

    const val MIN_DB = -12f
    const val MAX_DB = 9f

    /** 0 by day, 1 at full night, between on the ramps. */
    fun nightness(minuteOfDay: Int): Float {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        // Minutes into the night (from NIGHT_FROM), on a 24-hour circle.
        val into = (m - NIGHT_FROM + 1440) % 1440
        val length = (NIGHT_UNTIL - NIGHT_FROM + 1440) % 1440
        return when {
            into <= length -> 1f
            // The hour before the night starts.
            into >= 1440 - RAMP_MINUTES -> (into - (1440 - RAMP_MINUTES)).toFloat() / RAMP_MINUTES
            // The hour after it ends.
            into <= length + RAMP_MINUTES -> 1f - (into - length).toFloat() / RAMP_MINUTES
            else -> 0f
        }
    }

    /** The boost for a room at [noise]: 0 in a quiet one, up to [MAX_BOOST_DB] in a loud one. */
    fun noiseBoostDb(noise: Float?): Float {
        if (noise == null) return 0f
        val t = ((noise - QUIET_NOISE) / (LOUD_NOISE - QUIET_NOISE)).coerceIn(0f, 1f)
        return t * MAX_BOOST_DB
    }

    fun gainDb(minuteOfDay: Int, noise: Float?, sound: AdaptiveSound = AdaptiveSound.Speech): Float {
        val night = nightness(minuteOfDay) * if (sound == AdaptiveSound.Speech) NIGHT_SPEECH_DB else NIGHT_CHIME_DB
        return (night + noiseBoostDb(noise)).coerceIn(MIN_DB, MAX_DB)
    }

    fun linear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()
}

/**
 * Plays 16-bit PCM [gain] times as loud: softer as it is, louder through [SpokenLineLeveler.limit]'s soft limiter so
 * nothing clips. A gain of 1 leaves the bytes as they came. Chunks may split a sample; the odd byte waits.
 */
class AdaptiveGain(val gain: Float) {
    private var carry: Byte? = null

    fun process(chunk: ByteArray): ByteArray {
        if (gain == 1f || chunk.isEmpty()) return chunk
        val bytes = carry?.let { byteArrayOf(it) + chunk } ?: chunk
        val whole = bytes.size - bytes.size % 2
        carry = if (whole < bytes.size) bytes[bytes.size - 1] else null
        val out = ByteArray(whole)
        var i = 0
        while (i < whole) {
            val sample = ((bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() shl 8)).toShort() / 32768f
            val scaled = sample * gain
            val shaped = if (gain > 1f) SpokenLineLeveler.limit(scaled) else scaled
            val v = (shaped * 32768f).roundToInt().coerceIn(-32768, 32767)
            out[i] = (v and 0xFF).toByte()
            out[i + 1] = (v shr 8 and 0xFF).toByte()
            i += 2
        }
        return out
    }
}

/** A WAV clip's PCM played [gain] times as loud; any other clip (MP3, Ogg) comes back as it was. */
fun adaptiveGainClip(audio: SpokenAudio, gain: Float): SpokenAudio {
    if (gain == 1f || "wav" !in audio.mimeType.lowercase()) return audio
    val format = wavFormat(audio.bytes) ?: return audio
    if (format.bits != 16) return audio
    val pcm = audio.bytes.copyOfRange(format.dataStart, format.dataEnd)
    val scaled = AdaptiveGain(gain).process(pcm)
    val bytes = audio.bytes.copyOf()
    scaled.copyInto(bytes, format.dataStart)
    return SpokenAudio(bytes, audio.mimeType)
}
