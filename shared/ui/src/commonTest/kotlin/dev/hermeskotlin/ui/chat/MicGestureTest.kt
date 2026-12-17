package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.ui.chat.MicGesture.Action
import kotlin.test.Test
import kotlin.test.assertEquals

/** The composer mic's gestures: hold to talk, tap and tap, double-tap for a voice chat. */
class MicGestureTest {

    @Test
    fun holdingRecordsUntilLetGo() {
        val mic = MicGesture()
        assertEquals(Action.Start, mic.down(0, recording = false, voiceChat = true))
        assertEquals(Action.Finish, mic.up(1_200))
    }

    @Test
    fun aTapStartsAndTheNextTapFinishes() {
        val mic = MicGesture()
        assertEquals(Action.Start, mic.down(0, recording = false, voiceChat = true))
        assertEquals(Action.None, mic.up(100))
        // Later, while it records: finished on letting go.
        assertEquals(Action.None, mic.down(3_000, recording = true, voiceChat = true))
        assertEquals(Action.Finish, mic.up(3_080))
    }

    @Test
    fun aQuickSecondTapOpensAVoiceChat() {
        val mic = MicGesture()
        assertEquals(Action.Start, mic.down(0, recording = false, voiceChat = true))
        assertEquals(Action.None, mic.up(90))
        assertEquals(Action.VoiceChat, mic.down(300, recording = true, voiceChat = true))
        // Its letting go does nothing more.
        assertEquals(Action.None, mic.up(380))
    }

    @Test
    fun withNoVoiceChatToOpenTheSecondTapFinishes() {
        val mic = MicGesture()
        mic.down(0, recording = false, voiceChat = false)
        mic.up(90)
        assertEquals(Action.None, mic.down(300, recording = true, voiceChat = false))
        assertEquals(Action.Finish, mic.up(380))
    }

    @Test
    fun aDictationThatEndedByItselfStartsAfreshOnTheNextTap() {
        val mic = MicGesture()
        mic.down(0, recording = false, voiceChat = true)
        mic.up(90)
        // The dictation's pause ended it; the next tap is a new one, even straight after.
        mic.reset()
        assertEquals(Action.Start, mic.down(200, recording = false, voiceChat = true))
    }
}
