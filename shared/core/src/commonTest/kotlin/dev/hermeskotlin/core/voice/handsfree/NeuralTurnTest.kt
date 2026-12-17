package dev.hermeskotlin.core.voice.handsfree

import dev.hermeskotlin.core.voice.EndOfSpeech
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NeuralTurnTest {
    /** A detector that says what [speaking] says, frame by frame. */
    private class Scripted(var speaking: Boolean = false) : NeuralSpeechDetector {
        var frames = 0
        override fun speech(frame: FloatArray): Float {
            frames++
            return if (speaking) 0.9f else 0.05f
        }
    }

    private val frameMs = NeuralTurn.FRAME_MS

    /** Feeds [ms] of samples (with a tone, so the judge's audio can be told from silence). */
    private fun NeuralTurn.run(ms: Long) {
        val samples = (ms * NeuralTurn.SAMPLE_RATE / 1000).toInt()
        feed(ShortArray(samples) { 1000 }, samples)
    }

    @Test
    fun speechStartsATurnOnlyAfterItHolds() {
        val detector = Scripted(speaking = true)
        val turn = NeuralTurn(detector)
        turn.run(frameMs * 3)
        assertFalse(turn.started)
        turn.run(frameMs * 4)
        assertTrue(turn.started)
        assertEquals(0.9f, turn.speech)
    }

    @Test
    fun theJudgeIsAskedAtSetPointsIntoAPauseAfterEnoughSpeech() {
        val detector = Scripted(speaking = true)
        val turn = NeuralTurn(detector, judge = { 0.9f }, judgeAtMs = listOf(300, 700), judgeFromMs = 600)
        turn.run(800)
        detector.speaking = false
        turn.run(200)
        assertNull(turn.judgeDue(), "not yet 300 ms into the pause")
        turn.run(150)
        val audio = assertNotNull(turn.judgeDue())
        assertEquals(NeuralTurnFeatures.SAMPLES, audio.size)
        // Asked once per point: nothing more until it's answered, and the next point.
        assertNull(turn.judgeDue())
        turn.judged(turn.judgeNow(audio))
        assertNull(turn.judgeDue())
        turn.run(400)
        assertNotNull(turn.judgeDue())
    }

    @Test
    fun aFinishedSentenceShortensThePauseAndACutOffOneLengthensIt() {
        val detector = Scripted(speaking = true)
        var chance = 0.95f
        val turn = NeuralTurn(detector, judge = { chance }, judgeAtMs = listOf(300), judgeFromMs = 600)
        turn.run(800)
        detector.speaking = false
        turn.run(350)
        turn.judged(turn.judgeNow(turn.judgeDue()!!))
        assertEquals(NeuralTurn.FINISHED_MIN_MS, turn.holdMs(1_000))
        assertEquals(416L, turn.holdMs(1_250))
        assertEquals(2_000L, turn.holdMs(6_000), "a patient pause keeps a third of itself")
        // They go on: the verdict was for that pause only.
        detector.speaking = true
        turn.run(300)
        assertEquals(1_250L, turn.holdMs(1_250))
        chance = 0.05f
        detector.speaking = false
        turn.run(350)
        turn.judged(turn.judgeNow(turn.judgeDue()!!))
        assertEquals(2_250L, turn.holdMs(1_250))
    }

    @Test
    fun aVerdictThatComesBackAfterTheyWentOnIsIgnored() {
        val detector = Scripted(speaking = true)
        val turn = NeuralTurn(detector, judge = { 0.95f }, judgeAtMs = listOf(300), judgeFromMs = 600)
        turn.run(800)
        detector.speaking = false
        turn.run(350)
        val audio = turn.judgeDue()!!
        detector.speaking = true
        turn.run(200)
        detector.speaking = false
        turn.run(100)
        turn.judged(turn.judgeNow(audio))
        assertEquals(1_250L, turn.holdMs(1_250))
    }

    @Test
    fun aFailingJudgeLeavesItToThePause() {
        val detector = Scripted(speaking = true)
        val turn = NeuralTurn(detector, judge = { error("broken") }, judgeAtMs = listOf(300), judgeFromMs = 600)
        turn.run(800)
        detector.speaking = false
        turn.run(350)
        turn.judged(turn.judgeNow(turn.judgeDue()!!))
        assertEquals(1_250L, turn.holdMs(1_250))
    }

    @Test
    fun aFailingDetectorGivesNoOpinionSoLoudnessDecides() {
        val turn = NeuralTurn({ error("no model") })
        val chance = turn.feed(ShortArray(NeuralTurn.FRAME * 2))
        assertNull(chance)
        assertTrue(turn.broken)
    }

    @Test
    fun whatCameBeforeTheTurnIsSilencedForTheJudge() {
        val detector = Scripted(speaking = false)
        val turn = NeuralTurn(detector, judge = { 0.5f }, judgeAtMs = listOf(300), judgeFromMs = 600)
        turn.run(2_000)
        detector.speaking = true
        turn.run(1_000)
        detector.speaking = false
        turn.run(400)
        val audio = turn.judgeDue()!!
        val firstHeard = audio.indexOfFirst { it != 0f }
        // About 1.4 s of turn (and 200 ms before it) at the end of eight seconds.
        val turnSamples = NeuralTurnFeatures.SAMPLES - firstHeard
        assertTrue(turnSamples in 20_000..30_000, "turn samples: $turnSamples")
    }

    @Test
    fun endOfSpeechGoesByTheNeuralChanceAndItsHold() {
        val detector = Scripted(speaking = true)
        val turn = NeuralTurn(detector, judge = { 0.95f }, judgeAtMs = listOf(300), judgeFromMs = 600)
        val end = EndOfSpeech(VoiceActivity(silenceMs = 1_250, neural = turn))
        var now = 0L
        fun frame(speech: Float, loud: Float): Boolean {
            now += 20
            return end.onFrame(VoiceFrame(level = loud, speech = speech), now)
        }
        // A loud room the level alone would call speech: the neural chance says nobody talks.
        repeat(50) { assertFalse(frame(0.05f, 0.5f)) }
        assertFalse(end.heardSpeech)
        repeat(40) { assertFalse(frame(0.9f, 0.1f)) }
        assertTrue(end.heardSpeech)
        turn.run(800)
        detector.speaking = false
        turn.run(350)
        turn.judged(turn.judgeNow(turn.judgeDue()!!))
        // Quiet by the neural chance (however loud the room): ends at the shortened hold, not 1.25 s.
        var ended = 0
        while (!frame(0.05f, 0.5f)) ended += 20
        assertTrue(ended in 380..440, "ended after $ended ms")
    }

    @Test
    fun aRunJudgesOffTheRecorderThreadAndHandsTheVerdictBack() = runTest {
        val detector = Scripted(speaking = true)
        val turn = NeuralTurn(detector, judge = { 0.95f }, judgeAtMs = listOf(300), judgeFromMs = 600)
        val run = NeuralTurnRun(turn, this, Dispatchers.Unconfined)
        val frame = ShortArray(320) { 800 }
        repeat(45) { run.frame(frame) }
        detector.speaking = false
        repeat(20) { run.frame(frame) }
        // Asked (and answered at once on Unconfined); picked up with the next frame.
        run.frame(frame)
        assertEquals(416L, turn.holdMs(1_250))
        run.close()
    }

    @Test
    fun smartTurnFeaturesHaveWhispersShape() {
        val audio = FloatArray(NeuralTurnFeatures.SAMPLES) { i -> if (i > 100_000) kotlin.math.sin(i / 10.0).toFloat() * 0.3f else 0f }
        val features = NeuralTurnFeatures.of(audio)
        assertEquals(NeuralTurnFeatures.BANDS * NeuralTurnFeatures.FRAMES, features.size)
        assertTrue(features.all { it.isFinite() })
        // Whisper's scaling keeps everything within a few units of zero.
        assertTrue(features.all { it in -2f..3f })
        // The tone's band is louder at the end (where it is) than at the start (silence).
        val band = 6
        val start = features[band * NeuralTurnFeatures.FRAMES + 10]
        val end = features[band * NeuralTurnFeatures.FRAMES + NeuralTurnFeatures.FRAMES - 10]
        assertTrue(end > start, "start $start, end $end")
    }

    @Test
    fun lastSecondsPadsShortAudioWithSilenceBefore() {
        val short = FloatArray(16_000) { 1f }
        val out = NeuralTurnFeatures.lastSeconds(short)
        assertEquals(0f, out[0])
        assertEquals(1f, out[NeuralTurnFeatures.SAMPLES - 1])
        assertEquals(NeuralTurnFeatures.SAMPLES - 16_000, out.indexOfFirst { it == 1f })
    }
}
