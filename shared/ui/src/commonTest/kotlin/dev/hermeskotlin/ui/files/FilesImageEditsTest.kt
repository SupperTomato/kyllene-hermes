package dev.hermeskotlin.ui.files

import dev.hermeskotlin.core.chat.ChatMessage
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FilesImageEditsTest {

    @AfterTest
    fun clear() = FilesImageEdits.clear()

    @Test
    fun theFirstReplyWithAPictureAfterTheEditIsMatchedToItOnce() {
        val original = byteArrayOf(1, 2, 3)
        FilesImageEdits.started(original, sentAtSeconds = 1_000.0)
        // Older, or without a picture: not the edit's.
        assertNull(FilesImageEdits.originalFor("old", hasPicture = true, finishedAt = 900.0))
        assertNull(FilesImageEdits.originalFor("words", hasPicture = false, finishedAt = 1_010.0))
        assertContentEquals(original, FilesImageEdits.originalFor("edit", hasPicture = true, finishedAt = 1_020.0))
        // Still that reply's, and no other's.
        assertContentEquals(original, FilesImageEdits.originalFor("edit", hasPicture = true, finishedAt = 1_020.0))
        assertNull(FilesImageEdits.originalFor("later", hasPicture = true, finishedAt = 1_030.0))
    }

    @Test
    fun aReplysPicturesAreFoundInItsText() {
        val reply = ChatMessage.Assistant("r1", text = "Here it is:\n\nMEDIA:/tmp/edited.png\n")
        assertEquals(listOf("/tmp/edited.png"), filesReplyPictures(reply).map { it.source })
        assertEquals(emptyList(), filesReplyPictures(ChatMessage.Assistant("r2", text = "No picture, sorry.")))
    }
}
