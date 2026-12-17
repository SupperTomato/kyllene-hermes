package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceCuesControllerTest {

    @Test
    fun theChatSoundsAsItListensAndOnceItHasWhatWasSaid() = runTest {
        val player = LoggingPlayer()
        val voice = VoiceController(audio("Stop."), ScriptedMicrophone(true), player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(cues = true)

        voice.startChat(offlineSession(), gateway, null)
        voice.chat.first { it.phase == VoicePhase.Off }

        assertEquals(listOf("YourTurn", "GotIt"), player.log.all)
    }

    @Test
    fun aListenAfterOneThatHeardNobodyOpensWithoutItsSound() = runTest {
        val player = LoggingPlayer()
        val mic = ScriptedMicrophone(false, false)
        val voice = VoiceController(audio("unused"), mic, player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(cues = true)

        voice.startChat(offlineSession(), gateway, null)
        mic.waiting.await()

        // Three listens (the third waits for good): only the first sounded.
        assertEquals(listOf("YourTurn"), player.log.all)
        voice.stopChat()
    }

    @Test
    fun offTheChatMakesNoSound() = runTest {
        val player = LoggingPlayer()
        val voice = VoiceController(audio("Stop."), ScriptedMicrophone(true), player, backgroundScope, backgroundScope)

        voice.startChat(offlineSession(), gateway, null)
        voice.chat.first { it.phase == VoicePhase.Off }

        assertEquals(emptyList(), player.log.all)
    }
}
