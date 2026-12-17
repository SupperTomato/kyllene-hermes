package dev.hermeskotlin.core.voice.handsfree

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlin.coroutines.CoroutineContext

/*
 * On-device neural end of speech for the hands-free voice chat (R3-9-1, R3-12-1). Two small models decide when the
 * speaker is done: Silero VAD says frame by frame whether someone is speaking (so a fan, a road or a TV don't hold a
 * turn open the way a loudness bar can), and Pipecat's Smart Turn v3.2 listens to the last eight seconds at a pause
 * and says whether the sentence sounds finished, so a finished one goes at a short pause and a mid-sentence one
 * isn't cut off. The decision logic follows 0t2/hermes-talaria-android's SpeechGate (MIT); the models run on the
 * phone only (LiteRT, `full` flavour), downloaded when the setting is switched on. Without them, or when one fails,
 * the recorder listens by loudness exactly as before.
 */

/** How likely one frame of [NeuralTurn.FRAME] samples (32 ms at 16 kHz, -1..1) is someone speaking, 0..1. Fed in order. */
fun interface NeuralSpeechDetector {
    fun speech(frame: FloatArray): Float
}

/** How likely the last eight seconds of a turn ([NeuralTurnFeatures.SAMPLES], oldest first) are a finished one, 0..1. */
fun interface NeuralTurnJudge {
    fun finished(audio: FloatArray): Float
}

/** Opens one [NeuralTurn] per recording; null while the setting is on loudness or the models aren't here or won't load. */
fun interface NeuralTurnSource {
    fun open(): NeuralTurn?
}

/**
 * One recording's neural end of speech: fed the microphone's 16-bit samples as they come ([feed]), it says how likely
 * the latest frame is speech, asks [judge] at set points into a pause ([judgeDue] / [judged]) and moves the pause that
 * ends the turn accordingly ([holdMs]). Not thread-safe except [judged], which may come from the judge's thread.
 */
