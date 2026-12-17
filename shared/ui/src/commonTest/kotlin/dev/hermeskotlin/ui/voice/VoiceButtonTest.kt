package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceButtonTest {

    @AfterTest
    fun forget() = VoiceButton.reset()

    @Test
    fun whatAPressDoesInEachMoment() {
        val off = VoiceChatState()
        assertEquals(VoicePress.Start, voicePress(VoiceKey.PlayPause, off, canStart = true))
        // Out of sight a press never starts voice; Read aloud keeps the button while it reads.
        assertEquals(VoicePress.None, voicePress(VoiceKey.PlayPause, off, canStart = false))
        assertEquals(VoicePress.None, voicePress(VoiceKey.PlayPause, off, canStart = true, reading = true))
        assertEquals(VoicePress.None, voicePress(VoiceKey.Next, off, canStart = true))

        val ptt = VoiceChatState(VoicePhase.Speaking, inputMode = VoiceInputMode.PushToTalk)
        assertEquals(VoicePress.Talk, voicePress(VoiceKey.PlayPause, ptt, canStart = false))
        assertEquals(VoicePress.Skip, voicePress(VoiceKey.Next, ptt, canStart = false))
        assertEquals(VoicePress.End, voicePress(VoiceKey.Stop, ptt, canStart = false))

        val handsFree = VoiceChatState(VoicePhase.Listening)
        assertEquals(VoicePress.Send, voicePress(VoiceKey.PlayPause, handsFree.copy(hearing = true), canStart = true))
        assertEquals(VoicePress.Skip, voicePress(VoiceKey.PlayPause, handsFree.copy(phase = VoicePhase.Speaking), canStart = true))
        assertEquals(VoicePress.End, voicePress(VoiceKey.PlayPause, handsFree, canStart = true))
        // A live call: the button hangs up; its voice isn't skipped.
        assertEquals(VoicePress.End, voicePress(VoiceKey.PlayPause, VoiceChatState(VoicePhase.Speaking, live = true), canStart = true))
        assertEquals(VoicePress.None, voicePress(VoiceKey.Next, VoiceChatState(VoicePhase.Speaking, live = true), canStart = true))
    }

    @Test
    fun aPressStartsTheChatOnScreenAndCountsOnceHoweverItsTold() = runTest {
        val voice = VoiceController(audio("unused"), ScriptedMicrophone(), LoggingPlayer(), backgroundScope, backgroundScope)
        var starts = 0
        VoiceButton.bind(this, voice) { starts++ }

        // Down from the activity, the same down from the media session, a repeat and the up: one press.
        assertTrue(VoiceButton.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 10, device = 3))
        assertTrue(VoiceButton.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 10, device = 3, inFront = false))
        assertTrue(VoiceButton.press(VoiceKey.PlayPause, down = true, repeat = 1, downTime = 10, device = 3))
        assertTrue(VoiceButton.press(VoiceKey.PlayPause, down = false, repeat = 0, downTime = 10, device = 3))
        assertEquals(1, starts)

        // The next press is its own; with nothing bound the button goes to music.
        VoiceButton.unbind(this)
        assertFalse(VoiceButton.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 20, device = 3))
    }

    @Test
    fun theEarphonesTalkAndSendInPushToTalk() = runTest {
        val mic = HeldMicrophone()
        val voice = VoiceController(audio("Stop."), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.PushToTalk)
        VoiceButton.bind(this, voice) { voice.startChat(offlineSession(), gateway, null) }

        VoiceButton.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 1, device = 1)
        mic.started.receive()
        voice.chat.first { it.talking }
        VoiceButton.press(VoiceKey.PlayPause, down = true, repeat = 0, downTime = 2, device = 1)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(1, mic.finishes)
    }

    @Test
    fun outOfSightAChatWaitingForAPressEndsUnlessTheButtonIsKept() = runTest {
        val mic = HeldMicrophone()
        val voice = VoiceController(audio(""), mic, LoggingPlayer(), backgroundScope, backgroundScope, keepAlive = HeldUp())
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk)
        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.talk()
        voice.chat.first { it.waitingToTalk }

        voice.onBackground()
        assertEquals(VoicePhase.Off, voice.chat.first { it.phase == VoicePhase.Off }.phase)

        // Kept: it waits on out of sight, and a press there records.
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk, backgroundButton = true)
        voice.onForeground()
        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.talk()
        voice.chat.first { it.waitingToTalk }
        voice.onBackground()
        voice.talk()
        assertEquals(3, mic.started.receive())
        voice.stopChat()
    }

    /** A call service that always holds. */
    private class HeldUp : dev.hermeskotlin.core.voice.VoiceKeepAlive {
        override fun hold(onEnd: () -> Unit, onLost: () -> Unit) = true
        override fun release() = Unit
    }
}
