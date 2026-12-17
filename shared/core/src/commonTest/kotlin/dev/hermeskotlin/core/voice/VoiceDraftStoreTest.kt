package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VoiceDraftStoreTest {

    @Test
    fun aDraftIsKeptUntilItsDiscarded() = runTest {
        val store = VoiceDraftStore(InMemoryBlobFile(), InMemoryKeyValueStore())
        assertNull(store.load())

        store.save(VoiceDraft("chat-1", parts = 2, pcm = ByteArray(32_000) { 1 }))
        val kept = store.load()!!
        assertEquals("chat-1", kept.chat)
        assertEquals(2, kept.parts)
        assertEquals(1_000, kept.millis)
        assertContentEquals(ByteArray(32_000) { 1 }, kept.pcm)

        store.discard()
        assertNull(store.load())
    }

    /** A write cut short leaves a file that doesn't match its note: no draft, never half of one. */
    @Test
    fun aFileThatDoesntMatchItsNoteIsNoDraft() = runTest {
        val file = InMemoryBlobFile()
        val store = VoiceDraftStore(file, InMemoryKeyValueStore())
        store.save(VoiceDraft("chat-1", parts = 1, pcm = ByteArray(10)))
        file.bytes = ByteArray(4)

        assertNull(store.load())
    }
}
