package dev.hermeskotlin.ui.files

import androidx.compose.foundation.text.input.TextFieldState
import dev.hermeskotlin.core.chat.OutgoingAttachment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesLongPasteTest {

    private val log = "line\n".repeat(800)

    @Test
    fun aLongPasteLeavesTheTypedTextAndGoesAsAFile() {
        val composer = TextFieldState("Why does this fail?\n" + log + "thanks")
        val span = FilesPastedSpan(20, log, 0)
        val added = mutableListOf<OutgoingAttachment>()
        val own = FilesOwnEdits()
        val paste = filesTakeLongPaste(composer, span, own, trayNames = { listOf("paste.txt") }) { added += it; true }
        assertNotNull(paste)
        assertEquals("Why does this fail?\nthanks", composer.text.toString())
        assertEquals("paste-2.txt", added.single().name)
        assertEquals("text/plain", added.single().mimeType)
        assertEquals(log, added.single().bytes.decodeToString())
        assertTrue(own.skip)

        own.skip = false
        filesPutBackPaste(composer, paste, own)
        assertEquals("Why does this fail?\n" + log + "thanks", composer.text.toString())
        assertTrue(own.skip)
    }

    @Test
    fun aPasteThatCantBeAttachedStaysInline() {
        val composer = TextFieldState(log)
        val paste = filesTakeLongPaste(composer, FilesPastedSpan(0, log, 0), FilesOwnEdits(), trayNames = { emptyList() }) { false }
        assertNull(paste)
        assertEquals(log, composer.text.toString())
    }

    @Test
    fun putBackGoesToTheEndWhenTheTextGotShorter() {
        val composer = TextFieldState("hi")
        filesPutBackPaste(composer, FilesLongPaste("a", "paste.txt", "XYZ", 40), FilesOwnEdits())
        assertEquals("hiXYZ", composer.text.toString())
    }
}