class NeuralTurn(
    private val detector: NeuralSpeechDetector,
    private val judge: NeuralTurnJudge? = null,
    /** How far into a pause the judge is asked, once each. */
    private val judgeAtMs: List<Long> = JUDGE_AT_MS,
    /** How much speech there must be before the judge is asked at all: a word or two isn't a sentence yet. */
    private val judgeFromMs: Long = JUDGE_FROM_MS,
) {
    private val frame = FloatArray(FRAME)
    private var filled = 0

    /** The last eight seconds, for the judge, and how much of it belongs to this turn. */
    private val recent = FloatArray(NeuralTurnFeatures.SAMPLES)
    private var written = 0L
    private var turnSamples = 0

    private var voicedMs = 0L
    private var silentMs = 0L
    private var asked = 0

    /** Counts pauses, so a verdict that comes back after the speaker went on isn't used for the next pause. */
    private var pause = 0
    @kotlin.concurrent.Volatile private var pending: Int? = null
    @kotlin.concurrent.Volatile private var verdict: Float? = null
    @kotlin.concurrent.Volatile private var verdictPause = -1

    /** The detector threw: no neural opinion from here on, so the recorder goes by loudness. */
    var broken = false
        private set

    /** Someone has spoken for [START_AFTER_MS] since the recording began. */
    var started = false
        private set

    /** The latest frame's speech chance; null before the first frame or once [broken]. */
    var speech: Float? = null
        private set

    val hasJudge: Boolean get() = judge != null

    /** Feeds [length] samples of [pcm]; returns the latest speech chance, or null when there's no opinion (yet). */
    fun feed(pcm: ShortArray, length: Int = pcm.size): Float? {
        if (broken) return null
        for (i in 0 until length) {
            val value = pcm[i] / 32_768f
            recent[(written % recent.size).toInt()] = value
            written++
            if (started && turnSamples < recent.size) turnSamples++
            frame[filled++] = value
            if (filled == FRAME) {
                filled = 0
                step()
                if (broken) return null
            }
        }
        return speech
    }

    private fun step() {
        val chance = try {
            detector.speech(frame)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            broken = true
            speech = null
            return
        }
        speech = chance
        // Once speaking, a softer frame still counts: the end of a word is quieter than its start.
        val speaking = chance >= if (started) STAY else START
        if (speaking) {
            voicedMs += FRAME_MS
            if (silentMs > 0) pause++
            silentMs = 0
            asked = 0
            if (!started && voicedMs >= START_AFTER_MS) {
                started = true
                // The turn began with these frames, and a little before them.
                turnSamples = minOf(written, (voicedMs + BEFORE_MS) * SAMPLE_RATE / 1000).toInt()
            }
            return
        }
        silentMs += FRAME_MS
        // A click or a cough before anyone spoke isn't the start of a sentence.
        if (!started && silentMs >= 300) voicedMs = 0
    }

    /**
     * The audio to judge now, when a pause has reached the next of [judgeAtMs] after enough speech and no judgement is
     * under way; null otherwise. The caller judges it (off the recorder's thread) and hands the chance to [judged].
     */
    fun judgeDue(): FloatArray? {
        if (judge == null || broken || !started || pending != null) return null
        val next = judgeAtMs.getOrNull(asked) ?: return null
        if (voicedMs < judgeFromMs || silentMs < next) return null
        asked++
        pending = pause
        return lastTurn()
    }

    /** Runs the judge on [audio] (from [judgeDue]); 0..1, or null when it failed. */
    fun judgeNow(audio: FloatArray): Float? = try {
        judge?.finished(audio)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    /** The judge's [chance] for the audio [judgeDue] gave; null when it failed, which leaves it to the pause. */
    fun judged(chance: Float?) {
        val forPause = pending ?: return
        pending = null
        if (chance == null) return
        verdict = chance
        verdictPause = forPause
    }

    /**
     * The pause that ends the turn now, given [baseMs] (the chosen pause, as the transcript has moved it): shorter when
     * the judge heard a finished sentence in this pause, longer when it heard one clearly cut off mid-way.
     */
    fun holdMs(baseMs: Long): Long {
        val chance = verdict?.takeIf { verdictPause == pause && silentMs > 0 } ?: return baseMs
        return when {
            chance >= FINISHED -> minOf(baseMs, maxOf(FINISHED_MIN_MS, baseMs / 3))
            chance <= UNFINISHED -> baseMs + minOf(UNFINISHED_EXTRA_MS, baseMs)
            else -> baseMs
        }
    }

    /** The ring's last eight seconds, oldest first, with what came before the turn silenced. */
    private fun lastTurn(): FloatArray {
        val size = recent.size
        val out = FloatArray(size)
        val end = (written % size).toInt()
        val kept = minOf(written, size.toLong()).toInt()
        if (written >= size) {
            recent.copyInto(out, 0, end, size)
            recent.copyInto(out, size - end, 0, end)
        } else {
            // Less than eight seconds: silence before it.
            recent.copyInto(out, size - kept, 0, end)
        }
        val before = size - minOf(turnSamples, size)
        out.fill(0f, 0, before)
        return out
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        /** 32 ms, what Silero takes at 16 kHz. */
        const val FRAME = 512
        const val FRAME_MS = FRAME * 1000L / SAMPLE_RATE

        /** Speech from here when nobody has spoken yet; once speaking, down to [STAY]. */
        const val START = 0.5f
        const val STAY = 0.35f

        /** Sure enough that it's finished; unsure, the chosen pause decides. */
        const val FINISHED = 0.8f
        /** Sure enough that it's cut off mid-sentence. */
        const val UNFINISHED = 0.2f

        const val START_AFTER_MS = 200L
        const val BEFORE_MS = 200L
        const val JUDGE_FROM_MS = 600L
        val JUDGE_AT_MS = listOf(300L, 700L, 1_500L)
        const val FINISHED_MIN_MS = 400L
        const val UNFINISHED_EXTRA_MS = 1_000L
    }
}

/**
 * [turn] as a recorder runs it: [frame] feeds it and judges off the recorder's thread in [scope], so a judgement
 * (a few tens of milliseconds) never holds up reading the microphone. [close] once the recording is over.
 */
class NeuralTurnRun(
    val turn: NeuralTurn,
    private val scope: CoroutineScope,
    private val context: CoroutineContext = Dispatchers.Default,
) {
    private var judging: Deferred<Float?>? = null

    /** Feeds one frame; returns its speech chance, or null when the recorder should go by loudness. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun frame(pcm: ShortArray, length: Int = pcm.size): Float? {
        val chance = turn.feed(pcm, length)
        judging?.let { job ->
            if (job.isCompleted) {
                turn.judged(runCatching { job.getCompleted() }.getOrNull())
                judging = null
            }
        }
        if (judging == null) turn.judgeDue()?.let { audio -> judging = scope.async(context) { turn.judgeNow(audio) } }
        return chance
    }

    fun close() {
        judging?.cancel()
        judging = null
    }
}
