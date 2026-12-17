package dev.hermeskotlin.ui.files

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.files.FilesManagerApi
import dev.hermeskotlin.core.files.FilesOpResult
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.gateway.GatewayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the file manager is doing now: [label] names the entry, [sent] of [total] bytes for an upload. */
data class FilesBusy(val kind: FilesBusyKind, val label: String, val sent: Long = 0, val total: Long = 0) {
    /** 0..1 while an upload's size is known; null otherwise. */
    val fraction: Float? get() = if (total > 0) (sent.toFloat() / total).coerceIn(0f, 1f) else null
}

enum class FilesBusyKind { Upload, Folder, Rename, Delete, Move }

/** What the file manager asks before it goes on. */
sealed interface FilesConfirm {
    /** Delete [entry]? Named with its full path. */
    data class Delete(val entry: FolderEntry) : FilesConfirm

    /** The folder [entry] has things in it: delete it with all of them? */
    data class DeleteAll(val entry: FolderEntry) : FilesConfirm

    /** [file] is already in [folder]: replace it? [rest] are the files picked after it. */
    data class Replace(val file: OutgoingAttachment, val folder: String, val rest: List<OutgoingAttachment>) : FilesConfirm
}

/** What came of a change, for a line along the bottom; the screen puts it in words. */
sealed interface FilesNotice {
    data class Uploaded(val count: Int, val name: String) : FilesNotice
    data class Made(val name: String) : FilesNotice
    data class Renamed(val name: String) : FilesNotice
    data class Deleted(val name: String) : FilesNotice
    data class Moved(val name: String, val folder: String) : FilesNotice
    data class Exists(val name: String) : FilesNotice
    data object BadName : FilesNotice
    data object MoveUnsupported : FilesNotice
    data class RenameUnsupported(val detail: String?) : FilesNotice
    data object Expired : FilesNotice
    data class Failed(val name: String, val message: String) : FilesNotice
}

/**
 * The file manager's changes to the gateway's files in the folder [dir] shows: one at a time, each asked first where
 * it can't be undone ([confirm]), with what came of it in [notice]. [reload] lists the folder again after a change.
 */
