package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.wearlink.Wear3PttPhase
import kotlin.test.Test
import kotlin.test.assertEquals

class Wear3PttRemoteTest {

    private fun decide(chat: VoiceChatState?, down: Boolean, canStart: Boolean = false) = wear3PttDecision(chat, down, canStart)

    @Test
    fun noVoiceChatOpensOneOnlyWithKylleneInFront() {
        assertEquals(Wear3PttAction.OpenVoiceChat to Wear3PttPhase.Starting, decide(null, down = true, canStart = true))
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.NoVoiceChat, decide(null, down = true, canStart = false))
        val off = VoiceChatState(phase = VoicePhase.Off)
        assertEquals(Wear3PttAction.StartVoice to Wear3PttPhase.Starting, decide(off, down = true, canStart = true))
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.NoVoiceChat, decide(off, down = true, canStart = false))
    }

    @Test
    fun pushToTalkRecordsOnPressAndSendsOnRelease() {
        val ready = VoiceChatState(phase = VoicePhase.Listening, inputMode = VoiceInputMode.PushToTalk, waitingToTalk = true)
        assertEquals(Wear3PttAction.Talk to Wear3PttPhase.Recording, decide(ready, down = true))
        val talking = ready.copy(waitingToTalk = false, talking = true)
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Recording, decide(talking, down = true))
        assertEquals(Wear3PttAction.Talk to Wear3PttPhase.Sending, decide(talking, down = false))
        // Let go before the recording began: nothing to send.
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Idle, decide(ready, down = false))
    }

    @Test
    fun pushToTalkCutsInOverTheReply() {
        val speaking = VoiceChatState(phase = VoicePhase.Speaking, inputMode = VoiceInputMode.PushToTalk)
        assertEquals(Wear3PttAction.Talk to Wear3PttPhase.Recording, decide(speaking, down = true))
        val talkMode = speaking.copy(inputMode = VoiceInputMode.Talk)
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Busy, decide(talkMode, down = true))
    }

    @Test
    fun handsFreeListensAndSendsWhatItHeard() {
        val listening = VoiceChatState(phase = VoicePhase.Listening, inputMode = VoiceInputMode.Automatic)
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Recording, decide(listening, down = true))
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Idle, decide(listening, down = false))
        assertEquals(Wear3PttAction.SendNow to Wear3PttPhase.Sending, decide(listening.copy(hearing = true), down = false))
        val speaking = listening.copy(phase = VoicePhase.Speaking)
        assertEquals(Wear3PttAction.SkipSpeech to Wear3PttPhase.Recording, decide(speaking, down = true))
    }

    @Test
    fun aLiveCallIsLeftAlone() {
        val live = VoiceChatState(phase = VoicePhase.Listening, live = true)
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Busy, decide(live, down = true, canStart = true))
        assertEquals(Wear3PttAction.Nothing to Wear3PttPhase.Busy, decide(live, down = false))
    }
}
