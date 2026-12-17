package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DictationReviewStoreTest {
    private val files = mutableMapOf<String, InMemoryBlobFile>()
    private val kv = InMemoryKeyValueStore()
    private var clock = 10_000_000_000L

    private fun store() = DictationReviewStore({ id -> files.getOrPut(id) { InMemoryBlobFile() } }, kv, now = { clock })

    @Test
    fun aDictationIsKeptWithItsRecordingAndCorrected() = runTest {
        val store = store()
        assertNull(store.keep(byteArrayOf(1), "audio/wav", "  ", 1_000))
        val kept = assertNotNull(store.keep(byteArrayOf(1, 2), "audio/wav", "send the rapport at ten", 2_000))
        assertEquals(2, store.audio(kept.id)?.size)
        store.correct(kept.id, "send the report at ten")
        assertEquals("send the report at ten", store.items.value.single().fixed)
        // Put back as it was heard: no correction.
        store.correct(kept.id, "send the rapport at ten")
        assertNull(store.items.value.single().fixed)

        val again = store()
        again.load()
        assertEquals("send the rapport at ten", again.items.value.single().heard)
    }

    @Test
    fun aWeekOldDictationGoesWithItsRecording() = runTest {
        val store = store()
        val old = assertNotNull(store.keep(byteArrayOf(1), "audio/wav", "old one", 1_000))
        clock += DictationReviewStore.MAX_AGE_MS + 1
        val again = store()
        again.load()
        assertTrue(again.items.value.isEmpty())
        assertNull(again.audio(old.id))
    }

    @Test
    fun onlyTheNewestAreKept() = runTest {
        val store = store()
        repeat(DictationReviewStore.CAPACITY + 2) {
            clock++
            store.keep(byteArrayOf(1), "audio/wav", "dictation $it", 1_000)
        }
        assertEquals(DictationReviewStore.CAPACITY, store.items.value.size)
        assertEquals("dictation ${DictationReviewStore.CAPACITY + 1}", store.items.value.first().heard)
        assertEquals(DictationReviewStore.CAPACITY, files.values.count { it.bytes != null })
    }

    @Test
    fun clearingDeletesEverything() = runTest {
        val store = store()
        store.keep(byteArrayOf(1), "audio/wav", "one", 1_000)
        store.keep(byteArrayOf(2), "audio/wav", "two", 1_000)
        store.clear()
        assertTrue(store.items.value.isEmpty())
        assertTrue(files.values.all { it.bytes == null })
    }
}
