package dev.hermeskotlin.core.files

import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.network.ApiResult

/**
 * The most a text file saved back to the gateway may hold: `POST /api/fs/write-text` refuses more
 * (`_FS_TEXT_WRITE_MAX_BYTES`, 8 MB), so the editor says so before sending it.
 */
const val FILE_EDIT_MAX_BYTES: Long = 8L * 1024 * 1024

/**
 * Whether a file the viewer read can be edited in place: text, read whole (saving a preview cut short
 * would drop the rest of the file) and no larger than the gateway takes back.
 */
fun FileText.editable(): Boolean = !binary && !truncated && byteSize <= FILE_EDIT_MAX_BYTES

/** How saving an edited gateway text file went. */
sealed interface FileSaveOutcome {
    /** Written; [byteSize] is what the gateway wrote. */
    data class Saved(val byteSize: Long) : FileSaveOutcome

    /** Nothing to write: the draft is what was opened. */
    data object Unchanged : FileSaveOutcome

    /** The draft is more than [FILE_EDIT_MAX_BYTES]; nothing was sent. */
    data object TooLarge : FileSaveOutcome

    /**
     * The file on the gateway is no longer what was opened (the agent or someone else changed it), so
     * nothing was written: saving again with `force` overwrites it.
     */
    data object Conflict : FileSaveOutcome

    /** The gateway refused or couldn't be reached; [result] says how. */
    data class Failed(val result: ApiResult<*>) : FileSaveOutcome
}

/**
 * Saves [draft] over a gateway text file opened as [baseline], as Hermes Desktop's spot editor does: the
 * gateway leaves stale-on-disk checks to the client, so the file is read again first and a change found
 * there is a [FileSaveOutcome.Conflict] instead of being overwritten, unless [force] (the user chose to
 * overwrite). A file that can't be read again is saved all the same, as Desktop does.
 */
suspend fun saveGatewayText(
    baseline: String,
    draft: String,
    force: Boolean,
    reread: suspend () -> ApiResult<FileText>,
    write: suspend (String) -> ApiResult<Long>,
): FileSaveOutcome {
    if (draft == baseline && !force) return FileSaveOutcome.Unchanged
    if (draft.encodeToByteArray().size > FILE_EDIT_MAX_BYTES) return FileSaveOutcome.TooLarge
    if (!force) {
        val current = reread()
        if (current is ApiResult.Success && !current.value.binary && current.value.text != baseline) {
            return FileSaveOutcome.Conflict
        }
    }
    return when (val written = write(draft)) {
        is ApiResult.Success -> FileSaveOutcome.Saved(written.value)
        else -> FileSaveOutcome.Failed(written)
    }
}
