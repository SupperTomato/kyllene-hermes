package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceInputModeSwitchTest {
    private val pressedModes = listOf(VoiceInputMode.PushToTalk, VoiceInputMode.Talk)

    @Test
    fun switchingWhileMutedKeepsUnmuteAvailable() = runTest {
        for (mode in pressedModes) {
            val mic = HeldMicrophone()
            val voice = startHandsFree(mic)
            voice.toggleMute()
            testScheduler.runCurrent()

            voice.switchInputMode(mode)
            voice.talk()
            testScheduler.runCurrent()

            val state = voice.chat.value
            assertEquals(mode, state.inputMode)
            assertTrue(state.muted)
            assertEquals(1, mic.recordings, "$mode opened the microphone while muted")
            assertTrue(canMuteVoice(state), "$mode must offer Unmute when the call is already muted")
            assertNull(talkButton(state), "$mode must ask for Unmute before offering Talk")
            voice.stopChat()
        }
    }

    @Test
    fun switchingDuringTheMuteWaitRequiresAPressAfterUnmute() = runTest {
        for (mode in pressedModes) {
            val mic = HeldMicrophone()
            val voice = startHandsFree(mic)
            voice.toggleMute()
            testScheduler.runCurrent()
            voice.switchInputMode(mode)
            voice.talk()
            testScheduler.runCurrent()
            assertEquals(1, mic.recordings)

            voice.toggleMute()
            testScheduler.runCurrent()

            assertEquals(1, mic.recordings, "$mode opened the microphone on Unmute without a press")
            assertTrue(voice.chat.value.waitingToTalk)

            // Returning to a pressed mode before the waiter resumes must leave it waiting for a real press.
            voice.switchInputMode(VoiceInputMode.Automatic)
            voice.switchInputMode(mode)
            testScheduler.runCurrent()
            assertEquals(1, mic.recordings, "$mode counted a Hands-free wake-up as a press")

            voice.talk()
            assertEquals(2, mic.started.receive())
            assertEquals(TALK_MAX_MS, mic.activities.last().maxMs)
            voice.stopChat()
        }
    }

    @Test
    fun theFirstPressedTurnAfterHandsFreeWaitsForARealPress() = runTest {
        for (mode in pressedModes) {
            val mic = HeldMicrophone()
            val voice = startHandsFree(mic)
            voice.switchInputMode(mode)
            mic.finish() // The hands-free recording reached its normal endpoint.

            // The mock transcription returns on its own dispatcher. Wait for either observable outcome.
            merge(
                voice.chat.filter { it.waitingToTalk }.map { Unit },
                mic.started.receiveAsFlow().map { Unit },
            ).first()

            assertEquals(1, mic.recordings, "$mode used the press that started a hands-free call")
            assertTrue(voice.chat.value.waitingToTalk)
            voice.talk()
            assertEquals(2, mic.started.receive())
            assertEquals(TALK_MAX_MS, mic.activities.last().maxMs)
            voice.stopChat()
        }
    }

    private suspend fun TestScope.startHandsFree(mic: HeldMicrophone): VoiceController {
        val voice = VoiceController(VoiceAudioFixtures.audio(""), mic, LoggingPlayer(), backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Automatic)
        voice.startChat(offlineSession(), VoiceAudioFixtures.gateway, null)
        assertEquals(1, mic.started.receive())
        return voice
    }
}
