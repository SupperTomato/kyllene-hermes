package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.TranscriptEvent
import dev.hermeskotlin.ui.voice.VoiceAudioFixtures.offlineSession
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Read background results aloud, round 4 (upstream PR #643): notes, replies a voice left behind, typed text, devices. */
class LatestSpokenRepliesTest {
    private val asked = ChatMessage.User("u1", "remind me in 15 minutes")
    private val set = ChatMessage.Assistant("a1", "Set.")
    private val start = ChatState(messages = listOf(asked, set))

    @AfterTest
    fun reset() {
        SpokenReplyDevices.reset()
        LaterRepliesInput.typed()
    }

    @Test
    fun aScheduledJobsNoteIsReadOnceAndAFailedOneIsnt() {
        val turns = LaterTurns(start)
        val note = ChatMessage.Event("row-7", TranscriptEvent.Routine("Reminder", "15 minutes have passed.", result = true))
        val failed = ChatMessage.Event("row-8", TranscriptEvent.Routine("Backup", "It broke.", failed = true, result = true))
        // A routine's own start line isn't a result.
        val started = ChatMessage.Event("row-9", TranscriptEvent.Routine("Backup", "Starting."))
        val readings = turns.nextReadings(start.copy(messages = start.messages + note + failed + started))
        assertEquals(listOf(LaterReading("row-7", "15 minutes have passed.")), readings)
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + note + failed + started)))
    }

    @Test
    fun aReplyAskedForInAVoiceChatThatEndedBeforeItCameIsRead() {
        val turns = LaterTurns(start)
        val again = ChatMessage.User("u2", "and the logs?")
        val reply = ChatMessage.Assistant("a2", "The logs are clean.")
        // Asked in the voice chat, which ends while the agent works.
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + again, running = true), voiceOn = true))
        val readings = turns.nextReadings(start.copy(messages = start.messages + again + reply), voiceOn = false)
        assertEquals(listOf("The logs are clean."), readings.map { it.text })
    }

    @Test
    fun aReplyTheVoiceChatReadsIsLeftToIt() {
        val turns = LaterTurns(start)
        val again = ChatMessage.User("u2", "and the logs?")
        val reply = ChatMessage.Assistant("a2", "The logs are clean.")
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + again, running = true), voiceOn = true))
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + again + reply), voiceOn = true))
        // Nor read later, once the voice chat has ended.
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + again + reply), voiceOn = false))
    }

    @Test
    fun anotherDevicesPromptIsStillItsOwn() {
        val turns = LaterTurns(start)
        val elsewhere = ChatMessage.User("u2", "typed on the laptop")
        val reply = ChatMessage.Assistant("a2", "Answered there.")
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + elsewhere, running = true)))
        assertEquals(emptyList(), turns.nextReadings(start.copy(messages = start.messages + elsewhere + reply)))
    }

    @Test
    fun textSentFromAnywhereDisarms() = runTest {
        val chat = offlineSession()
        LaterRepliesInput.spoken(chat)
        assertEquals(chat, LaterRepliesInput.armed.value)
        val before = LaterRepliesInput.typedCount.value
        LaterRepliesInput.typed()
        assertNull(LaterRepliesInput.armed.value)
        assertEquals(before + 1, LaterRepliesInput.typedCount.value)
    }

    @Test
    fun aReplyIsReadOnTheDeviceTheRequestWasSpokenTo() = runTest {
        val chat = offlineSession()
        val onPhone = mutableListOf<String>()
        // No watch side: the phone reads it, even for a request spoken on the watch.
        LaterRepliesInput.spoken(chat, SpokenDevice.Watch)
        assertEquals(SpokenDevice.Phone, SpokenReplyDevices.read(chat, "a2", "Done.") { onPhone += "a2" })
        // A watch that takes it: the phone doesn't read it too.
        val onWatch = mutableListOf<String>()
        SpokenReplyDevices.watchReader = { _, key, _ -> onWatch += key; true }
        assertEquals(SpokenDevice.Watch, SpokenReplyDevices.read(chat, "a3", "Done again.") { onPhone += "a3" })
        // A watch that can't: back to the phone.
        SpokenReplyDevices.watchReader = { _, _, _ -> false }
        assertEquals(SpokenDevice.Phone, SpokenReplyDevices.read(chat, "a4", "And again.") { onPhone += "a4" })
        // Spoken on the phone: the phone, without asking the watch.
        LaterRepliesInput.spoken(chat)
        SpokenReplyDevices.watchReader = { _, _, _ -> error("not asked") }
        assertEquals(SpokenDevice.Phone, SpokenReplyDevices.read(chat, "a5", "Phone.") { onPhone += "a5" })
        assertEquals(listOf("a2", "a4", "a5"), onPhone)
        assertEquals(listOf("a3"), onWatch)
    }
}
