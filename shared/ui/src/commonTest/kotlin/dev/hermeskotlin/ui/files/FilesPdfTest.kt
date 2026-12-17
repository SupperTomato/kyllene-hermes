package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.chat.ChatMessage
import kotlin.test.Test
import kotlin.test.assertEquals

class FilesPdfTest {

    @Test
    fun markdownReadsAsPlainTextOnPaper() {
        val md = "## Plan\n\n**Bold** and *soft* with `code` and [a link](https://example.org).\n- one\n```kotlin\nval x = 1\n```"
        assertEquals("Plan\n\nBold and soft with code and a link (https://example.org).\n• one\nval x = 1", filesPlainText(md))
    }

    @Test
    fun aChatBecomesSectionsUnderEachSpeaker() {
        val messages = listOf(
            ChatMessage.User("u1", "Hello"),
            ChatMessage.Assistant("a1", text = "Hi **there**"),
            ChatMessage.User("u2", "secret", hidden = true),
        )
        val doc = filesChatPdf("Trip", messages, "You", "Hermes", "Attached:")
        assertEquals("Trip", doc.title)
        assertEquals(listOf(FilesPdfSection("You", "Hello"), FilesPdfSection("Hermes", "Hi there")), doc.sections)
    }

    @Test
    fun theFileIsNamedAfterTheChat() {
        assertEquals("trip-to-lisbon.pdf", filesPdfName("Trip to Lisbon"))
        assertEquals("chat.pdf", filesPdfName("   "))
    }
}
