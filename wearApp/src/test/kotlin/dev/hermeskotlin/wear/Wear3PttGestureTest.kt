package dev.hermeskotlin.wear

import dev.hermeskotlin.wearlink.Wear3PttPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wear3PttGestureTest {

    @Test
    fun holdingTalksAndLettingGoSends() {
        val gesture = Wear3PttGesture(holdMs = 400)
        assertEquals(Wear3PttCommand.Start, gesture.down(1_000))
        assertTrue(gesture.on)
        assertEquals(Wear3PttCommand.Stop, gesture.up(2_000))
        assertFalse(gesture.on)
    }

    @Test
    fun aTapLatchesAndTheNextTapSends() {
        val gesture = Wear3PttGesture(holdMs = 400)
        assertEquals(Wear3PttCommand.Start, gesture.down(1_000))
        assertNull(gesture.up(1_100))
        assertTrue(gesture.on)
        assertEquals(Wear3PttCommand.Stop, gesture.down(5_000))
        // That tap's own release does nothing more.
        assertNull(gesture.up(5_100))
        assertFalse(gesture.on)
    }

    @Test
    fun theWatchForgetsAPressThePhoneEnded() {
        val gesture = Wear3PttGesture(holdMs = 400)
        gesture.down(0)
        gesture.up(10)
        gesture.reset()
        assertFalse(gesture.on)
        assertEquals(Wear3PttCommand.Start, gesture.down(100))
    }

    @Test
    fun eachAnswerHasItsLine() {
        assertEquals(R.string.wear3_ptt_no_answer, wear3PttLine(null, noAnswer = true))
        assertEquals(R.string.wear3_ptt_recording, wear3PttLine(Wear3PttPhase.Recording, noAnswer = false))
        assertEquals(R.string.wear3_ptt_no_voice_chat, wear3PttLine(Wear3PttPhase.NoVoiceChat, noAnswer = false))
        assertNull(wear3PttLine(Wear3PttPhase.Idle, noAnswer = false))
    }
}
