package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceHeadsetAudio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.audio
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.gateway
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Talk waiting at Ready ends when its earphones go, rather than reading the next reply on the speaker (PR #636). */
class TalkEarphonesTest {

    /** A player on earphones the test unplugs. */
    private class Earphones : SpeechPlayer, VoiceHeadsetAudio {
        val watchers = mutableListOf<() -> Unit>()
        override suspend fun play(audio: SpokenAudio) = Unit
        override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
            for (chunk in chunks) Unit
        }

        override fun chainedChatAudio(talkOver: Boolean, callAudio: Boolean, onOutputLost: () -> Unit): () -> Unit = {}
        override fun watchOutput(onLost: () -> Unit): () -> Unit {
            watchers += onLost
            return { watchers -= onLost }
        }

        fun unplug() = watchers.toList().forEach { it() }
    }

    @Test
    fun earphonesGoneAtReadyEndTalkSayingWhy() = runTest {
        val mic = HeldMicrophone()
        val player = Earphones()
        val voice = VoiceController(audio(""), mic, player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk)
        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        // End drops the request: Ready, its audio let go, the earphones watched.
        voice.end()
        voice.chat.first { it.waitingToTalk }
        runCurrent()
        assertEquals(1, player.watchers.size)

        player.unplug()
        val off = voice.chat.first { it.phase == VoicePhase.Off }
        assertTrue(off.error?.contains("earphones", ignoreCase = true) == true, "Says why: ${off.error}")
        // Nothing is left watching.
        assertTrue(player.watchers.isEmpty())
    }

    @Test
    fun aPressAtReadyStopsWatchingAndTalkGoesOn() = runTest {
        val mic = HeldMicrophone()
        val player = Earphones()
        val voice = VoiceController(audio(""), mic, player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.Talk)
        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.end()
        voice.chat.first { it.waitingToTalk }
        runCurrent()
        voice.talk()
        assertEquals(2, mic.started.receive())
        assertTrue(player.watchers.isEmpty())
        assertNull(voice.chat.value.error)
        voice.stopChat()
    }

    @Test
    fun pushToTalkKeepsItsRouteSoItIsntWatchedTwice() = runTest {
        val mic = HeldMicrophone()
        val player = Earphones()
        val voice = VoiceController(audio(""), mic, player, backgroundScope, backgroundScope)
        voice.options = VoiceOptions(inputMode = VoiceInputMode.PushToTalk)
        voice.startChat(offlineSession(), gateway, null)
        mic.started.receive()
        voice.chat.first { it.talking }
        voice.talk()
        voice.chat.first { it.waitingToTalk }
        runCurrent()
        assertTrue(player.watchers.isEmpty())
        voice.stopChat()
    }
}
