package dev.hermeskotlin.core.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * A nonverbal "mm-hm" while you talk (R4-1-22). During a long hands-free turn, a short soft hum now and then, in a pause
 * inside what you're saying, so you know it's still listening. The timing follows hermes-vox's Backchannel
 * (chezgoulet/hermes-vox @d0708da, GPL-3.0: reimplemented from its description, nothing copied): only after you've
 * talked a while, only inside a short pause well before the one that ends your turn, not after words that read as
 * finished, and rarely (a long gap between two, a few a minute at most). Its clips are recorded voices with no licence
 * that lets them be reused, so Luna's hum is made here: a hummed two-beat "mm-hm" from a pulse through a nasal
 * resonance, no words and no voice engine. It plays with the microphone open, so a hum the microphone heard back is
 * taken out of what was written down ([handsfree4StripBackchannels]).
 */

/** Across one voice chat: when hums played, for the gap and the cap. */
class Handsfree4BackchannelLedger(private val minGapMs: Long = MIN_GAP_MS, private val perMinute: Int = PER_MINUTE) {
    private val fired = ArrayDeque<Long>()

    fun allows(now: Long): Boolean {
        while (fired.isNotEmpty() && now - fired.first() >= 60_000L) fired.removeFirst()
        val last = fired.lastOrNull()
        return (last == null || now - last >= minGapMs) && fired.size < perMinute
    }

    fun record(now: Long) {
        fired.addLast(now)
    }

    companion object {
        const val MIN_GAP_MS = 20_000L
        const val PER_MINUTE = 2
    }
}

/**
 * One listen's backchannel: fed every frame's level (0..1, 20 ms frames) and the words so far, it says when a hum may
 * play. [endSilenceMs] is the quiet that ends the turn; a hum only ever lands well inside it.
 */
class Handsfree4Backchannel(
    private val endSilenceMs: Long,
    private val ledger: Handsfree4BackchannelLedger,
    private val now: () -> Long,
) {
    private var floor = -1f
    private var talkStart = -1L
    private var lastSpeech = -1L
    private var mutedUntil = 0L
    @kotlin.concurrent.Volatile private var partial = ""

    /** How many hums this listen played, for taking them out of its transcript. */
    var played = 0
        private set

    /** The words written down so far, where the gateway writes them as they're said. */
    fun words(text: String) {
        partial = text
    }

    /** One frame's [level]; true when a hum should play now (it's then counted as played). */
    fun level(level: Float): Boolean {
        val t = now()
        // Our own hum and its echo are neither speech nor the room.
        if (t < mutedUntil) return false
        val bar = max(SPEECH_BAR, if (floor < 0) SPEECH_BAR else floor * OVER_FLOOR)
        if (level >= bar) {
            if (talkStart < 0) talkStart = t
            lastSpeech = t
            return false
        }
        floor = if (floor < 0) level else floor * 0.95f + level * 0.05f
        if (talkStart < 0) return false
        val silent = t - lastSpeech
        if (lastSpeech - talkStart < MIN_TALK_MS) return false
        if (silent < PAUSE_MIN_MS || silent >= pauseCeilingMs(endSilenceMs)) return false
        if (readsFinished(partial)) return false
        if (!ledger.allows(t)) return false
        ledger.record(t)
        mutedUntil = t + MUTE_MS
        played++
        return true
    }

    companion object {
        /** You've talked this long (from your first word to your last) before a hum may come. */
        const val MIN_TALK_MS = 6_000L
        const val PAUSE_MIN_MS = 250L
        const val PAUSE_MAX_MS = 500L
        /** The hum and its echo. */
        const val MUTE_MS = 900L
        const val SPEECH_BAR = 0.025f
        const val OVER_FLOOR = 3f

        /** The latest a hum may start in a pause: well short of the quiet that ends the turn. */
        fun pauseCeilingMs(endSilenceMs: Long): Long = min(PAUSE_MAX_MS, endSilenceMs * 6 / 10)

        /** Words that end as a sentence does may be the end of the turn: no hum there. */
        fun readsFinished(words: String): Boolean = words.trimEnd().lastOrNull()?.let { it == '.' || it == '?' || it == '!' } == true
    }
}

/** Takes up to [played] hums the microphone heard back out of [transcript] ("Mm-hmm.", "Mhm", "Hmm"). */
fun handsfree4StripBackchannels(transcript: String, played: Int): String {
    if (played <= 0) return transcript
    var left = played
    val out = HUM_WORD.replace(transcript) { match -> if (left > 0) { left--; "" } else match.value }
    return out.replace(Regex("\\s+([,.!?])"), "$1").replace(Regex("^[\\s,.!?]+"), "").replace(Regex("\\s{2,}"), " ").trim()
}

