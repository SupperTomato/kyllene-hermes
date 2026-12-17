package dev.hermeskotlin.ui.memorybots

import dev.hermeskotlin.core.memorybots.DocKind
import dev.hermeskotlin.core.memorybots.DocRef
import dev.hermeskotlin.core.memorybots.DocumentVersions
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocSaveFlowTest {
    private val doc = DocRef("https://gw.example", "work", DocKind.Soul, "SOUL.md")

    private class Gateway(var text: String, var refuse: String? = null) {
        val writes = mutableListOf<String>()
    }

    private fun flow(gateway: Gateway, versions: DocumentVersions) =
        DocSaveFlow({ doc }, versions, reread = { gateway.text }, write = { text ->
            gateway.refuse ?: run {
                gateway.writes += text
                gateway.text = text
                null
            }
        })

    @Test
    fun savesAfterTheReviewAndKeepsWhatItReplaced() = runTest {
        val gateway = Gateway("You are calm.")
        val versions = DocumentVersions(InMemoryKeyValueStore()) { 1L }
        val flow = flow(gateway, versions)
        assertFalse(flow.request("You are calm.", "You are calm.\n"), "nothing to review when only the ending differs")
        assertTrue(flow.request("You are calm.", "You are cheerful."))
        assertEquals(1, flow.review?.diff?.added)
        assertTrue(flow.confirm())
        assertNull(flow.review)
        assertEquals(listOf("You are cheerful."), gateway.writes)
        assertEquals(listOf("You are calm."), versions.list(doc).map { it.text })
    }

    @Test
    fun refusesToOverwriteAChangeMadeMeanwhileAndReviewsAgainstIt() = runTest {
        val gateway = Gateway("You are calm.")
        val versions = DocumentVersions(InMemoryKeyValueStore()) { 1L }
        val flow = flow(gateway, versions)
        flow.request("You are calm.", "You are cheerful.")
        gateway.text = "You are calm and brief."
        assertFalse(flow.confirm())
        assertTrue(gateway.writes.isEmpty())
        val again = flow.review
        assertTrue(again != null && again.conflict)
        assertEquals("You are calm and brief.", again.base)
        assertEquals("You are cheerful.", again.draft)
        // A second yes, now against the newer text, saves; the newer text is the version kept.
        assertTrue(flow.confirm())
        assertEquals(listOf("You are cheerful."), gateway.writes)
        assertEquals("You are calm and brief.", versions.list(doc).first().text)
    }

    @Test
    fun aRefusedWriteSaysWhyAndClosesTheReview() = runTest {
        val gateway = Gateway("a", refuse = "Memory is pinned")
        val flow = flow(gateway, DocumentVersions(InMemoryKeyValueStore()) { 1L })
        flow.request("a", "b")
        assertFalse(flow.confirm())
        assertEquals("Memory is pinned", flow.error)
        assertNull(flow.review)
        assertFalse(flow.busy)
    }
}
