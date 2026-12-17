package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.chat.SessionUsage
import dev.hermeskotlin.core.chat.TurnUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VoiceCallNoticeTest {

    private val inOut = { i: String, o: String -> "$i in · $o out" }
    private val speed = { n: Int -> "$n tok/s" }

    @Test
    fun aTurnSaysWhatItSpentAndHowFast() {
        assertEquals("2.4k in · 1.1k out · 96 tok/s", voiceCallDetail(TurnUsage(2_400, 1_100, 0, 1), 96, inOut, speed))
        assertEquals("950 in · 12 out", voiceCallDetail(TurnUsage(950, 12, 0, 1), null, inOut, speed))
    }

    @Test
    fun aTurnThatSpentNothingSaysNothing() {
        assertNull(voiceCallDetail(null, 10, inOut, speed))
        assertNull(voiceCallDetail(TurnUsage(0, 0, 0, 0), 10, inOut, speed))
    }

    @Test
    fun thePaceNeedsAMomentAndSomethingWritten() {
        assertNull(tokensPerSecond(100, 0.5))
        assertNull(tokensPerSecond(0, 10.0))
        assertEquals(50, tokensPerSecond(100, 2.0))
    }

    @Test
    fun theContextIsAsFullAsTheGatewaySays() {
        assertEquals(36, voiceCallContextPercent(SessionUsage(contextPercent = 36)))
        assertNull(voiceCallContextPercent(SessionUsage()))
        assertNull(voiceCallContextPercent(null))
    }

    @Test
    fun theSecondLineJoinsWhatsKnown() {
        assertEquals("2k in · 1k out · 36% context", voiceCallSubText(VoiceCallNotice("Thinking…", detail = "2k in · 1k out", context = "36% context")))
        assertEquals("36% context", voiceCallSubText(VoiceCallNotice("Listening…", context = "36% context")))
        assertNull(voiceCallSubText(VoiceCallNotice("Listening…")))
    }
}
