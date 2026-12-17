package dev.hermeskotlin.ui.files

import androidx.compose.foundation.text.input.TextFieldState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesPasteTest {

    @Test
    fun aPasteIsTheOneStretchThatWentIn() {
        assertEquals(FilesPastedSpan(4, "https://example.org/a", 0), filesPastedSpan("see  now", "see https://example.org/a now"))
        assertEquals(FilesPastedSpan(0, "hello", 0), filesPastedSpan("", "hello"))
        // Pasted over a selection.
        assertEquals(FilesPastedSpan(2, "XYZ", 3), filesPastedSpan("abcdef", "abXYZf"))
        assertNull(filesPastedSpan("abc", "abc"))
        assertNull(filesPastedSpan("abcdef", "abf"))
    }

    @Test
    fun onlyABareWebLinkIsOffered() {
        assertEquals("https://example.org/x?y=1", filesBareUrl("  https://example.org/x?y=1\n"))
        assertNull(filesBareUrl("look at https://example.org"))
        assertNull(filesBareUrl("ftp://example.org/file"))
        assertNull(filesBareUrl("https://"))
        assertEquals("http://a.b/c", filesBareUrl("http://a.b/c"))
    }

    @Test
    fun attachingTurnsTheLinkIntoAReference() {
        val state = TextFieldState("read https://example.org/post please")
        assertTrue(filesAttachUrl(state, FilesUrlOffer("https://example.org/post", 5)))
        assertEquals("read @url:https://example.org/post please", state.text.toString())
        // Not twice.
        assertFalse(filesAttachUrl(state, FilesUrlOffer("https://example.org/post", 10)))
        // Moved since: found again.
        val moved = TextFieldState("hi! https://example.org")
        assertTrue(filesAttachUrl(moved, FilesUrlOffer("https://example.org", 0)))
        assertEquals("hi! @url:https://example.org", moved.text.toString())
        assertFalse(filesAttachUrl(TextFieldState("gone"), FilesUrlOffer("https://example.org", 0)))
    }

    @Test
    fun longPastesAreNumberedPastThoseInTheTray() {
        assertEquals("paste.txt", filesPasteName(emptyList()))
        assertEquals("paste-2.txt", filesPasteName(listOf("paste.txt")))
        assertEquals("paste-3.txt", filesPasteName(listOf("paste.txt", "paste-2.txt", "photo.jpg")))
    }
}
