package dev.hermeskotlin.wear

import dev.hermeskotlin.wearlink.ReplyPhase
import dev.hermeskotlin.wearlink.ReplyUpdate
import dev.hermeskotlin.wearlink.Wear3PttPhase
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Wear3HapticsTest {

    private fun turn(id: String, phase: ReplyPhase) = WatchTurn(id, "hello", ReplyUpdate(id, phase))

    @Test
    fun eachTurnEventHasItsOwnBuzz() {
        val sending = turn("a", ReplyPhase.Sending)
        assertEquals(WatchSignal.Sent, wear3TurnSignal(null, sending))
        assertNull(wear3TurnSignal(sending, turn("a", ReplyPhase.Sending)))
        assertNull(wear3TurnSignal(sending, turn("a", ReplyPhase.Working)))
        assertEquals(WatchSignal.Question, wear3TurnSignal(turn("a", ReplyPhase.Working), turn("a", ReplyPhase.WaitingOnPhone)))
        assertEquals(WatchSignal.Answered, wear3TurnSignal(turn("a", ReplyPhase.Working), turn("a", ReplyPhase.Done)))
        assertEquals(WatchSignal.Failed, wear3TurnSignal(turn("a", ReplyPhase.Working), turn("a", ReplyPhase.Failed)))
        // A new ask takes over: sent again, whatever the last one did.
        assertEquals(WatchSignal.Sent, wear3TurnSignal(turn("a", ReplyPhase.Done), turn("b", ReplyPhase.Transcribing)))
        assertNull(wear3TurnSignal(turn("a", ReplyPhase.Done), null))
    }

    @Test
    fun theCallBuzzesWhenItGoesLiveAndWhenItFails() {
        val connecting = WatchCallState("c", CallStage.Connecting)
        assertEquals(WatchSignal.MicOpen, wear3CallSignal(connecting, connecting.copy(stage = CallStage.Live)))
        assertNull(wear3CallSignal(connecting.copy(stage = CallStage.Live), connecting.copy(stage = CallStage.Live)))
        assertEquals(WatchSignal.Failed, wear3CallSignal(connecting, connecting.copy(stage = CallStage.Ended, error = "Dropped")))
        assertNull(wear3CallSignal(connecting, connecting.copy(stage = CallStage.Ended)))
    }

    @Test
    fun aPhoneThatDropsAwayMidTurnIsUrgent() {
        assertEquals(WatchSignal.Urgent, wear3PhoneSignal(PhoneState.Ready, PhoneState.NotConnected, turnRunning = true))
        assertNull(wear3PhoneSignal(PhoneState.Ready, PhoneState.NotConnected, turnRunning = false))
        assertNull(wear3PhoneSignal(PhoneState.Reconnecting, PhoneState.Ready, turnRunning = true))
    }

    @Test
    fun theRemoteAnswersAreFelt() {
        assertEquals(WatchSignal.MicOpen, wear3PttSignal(Wear3PttPhase.Recording))
        assertEquals(WatchSignal.Sent, wear3PttSignal(Wear3PttPhase.Sending))
        assertEquals(WatchSignal.Failed, wear3PttSignal(Wear3PttPhase.NoVoiceChat))
        assertNull(wear3PttSignal(Wear3PttPhase.Idle))
    }

    @Test
    fun subtleIsAThirdAndOffStepsAreSilent() {
        assertArrayEquals(intArrayOf(0, SUBTLE_AMPLITUDE, 0, SUBTLE_AMPLITUDE), wear3Amplitudes(WatchSignal.Sent, strong = false))
        assertArrayEquals(intArrayOf(0, 255), wear3Amplitudes(WatchSignal.Failed, strong = true))
        // Every pattern starts silent and alternates.
        for (signal in WatchSignal.entries) assertEquals(0L, signal.timings.first())
    }
}
