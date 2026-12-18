package dev.hermeskotlin.core.desktop4

import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.files.FilesManagerApi
import dev.hermeskotlin.core.files.FilesOpResult
import dev.hermeskotlin.core.files.FolderContents
import dev.hermeskotlin.core.files.FolderProblem
import dev.hermeskotlin.core.files.GatewayFolders
import dev.hermeskotlin.core.files.saveGatewayText
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The gateway's file routes the vault uses: the same ones the Files page and the file viewer use. */
interface Vault4Gateway {
    suspend fun list(dir: String): FolderContents
    suspend fun read(path: String): ApiResult<FileText>
    suspend fun write(path: String, text: String): ApiResult<Long>
    suspend fun delete(path: String): FilesOpResult
    suspend fun rename(path: String, name: String): FilesOpResult
}

/**
 * [Vault4Gateway] over `GET /api/fs/list`, `GET /api/fs/read-text`, `POST /api/fs/write-text`, `DELETE /api/files` and
 * `POST /api/fs/rename` (hermes_cli/web_routers/files.py), through [profile]'s file system where the route takes one.
 * Every one goes through the gateway's own checks (its managed-files root, its refusal to touch credential stores).
 */
fun vault4Gateway(folders: GatewayFolders, media: MediaApi, files: FilesManagerApi, url: GatewayUrl, profile: String?): Vault4Gateway =
    object : Vault4Gateway {
        override suspend fun list(dir: String) = folders.list(url, profile, dir)
        override suspend fun read(path: String) = media.readText(url, path, profile)
        override suspend fun write(path: String, text: String) = media.writeText(url, path, text, profile)
        override suspend fun delete(path: String) = files.delete(url, path, recursive = false)
        override suspend fun rename(path: String, name: String) = files.rename(url, profile, path, name)
    }

/** What reading the vault found. [capped] when it held more notes than are read; [problem] when its folder couldn't be listed. */
data class Vault4Scan(
    val notes: List<Vault4Note> = emptyList(),
    /** The vault's folder as the gateway names it (a `~/` folder resolved), where new notes go. */
    val root: String = "",
    val capped: Boolean = false,
    val problem: FolderProblem? = null,
    val detail: String? = null,
)

/** What a rename came to: the file's own rename, and the notes whose links were updated or left (changed meanwhile). */
data class Vault4RenameResult(val op: FilesOpResult, val updated: Int = 0, val skipped: List<String> = emptyList())

/** Making a note: [Exists] when something is already at that path (nothing is written over). */
sealed interface Vault4Create {
    data class Made(val path: String) : Vault4Create
    data object Exists : Vault4Create
    data object BadName : Vault4Create
    data class Failed(val result: ApiResult<*>) : Vault4Create
}

/** A vault's Markdown notes on the gateway: read, saved (asking before overwriting a changed file), made, renamed, deleted. */
class Vault4Files(private val gateway: Vault4Gateway) {

