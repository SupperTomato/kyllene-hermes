package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.desktop4.Vault4Create
import dev.hermeskotlin.core.desktop4.Vault4Files
import dev.hermeskotlin.core.desktop4.Vault4Index
import dev.hermeskotlin.core.desktop4.Vault4Note
import dev.hermeskotlin.core.desktop4.Vault4Scan
import dev.hermeskotlin.core.desktop4.vault4Layout
import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.files.FilesOpResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the vault page is asking before it goes on. */
internal sealed interface Vault4Ask {
    /** The note changed on the gateway since it was read: reload it, or overwrite it with the draft. */
    data object Conflict : Vault4Ask

    /** Deleting the open note from the gateway. */
    data object Delete : Vault4Ask

    /** A new name for the open note. */
    data object Rename : Vault4Ask

    /** A new note's name. */
    data object New : Vault4Ask

    /** Unsaved edits would be dropped by going to [then]. */
    data class Discard(val then: Int?) : Vault4Ask
}

/** Something the page says once: a plain notice, or a failure. */
internal data class Vault4Notice(val kind: Kind, val detail: String = "", val count: Int = 0) {
    enum class Kind { Saved, SaveFailed, TooLarge, Deleted, DeleteFailed, Renamed, RenameSkipped, RenameFailed, Made, Exists, BadName, MakeFailed }
}

/** The tabs of the vault's left side (or its whole width on a phone). */
internal enum class Vault4Tab { Graph, Notes }

/**
 * The notes vault page's state: the scan, its link index and graph layout, the note open, and the editor. Changes go
 * to the gateway through [files]; a save over a note changed since it was read, and a delete, ask first.
 */
internal class Vault4Model(private val files: Vault4Files?, private val scope: CoroutineScope) {
    var folder by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var scan by mutableStateOf<Vault4Scan?>(null)
        private set
    var index by mutableStateOf<Vault4Index?>(null)
        private set
    var positions by mutableStateOf<List<Pair<Float, Float>>>(emptyList())
        private set
    var selected by mutableStateOf<Int?>(null)
        private set
    var tab by mutableStateOf(Vault4Tab.Graph)
    var editing by mutableStateOf(false)
    var saving by mutableStateOf(false)
        private set
    var ask by mutableStateOf<Vault4Ask?>(null)
    var notice by mutableStateOf<Vault4Notice?>(null)
    val draft = TextFieldState()
    val nameField = TextFieldState()
    val search = TextFieldState()

    val note: Vault4Note? get() = selected?.let { index?.notes?.getOrNull(it) }
    val dirty: Boolean get() = editing && note?.let { draft.text.toString() != it.text } == true

    /** Reads the vault under [root] again. */
    fun open(root: String) {
        val f = files ?: return
        folder = root.trim()
        if (folder.isEmpty()) return
        loading = true
        scope.launch {
            val found = f.scan(folder)
            show(found, keep = note?.path)
            loading = false
        }
    }

    /** Shows [found] (for the page, and for the snapshots without a gateway). */
    suspend fun show(found: Vault4Scan, keep: String? = null) {
        val built = withContext(Dispatchers.Default) {
            val idx = Vault4Index(found.notes)
            idx to runCatching { vault4Layout(idx) }.getOrDefault(emptyList())
        }
        scan = found
        index = built.first
        positions = built.second
        selected = keep?.let { built.first.indexOf(it) }
        if (selected == null) editing = false
    }

    /** Opens note [i], asking first when the draft has unsaved edits. */
    fun select(i: Int?) {
        if (dirty && i != selected) {
            ask = Vault4Ask.Discard(i)
            return
        }
        selected = i
        editing = false
    }

    fun discardThen(then: Int?) {
        ask = null
        editing = false
        selected = then
    }

    fun startEditing() {
        val n = note ?: return
        if (n.truncated) return
        draft.setTextAndPlaceCursorAtEnd(n.text)
        editing = true
    }

    fun stopEditing() {
        if (dirty) ask = Vault4Ask.Discard(selected) else editing = false
    }

    /** Saves the draft; a note changed on the gateway since it was read asks reload or overwrite instead. */
    fun save(force: Boolean = false) {
        val f = files ?: return
        val n = note ?: return
        if (saving) return
        saving = true
        val text = draft.text.toString()
        scope.launch {
            when (val outcome = f.save(n, text, force)) {
                is FileSaveOutcome.Saved, FileSaveOutcome.Unchanged -> {
                    replace(n, n.copy(text = text))
                    editing = false
                    ask = null
                    notice = Vault4Notice(Vault4Notice.Kind.Saved)
                }
                FileSaveOutcome.Conflict -> ask = Vault4Ask.Conflict
                FileSaveOutcome.TooLarge -> notice = Vault4Notice(Vault4Notice.Kind.TooLarge)
                is FileSaveOutcome.Failed -> notice = Vault4Notice(Vault4Notice.Kind.SaveFailed, vault4Words(outcome.result))
            }
            saving = false
        }
    }

