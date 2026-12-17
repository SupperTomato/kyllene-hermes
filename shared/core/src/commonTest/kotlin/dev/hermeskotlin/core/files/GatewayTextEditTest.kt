package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GatewayTextEditTest {

    private fun text(value: String, truncated: Boolean = false, binary: Boolean = false) =
        FileText(value, value.length.toLong(), truncated, binary)

    private class Gateway(var onDisk: ApiResult<FileText>) {
        val written = mutableListOf<String>()
        var writeResult: ApiResult<Long>? = null

        suspend fun reread(): ApiResult<FileText> = onDisk

        suspend fun write(content: String): ApiResult<Long> {
            written += content
            return writeResult ?: ApiResult.Success(content.encodeToByteArray().size.toLong())
        }
    }

    @Test
    fun onlyWholeTextFilesAreEditable() {
        assertTrue(text("# Soul").editable())
        assertFalse(text("start of a long log", truncated = true).editable())
        assertFalse(text("\u0000\u0001", binary = true).editable())
        assertFalse(FileText("x", FILE_EDIT_MAX_BYTES + 1, truncated = false, binary = false).editable())
    }

    @Test
    fun anUnchangedFileSavesTheDraft() = runTest {
        val gateway = Gateway(ApiResult.Success(text("old")))
        val outcome = saveGatewayText("old", "new", force = false, gateway::reread, gateway::write)
        assertEquals(FileSaveOutcome.Saved(3), outcome)
        assertEquals(listOf("new"), gateway.written)
    }

    @Test
    fun aFileChangedOnTheGatewayIsAConflictAndNotWritten() = runTest {
        val gateway = Gateway(ApiResult.Success(text("changed by the agent")))
        val outcome = saveGatewayText("old", "new", force = false, gateway::reread, gateway::write)
        assertEquals(FileSaveOutcome.Conflict, outcome)
        assertTrue(gateway.written.isEmpty())
    }

    @Test
    fun forceOverwritesWithoutReadingAgain() = runTest {
        val gateway = Gateway(ApiResult.Success(text("changed by the agent")))
        val outcome = saveGatewayText("old", "new", force = true, { error("no reread when forced") }, gateway::write)
        assertEquals(FileSaveOutcome.Saved(3), outcome)
        assertEquals(listOf("new"), gateway.written)
    }

    @Test
    fun aFileThatCantBeReadAgainIsStillSaved() = runTest {
        val gateway = Gateway(ApiResult.Unavailable("offline for a moment"))
        assertEquals(FileSaveOutcome.Saved(3), saveGatewayText("old", "new", force = false, gateway::reread, gateway::write))
    }

    @Test
    fun nothingChangedWritesNothing() = runTest {
        val gateway = Gateway(ApiResult.Success(text("same")))
        assertEquals(FileSaveOutcome.Unchanged, saveGatewayText("same", "same", force = false, gateway::reread, gateway::write))
        assertTrue(gateway.written.isEmpty())
    }

    @Test
    fun tooLargeADraftIsNotSent() = runTest {
        val gateway = Gateway(ApiResult.Success(text("old")))
        val big = "x".repeat((FILE_EDIT_MAX_BYTES + 1).toInt())
        assertEquals(FileSaveOutcome.TooLarge, saveGatewayText("old", big, force = false, gateway::reread, gateway::write))
        assertTrue(gateway.written.isEmpty())
    }

    @Test
    fun aRefusalIsPassedOn() = runTest {
        val gateway = Gateway(ApiResult.Success(text("old")))
        val refused = ApiResult.Failed(403, "Access to sensitive files is not allowed")
        gateway.writeResult = refused
        assertEquals(FileSaveOutcome.Failed(refused), saveGatewayText("old", "new", force = false, gateway::reread, gateway::write))
    }
}
