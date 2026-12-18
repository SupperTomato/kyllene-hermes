package dev.hermeskotlin.core.voice.handsfree

import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sqrt

/*
 * Voice Match (R3-25-2): a short enrollment (a few sentences said aloud) leaves an averaged speaker embedding on this
 * phone, and from then on the wake phrase and talking over a reply only count when the voice matches it, so a TV,
 * passengers or the app's own voice can't wake it or cut it off. The idea is hermes-vox's (PolyForm-Noncommercial:
 * nothing copied); the embeddings come from 3D-Speaker's CAM++ model through sherpa-onnx (`full` flavour), downloaded
 * when it's switched on. The enrollment audio is never kept; the voice print is a file outside every backup, and
 * deleting it is one tap.
 */

/** Where Voice Match checks a voice. */
enum class VoiceMatchUse {
    /** The wake phrase (and the resume phrase). */
    Wake,

    /** Talking over a reply. */
    CutIn,

    /** Each finished line of a hands-free call, before it's written down or sent (handsfree4's own-voice gate). */
    Line,
}

/** Why a voice was let through or not. */
enum class VoiceMatchVerdict {
    /** The enrolled voice. */
    Accepted,

    /** Someone else (or not clearly the enrolled voice). */
    DifferentSpeaker,

    /** Too little of it to tell. */
    TooShort,

    /** Nothing enrolled yet: nothing to match against, so it's let through. */
    NotEnrolled,

    /** The model isn't here or wouldn't run: let through, as without Voice Match. */
    Unavailable,
}

/** One check: its [verdict] and how alike the voices were (-1..1), when it got that far. */
data class VoiceMatchDecision(val verdict: VoiceMatchVerdict, val score: Float? = null) {
    /** Let through: accepted, or nothing to check against. */
    val passes: Boolean get() = verdict != VoiceMatchVerdict.DifferentSpeaker && verdict != VoiceMatchVerdict.TooShort

    /** Let through for [use]: a call's line too short to tell ("yes") goes, as only another voice is turned away. */
    fun passesFor(use: VoiceMatchUse): Boolean = if (use == VoiceMatchUse.Line) verdict != VoiceMatchVerdict.DifferentSpeaker else passes
}

/** The arithmetic of speaker embeddings: cosine similarity, and a profile averaged from several samples. */
object VoiceMatchMath {
    /** [vector] scaled to length 1; all zeros stays as it is. */
    fun normalized(vector: FloatArray): FloatArray {
        var sum = 0.0
        for (v in vector) sum += v.toDouble() * v
        val length = sqrt(sum)
        if (length == 0.0) return vector.copyOf()
        return FloatArray(vector.size) { (vector[it] / length).toFloat() }
    }

    /** How alike [a] and [b] point, -1..1; 0 when they differ in size or either is all zeros. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i]
            na += a[i].toDouble() * a[i]
            nb += b[i].toDouble() * b[i]
        }
        if (na == 0.0 || nb == 0.0) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    /** The voice print of [samples]: each normalized, then averaged, then normalized again. */
    fun profile(samples: List<FloatArray>): FloatArray {
        require(samples.isNotEmpty())
        val size = samples.first().size
        require(samples.all { it.size == size })
        val sum = DoubleArray(size)
        for (sample in samples) {
            val unit = normalized(sample)
            for (i in 0 until size) sum[i] += unit[i].toDouble()
        }
        return normalized(FloatArray(size) { (sum[it] / samples.size).toFloat() })
    }

    /** [embedding] against [profile] at [threshold], after [speechMs] of speech ([minSpeechMs] at least). */
    fun evaluate(profile: FloatArray?, embedding: FloatArray?, threshold: Float, speechMs: Long, minSpeechMs: Long = MIN_SPEECH_MS): VoiceMatchDecision = when {
        profile == null -> VoiceMatchDecision(VoiceMatchVerdict.NotEnrolled)
        speechMs < minSpeechMs -> VoiceMatchDecision(VoiceMatchVerdict.TooShort)
        embedding == null -> VoiceMatchDecision(VoiceMatchVerdict.Unavailable)
        else -> cosine(profile, embedding).let { score ->
            VoiceMatchDecision(if (score >= threshold) VoiceMatchVerdict.Accepted else VoiceMatchVerdict.DifferentSpeaker, score)
        }
    }

