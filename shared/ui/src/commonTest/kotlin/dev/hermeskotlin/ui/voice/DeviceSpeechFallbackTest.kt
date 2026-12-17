package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DeviceSpeechFallbackTest {

    /** A player with a voice of its own, which says what it was given, or fails when [works] is off. */
    private class VoicedPlayer(private val works: Boolean = true) : DeviceSpeech, dev.hermeskotlin.core.voice.SpeechPlayer {
        val clips = SharedLog()
        val spoken = SharedLog()
        override suspend fun play(audio: dev.hermeskotlin.core.voice.SpokenAudio) = clips.add(audio.bytes.decodeToString())
        override suspend fun speakOnDevice(text: String): Boolean {
            spoken.add(text)
            return works
        }
    }

    @Test
    fun whatTheGatewayCantVoiceThePhoneReadsWithItsOwn() = runTest {
        val player = VoicedPlayer()
        val voice = VoiceController(audio("unused", speakFails = true), ScriptedMicrophone(), player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(deviceSpeech = true)

        voice.readAloud("r1", "Built it. All green.", gateway, null)
        val done = voice.reading.first { it.key == null }

        assertNull(done.error)
        assertEquals(listOf("Built it. All green."), player.spoken.all)
        assertEquals(emptyList(), player.clips.all)
    }

    @Test
    fun switchedOffTheReplyFailsAsBefore() = runTest {
        val player = VoicedPlayer()
        val voice = VoiceController(audio("unused", speakFails = true), ScriptedMicrophone(), player, backgroundScope, backgroundScope)

        voice.readAloud("r1", "Built it.", gateway, null)
        val done = voice.reading.first { it.key == null }

        assertNotNull(done.error)
        assertEquals(emptyList(), player.spoken.all)
    }

    @Test
    fun aDeviceVoiceThatFailsTooSaysWhyTheGatewayCouldnt() = runTest {
        val player = VoicedPlayer(works = false)
        val voice = VoiceController(audio("unused", speakFails = true), ScriptedMicrophone(), player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(deviceSpeech = true)

        voice.readAloud("r1", "Built it.", gateway, null)
        val done = voice.reading.first { it.key == null }

        assertNotNull(done.error)
        assertEquals(listOf("Built it."), player.spoken.all)
    }

    @Test
    fun aGatewayThatVoicesItIsStillTheVoice() = runTest {
        val player = VoicedPlayer()
        val voice = VoiceController(audio("unused"), ScriptedMicrophone(), player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(deviceSpeech = true)

        voice.readAloud("r1", "Built it.", gateway, null)
        voice.reading.first { it.key == null }

        assertEquals(listOf("Built it."), player.clips.all)
        assertEquals(emptyList(), player.spoken.all)
    }
}
