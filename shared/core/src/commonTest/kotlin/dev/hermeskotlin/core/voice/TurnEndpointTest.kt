package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals

/** When the words so far say the turn is over (Hermes Desktop's voice-endpointing.ts, and its cases). */
class TurnEndpointTest {

    @Test
    fun aFinishedSentenceIsComplete() {
        assertEquals(UtteranceShape.Complete, utteranceShape("What's the weather tomorrow?"))
        assertEquals(UtteranceShape.Complete, utteranceShape("Book a table for two."))
        // A question or a command reads as whole without its punctuation too.
        assertEquals(UtteranceShape.Complete, utteranceShape("what time is it in Tokyo"))
        assertEquals(UtteranceShape.Complete, utteranceShape("turn off the lights"))
    }

    @Test
    fun aTurnThatTrailsOffIsNot() {
        assertEquals(UtteranceShape.Incomplete, utteranceShape("I want to book a table and"))
        assertEquals(UtteranceShape.Incomplete, utteranceShape("the thing is, um"))
        assertEquals(UtteranceShape.Incomplete, utteranceShape("Let me think,"))
        assertEquals(UtteranceShape.Incomplete, utteranceShape("check the logs for the"))
        // Nothing yet, and a bare stop phrase: "Stop. Actually…" mustn't end at the full stop.
        assertEquals(UtteranceShape.Incomplete, utteranceShape(""))
        assertEquals(UtteranceShape.Incomplete, utteranceShape("Stop."))
        // Plain words with no opener and no full stop: could go on.
        assertEquals(UtteranceShape.Incomplete, utteranceShape("my sister said"))
    }

    @Test
    fun chineseIsReadByItsLastCharacters() {
        assertEquals(UtteranceShape.Complete, utteranceShape("明天天气怎么样？"))
        assertEquals(UtteranceShape.Incomplete, utteranceShape("我想订一张桌子，然后"))
        assertEquals(UtteranceShape.Incomplete, utteranceShape("帮我查一下，"))
    }

    @Test
    fun thePauseFollowsTheWordsAroundTheOnePicked() {
        val endpoint = TurnEndpoint()
        // No words yet: the pause picked in Settings.
        assertEquals(2_000, endpoint.holdMs(2_000))
        endpoint.heard("What's on today?")
        assertEquals(1_000, endpoint.holdMs(2_000))
        // Never under Desktop's short pause, nor over the one picked.
        assertEquals(625, endpoint.holdMs(1_250))
        endpoint.heard("What's on today and")
        assertEquals(2_000, endpoint.holdMs(2_000))
        // A short pause picked still waits Desktop's long one after a trailing word.
        assertEquals(1_400, endpoint.holdMs(1_250))
    }

    @Test
    fun aRecordingEndsSoonerAfterAFinishedTurn() {
        fun endsAt(words: String): Long {
            val endpoint = TurnEndpoint().apply { heard(words) }
            val detector = EndOfSpeech(VoiceActivity(silenceMs = 2_000, endpoint = endpoint))
            var t = 0L
            // The room, then a second of speech, then quiet.
            while (t < 400) { t += 20; detector.onFrame(0.005f, t) }
            while (t < 1_400) { t += 20; detector.onFrame(0.3f, t) }
            while (true) {
                t += 20
                if (detector.onFrame(0.005f, t)) return t - 1_400
            }
        }
        val finished = endsAt("Is it going to rain?")
        val trailing = endsAt("Is it going to rain and")
        assertEquals(true, finished in 1_000L..1_100L, "finished after $finished")
        assertEquals(true, trailing in 2_000L..2_100L, "trailing after $trailing")
    }
}