@Stable
internal class FilesManagerController(
    private val api: FilesManagerApi,
    private val gateway: GatewayUrl,
    private val profile: String?,
    private val scope: CoroutineScope,
    private val dir: () -> String,
    private val reload: () -> Unit,
) {
    var busy by mutableStateOf<FilesBusy?>(null)
        private set
    var confirm by mutableStateOf<FilesConfirm?>(null)
        private set
    var notice by mutableStateOf<FilesNotice?>(null)

    /** False once the gateway said it has no move route; Move is left off the menu then. */
    var canMove by mutableStateOf(true)
        private set

    private var job: Job? = null

    /** Nothing is being changed now. */
    val idle: Boolean get() = job?.isActive != true

    fun dismissConfirm() {
        confirm = null
    }

    fun newFolder(name: String) {
        val clean = name.trim()
        if (!FilesManagerApi.validName(clean)) {
            notice = FilesNotice.BadName
            return
        }
        perform(FilesBusy(FilesBusyKind.Folder, clean)) {
            when (val result = api.makeFolder(gateway, GatewayFolders.join(dir(), clean))) {
                FilesOpResult.Done -> FilesNotice.Made(clean)
                FilesOpResult.Exists -> FilesNotice.Exists(clean)
                else -> failed(clean, result)
            }
        }
    }

    fun rename(entry: FolderEntry, name: String) {
        val clean = name.trim()
        if (clean == entry.name) return
        if (!FilesManagerApi.validName(clean)) {
            notice = FilesNotice.BadName
            return
        }
        perform(FilesBusy(FilesBusyKind.Rename, entry.name)) {
            when (val result = api.rename(gateway, profile, entry.path, clean)) {
                FilesOpResult.Done -> FilesNotice.Renamed(clean)
                FilesOpResult.Exists -> FilesNotice.Exists(clean)
                is FilesOpResult.NotSupported -> FilesNotice.RenameUnsupported(result.detail)
                else -> failed(entry.name, result)
            }
        }
    }

    /** Asks first; nothing goes until [confirmDelete]. */
    fun askDelete(entry: FolderEntry) {
        confirm = FilesConfirm.Delete(entry)
    }

    /** Deletes what [confirm] asked about. A folder that turns out not to be empty is asked about again. */
    fun confirmDelete() {
        val asked = confirm
        confirm = null
        val (entry, recursive) = when (asked) {
            is FilesConfirm.Delete -> asked.entry to false
            is FilesConfirm.DeleteAll -> asked.entry to true
            else -> return
        }
        perform(FilesBusy(FilesBusyKind.Delete, entry.name)) {
            when (val result = api.delete(gateway, entry.path, recursive)) {
                FilesOpResult.Done -> FilesNotice.Deleted(entry.name)
                FilesOpResult.NotEmpty -> {
                    confirm = FilesConfirm.DeleteAll(entry)
                    null
                }
                else -> failed(entry.name, result)
            }
        }
    }

    fun move(entry: FolderEntry, toFolder: String) {
        if (GatewayFolders.normalized(toFolder) == GatewayFolders.parentOf(entry.path)?.let(GatewayFolders::normalized)) return
        perform(FilesBusy(FilesBusyKind.Move, entry.name)) {
            when (val result = api.move(gateway, entry.path, toFolder)) {
                FilesOpResult.Done -> FilesNotice.Moved(entry.name, toFolder)
                FilesOpResult.Exists -> FilesNotice.Exists(entry.name)
                is FilesOpResult.NotSupported -> {
                    canMove = false
                    FilesNotice.MoveUnsupported
                }
                else -> failed(entry.name, result)
            }
        }
    }

    /** Uploads [files] into the open folder one by one; one already there is asked about ([confirm]) before it's replaced. */
    fun upload(files: List<OutgoingAttachment>) {
        if (files.isEmpty()) return
        uploadFrom(files, dir(), overwriteFirst = false, done = 0)
    }

    /** The answer to [FilesConfirm.Replace]: replace that file, or leave it and go on with the rest. */
    fun answerReplace(replace: Boolean) {
        val asked = confirm as? FilesConfirm.Replace ?: return
        confirm = null
        if (replace) uploadFrom(listOf(asked.file) + asked.rest, asked.folder, overwriteFirst = true, done = 0)
        else if (asked.rest.isNotEmpty()) uploadFrom(asked.rest, asked.folder, overwriteFirst = false, done = 0)
        else reload()
    }

    private fun uploadFrom(files: List<OutgoingAttachment>, folder: String, overwriteFirst: Boolean, done: Int) {
        if (job?.isActive == true) return
        job = scope.launch {
            var count = done
            var last: String? = null
            for ((i, file) in files.withIndex()) {
                busy = FilesBusy(FilesBusyKind.Upload, file.name, 0, file.size)
                val result = api.upload(gateway, folder, file, overwrite = overwriteFirst && i == 0) { sent ->
                    busy = FilesBusy(FilesBusyKind.Upload, file.name, sent, file.size)
                }
                when (result) {
                    FilesOpResult.Done -> {
                        count++
                        last = file.name
                    }
                    FilesOpResult.Exists -> {
                        busy = null
                        if (count > 0) notice = FilesNotice.Uploaded(count, last.orEmpty())
                        confirm = FilesConfirm.Replace(file, folder, files.drop(i + 1))
                        reload()
                        return@launch
                    }
                    else -> {
                        busy = null
                        notice = failed(file.name, result)
                        reload()
                        return@launch
                    }
                }
            }
            busy = null
            if (count > 0) notice = FilesNotice.Uploaded(count, last.orEmpty())
            reload()
        }
    }

    private fun perform(what: FilesBusy, block: suspend () -> FilesNotice?) {
        if (job?.isActive == true) return
        job = scope.launch {
            busy = what
            val said = try {
                block()
            } finally {
                busy = null
            }
            said?.let { notice = it }
            reload()
        }
    }

    private fun failed(name: String, result: FilesOpResult): FilesNotice = when (result) {
        FilesOpResult.Expired -> FilesNotice.Expired
        is FilesOpResult.Failed -> FilesNotice.Failed(name, result.message)
        is FilesOpResult.NotSupported -> FilesNotice.Failed(name, result.detail.orEmpty())
        else -> FilesNotice.Failed(name, "")
    }
}
