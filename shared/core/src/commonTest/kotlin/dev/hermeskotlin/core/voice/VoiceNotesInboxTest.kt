package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceNotesInboxTest {
    private val files = mutableMapOf<String, InMemoryBlobFile>()
    private val kv = InMemoryKeyValueStore()
    private var clock = 1_000L

    private fun inbox() = VoiceNotesInbox({ id -> files.getOrPut(id) { InMemoryBlobFile() } }, kv, now = { clock++ })

    @Test
    fun notesAreKeptNewestFirstAndComeBackAfterARestart() = runTest {
        val inbox = inbox()
        inbox.load()
        assertNull(inbox.addText("   "))
        val typed = inbox.addText("  Ask about the invoice ")!!
        val spoken = inbox.addRecording(byteArrayOf(1, 2, 3), "audio/wav", millis = 1_500)
        assertEquals(listOf(spoken.id, typed.id), inbox.notes.value.map { it.id })
        assertEquals("Ask about the invoice", typed.text)
        assertTrue(spoken.pending)
        assertContentEquals(byteArrayOf(1, 2, 3), inbox.audio(spoken.id))

        inbox.setText(spoken.id, "and the delivery date", transcribed = true)
        val again = inbox()
        again.load()
        val reread = again.notes.value
        assertEquals(2, reread.size)
        assertEquals("and the delivery date", reread.first().text)
        assertEquals(false, reread.first().pending)
    }

    @Test
    fun deletingANoteDeletesItsRecording() = runTest {
        val inbox = inbox()
        val spoken = inbox.addRecording(byteArrayOf(9), "audio/wav", millis = 1_000)
        inbox.delete(listOf(spoken.id))
        assertTrue(inbox.notes.value.isEmpty())
        assertNull(inbox.audio(spoken.id))
    }

    @Test
    fun aPromptTakesTheNotesInTheOrderTheyWereSaid() = runTest {
        val inbox = inbox()
        val a = inbox.addText("First thought")!!
        val pending = inbox.addRecording(byteArrayOf(1), "audio/wav", millis = 1_000)
        val b = inbox.addText("Second thought")!!
        assertEquals("First thought\n\nSecond thought", VoiceNotesInbox.compose(listOf(b, pending, a)))
    }

    @Test
    fun savedPromptsAreReplacedByIdAndDeleted() = runTest {
        val inbox = inbox()
        val saved = inbox.savePrompt("Plan the week")!!
        inbox.savePrompt("Plan the week, then the month", id = saved.id)
        assertEquals(listOf("Plan the week, then the month"), inbox.prompts.value.map { it.text })
        val other = inbox.savePrompt("Draft a reply")!!
        assertEquals(listOf(other.id, saved.id), inbox.prompts.value.map { it.id })
        inbox.deletePrompt(saved.id)
        val again = inbox()
        again.load()
        assertEquals(listOf("Draft a reply"), again.prompts.value.map { it.text })
    }
}
