package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceInputModeTest {

    @Test
    fun pushToTalkRecordsFromThePressThatStartedItUntilSendWithNoPauseEndingIt() = runTest {
        val mic = HeldMicrophone()
        val voice = VoiceController(audio("Stop."), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.PushToTalk)

        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        val recording = voice.chat.first { it.talking }
        assertEquals(TalkButton.Send, talkButton(recording))
        assertEquals(Long.MAX_VALUE, mic.activities.single().silenceMs)
        assertEquals(0L, mic.activities.single().idleMs)

        // Send now, the panel's button, sends in push to talk.
        voice.sendNow()

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(1, mic.finishes)
    }

    @Test
    fun afterARequestItWaitsForAPressWithTheMicrophoneShut() = runTest {
        val mic = HeldMicrophone()
        // Nothing comes of the first request, so the chat goes back to waiting for the next.
        val voice = VoiceController(audio(""), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.PushToTalk)

        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.talk()

        val waiting = voice.chat.first { it.waitingToTalk }
        assertEquals(TalkButton.Talk, talkButton(waiting))
        assertFalse(canMuteVoice(waiting))
        assertEquals(1, mic.recordings)

        voice.talk()
        assertEquals(2, mic.started.receive())
        assertFalse(voice.chat.first { it.talking }.waitingToTalk)
        voice.stopChat()
    }

    @Test
    fun aPressFromBeforeTheWaitIsntForIt() = runTest {
        val mic = HeldMicrophone()
        val voice = VoiceController(audio(""), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk)

        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        // Send, then a second press while it's being written down.
        voice.talk()
        voice.talk()

        voice.chat.first { it.waitingToTalk }
        assertEquals(1, mic.recordings)
        voice.stopChat()
    }

    @Test
    fun inTalkEndDropsTheRequestBeingRecordedAndEndAtReadyClosesTheChat() = runTest {
        val mic = HeldMicrophone()
        val voice = VoiceController(audio("deploy the site"), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk)

        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }

        voice.end()
        val ready = voice.chat.first { it.waitingToTalk }
        assertEquals(VoicePhase.Listening, ready.phase)
        assertEquals(0, mic.finishes)

        voice.end()
        assertNull(voice.chat.first { it.phase == VoicePhase.Off }.error)
    }

    @Test
    fun hereTheChatIsHandsFreeAsBefore() = runTest {
        val mic = ScriptedMicrophone(true)
        val voice = VoiceController(audio("Stop."), mic, LoggingPlayer(), backgroundScope, backgroundScope)

        voice.startChat(offlineSession(), gateway, null)
        voice.chat.first { it.phase == VoicePhase.Off }

        assertTrue(mic.activities.single().silenceMs < Long.MAX_VALUE)
    }

    @Test
    fun theButtonForEachMoment() {
        val ptt = VoiceChatState(VoicePhase.Listening, inputMode = VoiceInputMode.PushToTalk)
        val talk = ptt.copy(inputMode = VoiceInputMode.Talk)
        assertEquals(TalkButton.Talk, talkButton(ptt.copy(waitingToTalk = true)))
        assertEquals(TalkButton.Send, talkButton(ptt.copy(talking = true)))
        // Push to talk cuts in over Hermes; Talk leaves the reply alone.
        assertEquals(TalkButton.Talk, talkButton(ptt.copy(phase = VoicePhase.Speaking)))
        assertEquals(TalkButton.Talk, talkButton(ptt.copy(phase = VoicePhase.Thinking)))
        assertNull(talkButton(talk.copy(phase = VoicePhase.Speaking)))
        assertNull(talkButton(talk.copy(phase = VoicePhase.Transcribing)))
        // Hands-free and live calls have Mute instead.
        assertNull(talkButton(VoiceChatState(VoicePhase.Listening)))
        assertNull(talkButton(ptt.copy(live = true, waitingToTalk = true)))
        assertTrue(canMuteVoice(VoiceChatState(VoicePhase.Listening)))
        assertTrue(canMuteVoice(ptt.copy(live = true)))
        assertFalse(canMuteVoice(VoiceChatState(VoicePhase.Connecting)))
    }

    @Test
    fun aCallThatRingsIsHandsFreeAndKeepsTheProfilesVoice() {
        val settings = AppSettings(voiceInputMode = VoiceInputMode.Talk, voiceLiveCalls = false)
        assertEquals(VoiceInputMode.Talk, voiceOptionsOf(settings).inputMode)
        assertFalse(voiceOptionsOf(settings).liveCalls)
        assertEquals(VoiceInputMode.Automatic, voiceOptionsOf(settings, phone = false).inputMode)
        assertTrue(voiceOptionsOf(settings, phone = false).liveCalls)
    }
}