private val HUM_WORD = Regex("""(?i)(?<![\p{L}'])(?:m+-?h+m+|m+\s?hm+|hm+|mm+)(?![\p{L}'])[.,!?]?""")

/** The app-made hums, as 16-bit mono PCM at [VOICE_CUE_SAMPLE_RATE]. Made once each. */
object Handsfree4Hum {
    private val clips = arrayOfNulls<ByteArray>(VARIANTS)

    const val VARIANTS = 3

    /** Hum number [variant] (any int; it wraps). */
    fun clip(variant: Int): ByteArray {
        val i = ((variant % VARIANTS) + VARIANTS) % VARIANTS
        clips[i]?.let { return it }
        return make(i).also { clips[i] = it }
    }

    private class Beat(val ms: Int, val fromHz: Double, val toHz: Double, val breathBeforeMs: Int = 0, val gapBeforeMs: Int = 0)

    private fun beats(variant: Int): List<Beat> = when (variant) {
        // "mm-hm": a level beat, then one that rises.
        0 -> listOf(Beat(190, 150.0, 143.0), Beat(230, 138.0, 172.0, breathBeforeMs = 40, gapBeforeMs = 70))
        // "mhm": shorter, the same shape.
        1 -> listOf(Beat(140, 155.0, 148.0), Beat(200, 142.0, 168.0, breathBeforeMs = 35, gapBeforeMs = 50))
        // "mm": one soft falling beat.
        else -> listOf(Beat(280, 152.0, 136.0))
    }

    private fun make(variant: Int): ByteArray {
        val rate = VOICE_CUE_SAMPLE_RATE
        val samples = ArrayList<Double>()
        var noise = 0x2545F491L
        var lowpass = 0.0
        for (beat in beats(variant)) {
            val gap = rate * beat.gapBeforeMs / 1000
            val breath = rate * beat.breathBeforeMs / 1000
            for (i in 0 until gap) {
                var s = 0.0
                if (i >= gap - breath) {
                    // A breath into the second beat: soft, low-passed noise that swells.
                    noise = (noise * 6364136223846793005L + 1442695040888963407L)
                    val white = ((noise ushr 33).toDouble() / (1L shl 30).toDouble()) - 1.0
                    lowpass += 0.25 * (white - lowpass)
                    val k = (i - (gap - breath)).toDouble() / breath
                    s = lowpass * 0.05 * k
                }
                samples += s
            }
            val n = rate * beat.ms / 1000
            var phase = 0.0
            for (i in 0 until n) {
                val t = i.toDouble() / n
                val f0 = beat.fromHz + (beat.toHz - beat.fromHz) * t
                phase += 2 * PI * f0 / rate
                var s = 0.0
                var k = 1
                while (k * f0 < 3_600.0) {
                    s += harmonicGain(k, k * f0) * sin(k * phase)
                    k++
                }
                samples += s * envelope(i, n)
            }
        }
        val peak = samples.maxOf { kotlin.math.abs(it) }.takeIf { it > 0 } ?: 1.0
        val pcm = ByteArray(samples.size * 2)
        for ((i, s) in samples.withIndex()) {
            val v = (s / peak * AMPLITUDE).toInt()
            pcm[2 * i] = v.toByte()
            pcm[2 * i + 1] = (v shr 8).toByte()
        }
        return pcm
    }

    /** A glottal pulse's falling harmonics through a nasal murmur: strong low resonance, a dip near 1 kHz, a faint top. */
    private fun harmonicGain(k: Int, hz: Double): Double {
        fun peak(center: Double, width: Double) = 1.0 / (1.0 + ((hz - center) / width).pow(2))
        val shape = 1.0 * peak(270.0, 120.0) + 0.35 * peak(520.0, 160.0) + 0.1 * peak(2_300.0, 300.0) + 0.04
        val dip = 1.0 - 0.6 * peak(1_000.0, 220.0)
        return k.toDouble().pow(-1.1) * shape * dip
    }

    /** Raised-cosine in and out, so no click. */
    private fun envelope(i: Int, n: Int): Double {
        val attack = VOICE_CUE_SAMPLE_RATE * 35 / 1000
        val release = VOICE_CUE_SAMPLE_RATE * 80 / 1000
        return when {
            i < attack -> 0.5 - 0.5 * cos(PI * i / attack)
            i > n - release -> 0.5 - 0.5 * cos(PI * (n - i).coerceAtLeast(0) / release)
            else -> 1.0
        }
    }

    /** Peak sample value: softer than the voice chat's cues, so it never covers the speaker. */
    const val AMPLITUDE = 5_000.0
}