    /** Takes the note as it is on the gateway now, dropping the draft. */
    fun reload() {
        val f = files ?: return
        val n = note ?: return
        ask = null
        scope.launch {
            val fresh = f.reload(n) ?: return@launch
            replace(n, fresh)
            draft.setTextAndPlaceCursorAtEnd(fresh.text)
        }
    }

    fun delete() {
        val f = files ?: return
        val n = note ?: return
        ask = null
        scope.launch {
            when (val op = f.delete(n)) {
                FilesOpResult.Done -> {
                    editing = false
                    val current = scan ?: return@launch
                    show(current.copy(notes = current.notes - n))
                    notice = Vault4Notice(Vault4Notice.Kind.Deleted)
                }
                else -> notice = Vault4Notice(Vault4Notice.Kind.DeleteFailed, vault4Words(op))
            }
        }
    }

    fun rename() {
        val f = files ?: return
        val idx = index ?: return
        val i = selected ?: return
        val name = nameField.text.toString()
        ask = null
        scope.launch {
            val result = f.rename(idx, i, name)
            if (result.op != FilesOpResult.Done) {
                notice = Vault4Notice(Vault4Notice.Kind.RenameFailed, vault4Words(result.op))
                return@launch
            }
            notice = if (result.skipped.isEmpty()) Vault4Notice(Vault4Notice.Kind.Renamed, count = result.updated)
            else Vault4Notice(Vault4Notice.Kind.RenameSkipped, result.skipped.joinToString(", "), result.skipped.size)
            val old = idx.notes[i]
            val renamedPath = old.path.substringBeforeLast('/') + "/" + name.trim().removeSuffix(".md") + ".md"
            val root = folder.ifEmpty { scan?.root.orEmpty() }
            if (root.isEmpty()) return@launch
            open(root)
            // The page keeps showing the note under its new name once the vault is read again.
            selectWhenRead(renamedPath)
        }
    }

    /** Makes a note in the vault's top folder and opens it for editing. */
    fun create() {
        val f = files ?: return
        val root = scan?.root?.takeIf { it.isNotEmpty() } ?: return
        val name = nameField.text.toString()
        ask = null
        scope.launch {
            notice = when (val made = f.create(root, name)) {
                is Vault4Create.Made -> {
                    open(folder)
                    selectWhenRead(made.path)
                    Vault4Notice(Vault4Notice.Kind.Made)
                }
                Vault4Create.Exists -> Vault4Notice(Vault4Notice.Kind.Exists)
                Vault4Create.BadName -> Vault4Notice(Vault4Notice.Kind.BadName)
                is Vault4Create.Failed -> Vault4Notice(Vault4Notice.Kind.MakeFailed, vault4Words(made.result))
            }
        }
    }

    /** Opens the note at [path] once the vault has been read again (after a rename or a new note). */
    private fun selectWhenRead(path: String) {
        scope.launch {
            // open() is under way: wait for its scan to land.
            while (loading) kotlinx.coroutines.delay(50)
            index?.indexOf(path)?.let { selected = it }
        }
    }

    /** Follows a link to [target] from the open note. */
    fun follow(target: Int) = select(target)

    private suspend fun replace(old: Vault4Note, new: Vault4Note) {
        val current = scan ?: return
        show(current.copy(notes = current.notes.map { if (it.path == old.path) new else it }), keep = new.path)
    }
}

/** A failure in the gateway's own words where it gave some. */
internal fun vault4Words(result: Any?): String = when (result) {
    is dev.hermeskotlin.core.network.ApiResult.Failed -> result.message.ifBlank { "HTTP ${result.status}" }
    is dev.hermeskotlin.core.network.ApiResult.Unavailable -> result.message
    dev.hermeskotlin.core.network.ApiResult.SessionExpired -> "signed out"
    is FilesOpResult.Failed -> result.message
    is FilesOpResult.NotSupported -> result.detail ?: "not supported by this gateway"
    FilesOpResult.Expired -> "signed out"
    FilesOpResult.Exists -> "already there"
    FilesOpResult.NotEmpty -> "not empty"
    else -> result?.toString().orEmpty()
}
