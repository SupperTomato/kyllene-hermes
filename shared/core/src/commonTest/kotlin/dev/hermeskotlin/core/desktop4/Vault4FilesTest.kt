package dev.hermeskotlin.core.desktop4

import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.files.FilesOpResult
import dev.hermeskotlin.core.files.FolderContents
import dev.hermeskotlin.core.files.FolderEntry
import dev.hermeskotlin.core.files.FolderProblem
import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The vault over a fake gateway: reading it, saving without overwriting a changed file, making, renaming, deleting. */
class Vault4FilesTest {

    /** A gateway disk of invented files; `~/Notes` is `/home/fixture/Notes`. */
    private class FakeDisk(val files: MutableMap<String, String>) : Vault4Gateway {
        val writes = mutableListOf<String>()
        val deleted = mutableListOf<String>()

        private fun abs(path: String) = path.replace("~/", "/home/fixture/")

        override suspend fun list(dir: String): FolderContents {
            val base = abs(dir).trimEnd('/')
            if (files.keys.none { it.startsWith("$base/") }) return FolderContents(problem = FolderProblem.NotFound, detail = "no such folder")
            val names = files.keys.filter { it.startsWith("$base/") }.map { it.removePrefix("$base/").substringBefore('/') to ('/' in it.removePrefix("$base/")) }.distinct()
            return FolderContents(names.map { (name, dir) -> FolderEntry(name, "$base/$name", dir) }.sortedBy { !it.dir })
        }

        override suspend fun read(path: String): ApiResult<FileText> =
            files[abs(path)]?.let { ApiResult.Success(FileText(it, it.length.toLong(), truncated = false, binary = false)) } ?: ApiResult.Failed(404, "File not found")

        override suspend fun write(path: String, text: String): ApiResult<Long> {
            files[abs(path)] = text
            writes += abs(path)
            return ApiResult.Success(text.length.toLong())
        }

        override suspend fun delete(path: String): FilesOpResult {
            deleted += path
            return if (files.remove(path) != null) FilesOpResult.Done else FilesOpResult.Failed("missing")
        }

        override suspend fun rename(path: String, name: String): FilesOpResult {
            val text = files.remove(path) ?: return FilesOpResult.Failed("missing")
            files[path.substringBeforeLast('/') + "/" + name] = text
            return FilesOpResult.Done
        }
    }

    private fun disk() = FakeDisk(
        mutableMapOf(
            "/home/fixture/Notes/Home.md" to "See [[Garden]] and [[Reading]].",
            "/home/fixture/Notes/Projects/Garden.md" to "Back [[Home]].",
            "/home/fixture/Notes/Reading.md" to "About [[Garden|the garden]].",
            "/home/fixture/Notes/.obsidian/app.md" to "hidden",
            "/home/fixture/Notes/picture.png" to "png",
        ),
    )

    @Test
    fun scanningReadsTheNotesAndSkipsHiddenFolders() = runTest {
        val scan = Vault4Files(disk()).scan("~/Notes")
        assertEquals(listOf("Home.md", "Projects/Garden.md", "Reading.md"), scan.notes.map { it.relative })
        assertEquals("/home/fixture/Notes", scan.root)
        assertEquals(false, scan.capped)
        assertEquals(FolderProblem.NotFound, Vault4Files(disk()).scan("~/Elsewhere").problem)
        assertTrue(Vault4Files(disk()).scan("~/Notes", maxNotes = 2).capped)
    }

    @Test
    fun aNoteChangedOnTheGatewayIsNotOverwrittenUnasked() = runTest {
        val disk = disk()
        val files = Vault4Files(disk)
        val home = files.scan("~/Notes").notes.first { it.name == "Home" }
        disk.files[home.path] = "Hermes wrote this meanwhile."
        assertEquals(FileSaveOutcome.Conflict, files.save(home, "My edit", force = false))
        assertEquals("Hermes wrote this meanwhile.", disk.files[home.path])
        assertIs<FileSaveOutcome.Saved>(files.save(home, "My edit", force = true))
        assertEquals("My edit", disk.files[home.path])
        assertEquals("My edit", files.reload(home)?.text)
    }

    @Test
    fun renamingUpdatesTheLinksOfNotesThatWereNotChanged() = runTest {
        val disk = disk()
        val files = Vault4Files(disk)
        val index = Vault4Index(files.scan("~/Notes").notes)
        val garden = index.notes.indexOfFirst { it.name == "Garden" }
        // Reading changed on the gateway after it was read: its link is left alone.
        disk.files["/home/fixture/Notes/Reading.md"] = "About [[Garden|the garden]], and more."
        val result = files.rename(index, garden, "Allotment")
        assertEquals(FilesOpResult.Done, result.op)
        assertEquals(1, result.updated)
        assertEquals(listOf("Reading"), result.skipped)
        assertEquals("See [[Allotment]] and [[Reading]].", disk.files["/home/fixture/Notes/Home.md"])
        assertTrue("/home/fixture/Notes/Projects/Allotment.md" in disk.files)
        assertEquals("About [[Garden|the garden]], and more.", disk.files["/home/fixture/Notes/Reading.md"])
    }

    @Test
    fun aNewNoteNeverReplacesOneThatIsThere() = runTest {
        val disk = disk()
        val files = Vault4Files(disk)
        assertEquals(Vault4Create.Exists, files.create("/home/fixture/Notes", "Home"))
        assertEquals(Vault4Create.BadName, files.create("/home/fixture/Notes", "a/b"))
        val made = files.create("/home/fixture/Notes", "Ideas")
        assertEquals(Vault4Create.Made("/home/fixture/Notes/Ideas.md"), made)
        assertEquals("# Ideas\n", disk.files["/home/fixture/Notes/Ideas.md"])
        assertEquals(listOf("/home/fixture/Notes/Ideas.md"), disk.writes)
    }

    @Test
    fun deletingGoesToTheGateway() = runTest {
        val disk = disk()
        val files = Vault4Files(disk)
        val reading = files.scan("~/Notes").notes.first { it.name == "Reading" }
        assertEquals(FilesOpResult.Done, files.delete(reading))
        assertEquals(listOf(reading.path), disk.deleted)
    }
}