    /** The least speech a check needs, in ms: a wake phrase is about this long. */
    const val MIN_SPEECH_MS = 500L

    /** The least speech each enrollment sentence needs, in ms. */
    const val ENROLL_MIN_SPEECH_MS = 1_500L

    /** How many sentences an enrollment takes. */
    const val ENROLL_SAMPLES = 3
}

/** The thresholds Settings offers: how alike a voice must be to the voice print. */
val VOICE_MATCH_THRESHOLDS = listOf(0.4f, 0.5f, 0.6f)
const val VOICE_MATCH_THRESHOLD_DEFAULT = 0.5f

/** How much of the speech around a wake phrase or a cut-in is checked: the last this many ms. */
const val VOICE_MATCH_WINDOW_MS = 3_000L

/** How long after someone starts talking over a reply their voice is checked (the reply holds meanwhile). */
const val VOICE_MATCH_CUT_IN_MS = 900L

/**
 * Voice Match on this phone: its voice print ([enrolled]), checking a voice, enrolling, deleting. Audio is 16 kHz mono
 * samples in -1..1. Only the `full` flavour has one.
 */
interface VoiceMatcher {
    /** Whether a voice print is stored. */
    val enrolled: StateFlow<Boolean>

    /** The last check made at the wake phrase or a cut-in, for Settings to say why one was turned away. */
    val lastDecision: StateFlow<VoiceMatchDecision?>

    /** Whether the speaker model is here and loads. */
    fun available(): Boolean

    /** [samples] against the voice print. */
    fun check(samples: FloatArray): VoiceMatchDecision

    /**
     * Makes the voice print from [sentences], each a recording of one sentence; null when one has too little speech
     * (the caller asks for it again) or the model won't run. The recordings are dropped afterwards.
     */
    fun enroll(sentences: List<FloatArray>): Boolean

    /** Deletes the voice print. */
    fun delete()
}

/**
 * Whether a voice may [use] the wake phrase or cut in: Voice Match off for that use, nothing enrolled or no model
 * passes everyone (as without it). The recorder and the wake phrase ask it.
 */
fun interface VoiceMatchGate {
    fun accepts(use: VoiceMatchUse, samples: FloatArray): Boolean
}

/** How long [samples] (16 kHz) stand at speech, in ms, by a plain level bar: enough to say "too short". */
fun voiceMatchSpeechMs(samples: FloatArray, sampleRate: Int = 16_000, bar: Float = 0.02f): Long {
    val frame = sampleRate / 50
    var speech = 0L
    var i = 0
    while (i + frame <= samples.size) {
        var sum = 0.0
        for (j in i until i + frame) sum += samples[j].toDouble() * samples[j]
        if (sqrt(sum / frame) >= bar) speech += 20
        i += frame
    }
    return speech
}

/** 16-bit little-endian PCM as samples in -1..1. */
fun voiceMatchSamples(pcm16: ByteArray, length: Int = pcm16.size): FloatArray {
    val n = length / 2
    return FloatArray(n) { i -> ((pcm16[2 * i].toInt() and 0xFF) or (pcm16[2 * i + 1].toInt() shl 8)).toShort() / 32_768f }
}

/** The last [VOICE_MATCH_WINDOW_MS] heard, for checking the voice that just said the wake phrase. Thread-safe. */
class VoiceMatchRing(private val sampleRate: Int = 16_000, windowMs: Long = VOICE_MATCH_WINDOW_MS) {
    private val ring = FloatArray((sampleRate * windowMs / 1000).toInt())
    private var written = 0L

    @Synchronized
    fun add(pcm: ShortArray, length: Int) {
        for (i in 0 until length) {
            ring[(written % ring.size).toInt()] = pcm[i] / 32_768f
            written++
        }
    }

    /** What's in it, oldest first. */
    @Synchronized
    fun snapshot(): FloatArray {
        val kept = minOf(written, ring.size.toLong()).toInt()
        val out = FloatArray(kept)
        val end = (written % ring.size).toInt()
        if (written >= ring.size) {
            ring.copyInto(out, 0, end, ring.size)
            ring.copyInto(out, ring.size - end, 0, end)
        } else {
            ring.copyInto(out, 0, 0, end)
        }
        return out
    }

    @Synchronized
    fun clear() {
        written = 0
    }
}