    /**
     * The notes under [root] (`.md`, `.markdown`), up to [maxNotes], folders [maxDepth] deep. Hidden folders
     * (`.obsidian`, `.git`, `.trash`) are skipped.
     */
    suspend fun scan(root: String, maxNotes: Int = MAX_NOTES, maxDepth: Int = MAX_DEPTH): Vault4Scan {
        val base = root.trim().trimEnd('/').ifEmpty { return Vault4Scan(problem = FolderProblem.NotFound) }
        val first = gateway.list(base)
        if (first.problem != null) return Vault4Scan(problem = first.problem, detail = first.detail)
        val found = mutableListOf<String>()
        var capped = false
        val queue = ArrayDeque(listOf(Triple(base, first, 0)))
        while (queue.isNotEmpty()) {
            val (_, contents, depth) = queue.removeFirst()
            for (entry in contents.entries) {
                if (entry.name.startsWith(".")) continue
                if (entry.dir) {
                    if (depth + 1 <= maxDepth) {
                        val inner = gateway.list(entry.path)
                        if (inner.problem == null) queue.addLast(Triple(entry.path, inner, depth + 1))
                    }
                } else if (vault4IsNote(entry.name)) {
                    if (found.size >= maxNotes) capped = true else found += entry.path
                }
            }
            if (capped) break
        }
        // The gateway lists absolute paths: a `~/Notes` folder is known by its entries' parent.
        val absolute = first.entries.firstOrNull()?.path?.substringBeforeLast('/')?.takeIf { it.isNotEmpty() } ?: base
        val prefix = "$absolute/"
        val notes = coroutineScope {
            val gate = Semaphore(READS_AT_ONCE)
            found.map { path ->
                async {
                    gate.withPermit {
                        when (val read = gateway.read(path)) {
                            is ApiResult.Success -> if (read.value.binary) null else Vault4Note(path, path.removePrefix(prefix), read.value.text, read.value.truncated)
                            else -> null
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        return Vault4Scan(notes.sortedBy { it.relative.lowercase() }, absolute, capped)
    }

    /** Saves [draft] over [note] as it was read; a file changed on the gateway since is a [FileSaveOutcome.Conflict] unless [force]. */
    suspend fun save(note: Vault4Note, draft: String, force: Boolean): FileSaveOutcome =
        saveGatewayText(note.text, draft, force, reread = { gateway.read(note.path) }, write = { gateway.write(note.path, it) })

    /** Reads [note] again, as it is on the gateway now. */
    suspend fun reload(note: Vault4Note): Vault4Note? = (gateway.read(note.path) as? ApiResult.Success)?.value?.let {
        note.copy(text = it.text, truncated = it.truncated)
    }

    /** Makes the note [name] in [folder] (an absolute folder of the vault), starting with its title. */
    suspend fun create(folder: String, name: String): Vault4Create {
        val clean = name.trim().removeSuffix(".md")
        if (!FilesManagerApi.validName("$clean.md") || clean.isEmpty()) return Vault4Create.BadName
        val path = folder.trimEnd('/') + "/" + clean + ".md"
        if (gateway.read(path) is ApiResult.Success) return Vault4Create.Exists
        return when (val written = gateway.write(path, "# $clean\n")) {
            is ApiResult.Success -> Vault4Create.Made(path)
            else -> Vault4Create.Failed(written)
        }
    }

    /** Deletes [note] from the gateway (the app asks first). */
    suspend fun delete(note: Vault4Note): FilesOpResult = gateway.delete(note.path)

    /**
     * Renames note [i] of [index] to [newName], then points the links of the notes that link to it at the new name.
     * A note changed on the gateway since it was read is left as it is and named in [Vault4RenameResult.skipped].
     */
    suspend fun rename(index: Vault4Index, i: Int, newName: String): Vault4RenameResult {
        val note = index.notes[i]
        val clean = newName.trim().removeSuffix(".md")
        if (clean.isEmpty() || !FilesManagerApi.validName("$clean.md")) return Vault4RenameResult(FilesOpResult.Failed("bad name"))
        val op = gateway.rename(note.path, "$clean.md")
        if (op != FilesOpResult.Done) return Vault4RenameResult(op)
        var updated = 0
        val skipped = mutableListOf<String>()
        for (from in index.backlinks(i)) {
            val referrer = index.notes[from]
            val rewritten = vault4RenameLinks(referrer.text, note.name, clean)
            if (rewritten == referrer.text) continue
            if (referrer.truncated) {
                skipped += referrer.name
                continue
            }
            when (save(referrer, rewritten, force = false)) {
                is FileSaveOutcome.Saved -> updated++
                else -> skipped += referrer.name
            }
        }
        return Vault4RenameResult(op, updated, skipped)
    }

    companion object {
        const val MAX_NOTES = 600
        const val MAX_DEPTH = 6
        private const val READS_AT_ONCE = 6
    }
}

/** Whether a file of this name is a note. */
fun vault4IsNote(name: String): Boolean = name.endsWith(".md", ignoreCase = true) || name.endsWith(".markdown", ignoreCase = true)
