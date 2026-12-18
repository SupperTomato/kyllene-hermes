package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.core.voice.*
import dev.hermeskotlin.core.wear.WatchOutputState
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A phone Talk reply read on the watch with Read replies where your earphones are on (talkwatch4, upstream PR #660). */
class TalkWatchReplyTest {
    private class Player(var earphones: Boolean) : SpeechPlayer, VoiceHeadsetAudio {
        override suspend fun play(audio: SpokenAudio) = Unit
        override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
            for (chunk in chunks) Unit
        }
        override fun chainedChatAudio(talkOver: Boolean, callAudio: Boolean, onOutputLost: () -> Unit): () -> Unit = {}
        override fun earphonesConnected(): Boolean = earphones
    }

    private val talk = VoiceChatState(inputMode = VoiceInputMode.Talk)

    @AfterTest
    fun reset() = SpokenReplyDevices.reset()

    private fun watch(earphones: Boolean, canPlay: Boolean = true, takes: Boolean = true, read: MutableList<String> = mutableListOf()): MutableList<String> {
        SpokenReplyDevices.watchOutput = { WatchOutputState(earphones, canPlay) }
        SpokenReplyDevices.watchEarphonesReader = { _, text -> read += text; takes }
        return read
    }

    @Test
    fun offByDefaultTheWatchNeverTakesATalkReply() {
        watch(earphones = true)
        assertFalse(TalkWatchReply.picked(talk, Player(earphones = false)))
    }

    @Test
    fun onItGoesToTheWatchOnlyWhenTheWatchAloneHasEarphonesInTalk() {
        SpokenReplyDevices.byEarphones = true
        watch(earphones = true)
        assertTrue(TalkWatchReply.picked(talk, Player(earphones = false)))
        // Earphones on both, or the phone alone: the phone keeps it.
        assertFalse(TalkWatchReply.picked(talk, Player(earphones = true)))
        watch(earphones = false)
        assertFalse(TalkWatchReply.picked(talk, Player(earphones = false)))
        // Nothing to play through there, an older watch that said nothing, or not Talk.
        watch(earphones = true, canPlay = false)
        assertFalse(TalkWatchReply.picked(talk, Player(earphones = false)))
        SpokenReplyDevices.watchOutput = null
        assertFalse(TalkWatchReply.picked(talk, Player(earphones = false)))
        watch(earphones = true)
        assertFalse(TalkWatchReply.picked(VoiceChatState(), Player(earphones = false)))
    }

    @Test
    fun takenByTheWatchItIsNotReadOnThePhoneAndNotTakenItNeverGoesToTheSpeaker() = runTest {
        SpokenReplyDevices.byEarphones = true
        val read = watch(earphones = true)
        val onPhone = mutableListOf<String>()
        val player = Player(earphones = false)
        val session = offlineSession()
        TalkWatchReply.read(true, talk, player, session, "It is green.") { onPhone += "phone" }
        assertEquals(listOf("It is green."), read)
        assertTrue(onPhone.isEmpty())

        // The watch said no (busy, earphones gone there): with no earphones on the phone, nothing is read aloud.
        watch(earphones = true, takes = false)
        TalkWatchReply.read(true, talk, player, session, "Again.") { onPhone += "phone" }
        assertTrue(onPhone.isEmpty())
        // With earphones on the phone by then, the phone reads it through them.
        player.earphones = true
        TalkWatchReply.read(true, talk, player, session, "Again.") { onPhone += "phone" }
        assertEquals(listOf("phone"), onPhone)

        // Not picked at the start: the phone reads it as always.
        TalkWatchReply.read(false, talk, Player(earphones = false), session, "Plain.") { onPhone += "plain" }
        assertEquals(listOf("phone", "plain"), onPhone)
    }
}
