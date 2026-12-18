package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.designsystem.components.MoonOrbState
import dev.hermeskotlin.ui.assistant.AssistantCardState
import dev.hermeskotlin.ui.assistant.AssistantPhase
import dev.hermeskotlin.ui.assistant.assistantMoonState
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Luna's voice screens: what the moon does in each moment, and the voice screen's Hands-free / Push to talk / Talk choice. */
class LunaVoiceKitTest {

    @Test
    fun theMoonIsFullAndRipplesListensGlowsOrTurnsItsArc() {
        assertEquals(MoonOrbState.Listening(lunaVoiceLevel(0.1f)), lunaVoiceOrbState(VoiceChatState(VoicePhase.Listening, level = 0.1f), 0.5f))
        assertEquals(MoonOrbState.Speaking(0.7f), lunaVoiceOrbState(VoiceChatState(VoicePhase.Speaking), 0.7f))
        for (phase in listOf(VoicePhase.Connecting, VoicePhase.Transcribing, VoicePhase.Thinking)) {
            assertEquals(MoonOrbState.Thinking, lunaVoiceOrbState(VoiceChatState(phase), 0f))
        }
        // Muted, or waiting for a press, it rests full; off, too.
        assertEquals(MoonOrbState.Full, lunaVoiceOrbState(VoiceChatState(VoicePhase.Listening, muted = true, level = 0.8f), 0f))
        assertEquals(MoonOrbState.Full, lunaVoiceOrbState(VoiceChatState(VoicePhase.Listening, waitingToTalk = true), 0f))
        assertEquals(MoonOrbState.Full, lunaVoiceOrbState(VoiceChatState(VoicePhase.Off), 0f))
    }

    @Test
    fun aQuietMicStillMovesTheRingsAndALoudOneTopsOut() {
        assertEquals(0f, lunaVoiceLevel(0f))
        assertTrue(lunaVoiceLevel(0.05f) > 0.4f)
        assertEquals(1f, lunaVoiceLevel(0.5f))
        assertEquals(1f, lunaVoiceLevel(3f))
    }

    @Test
    fun theAssistantsMoonFollowsTheMicrophoneTheAnswerAndTheWork() {
        val ready = AssistantCardState(AssistantPhase.Ready, connected = true)
        assertEquals(MoonOrbState.Idle, assistantMoonState(ready))
        assertIs<MoonOrbState.Listening>(assistantMoonState(ready.copy(dictation = DictationState(recording = true, level = 0.2f))))
        assertEquals(MoonOrbState.Thinking, assistantMoonState(ready.copy(chat = ChatState(running = true))))
        assertIs<MoonOrbState.Speaking>(assistantMoonState(ready.copy(speaking = true)))
        assertEquals(MoonOrbState.Thinking, assistantMoonState(AssistantCardState(AssistantPhase.Loading)))
    }

    @Test
    fun switchingToHandsFreeWhileWaitingForAPressListensAtOnceWithPausesEndingIt() = runTest {
        val mic = HeldMicrophone()
        // Nothing comes of the first request, so the chat goes back to waiting for the next press.
        val voice = VoiceController(audio(""), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.PushToTalk)

        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.talk()
        voice.chat.first { it.waitingToTalk }

        voice.switchInputMode(VoiceInputMode.Automatic)

        assertEquals(2, mic.started.receive())
        val listening = voice.chat.first { it.phase == VoicePhase.Listening && !it.waitingToTalk }
        assertEquals(VoiceInputMode.Automatic, listening.inputMode)
        assertTrue(!listening.talking, "a hands-free listen isn't a press-held recording")
        assertTrue(mic.activities[1].silenceMs < Long.MAX_VALUE, "a pause ends a hands-free listen")
        voice.stopChat()
    }

    @Test
    fun switchingMidRecordingToHandsFreeSendsWhatWasSaid() = runTest {
        val mic = HeldMicrophone()
        val voice = VoiceController(audio("Stop."), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk)

        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }

        voice.switchInputMode(VoiceInputMode.Automatic)

        voice.chat.first { it.phase == VoicePhase.Off }
        assertEquals(1, mic.finishes)
    }

    @Test
    fun theSameModeOrAChatNotRunningChangesNothing() = runTest {
        val voice = VoiceController(audio(""), HeldMicrophone(), LoggingPlayer(), backgroundScope, backgroundScope)
        voice.switchInputMode(VoiceInputMode.Talk)
        assertEquals(VoiceInputMode.Automatic, voice.chat.value.inputMode)
    }
}
