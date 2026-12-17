package dev.hermeskotlin.core.sessions

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatFoldersTest {

    private val gw = "http://100.64.0.1:9119"
    private val other = "http://100.64.0.2:9119"

    @Test
    fun foldersAndDoneMarksAreKeptPerGatewayAndSurviveARestart() = runTest {
        val store = InMemoryKeyValueStore()
        val folders = ChatFolders(store)
        assertEquals("Work", folders.addFolder(gw, "  Work \n"))
        folders.file(gw, "c1", "Work")
        folders.setDone(gw, "c2", true)
        folders.addFolder(other, "Home")

        val again = ChatFolders(store)
        val book = again.book(gw)
        assertEquals(listOf("Work"), book.folders)
        assertEquals("Work", book.folderOf("c1"))
        assertTrue(book.isDone("c2"))
        assertEquals(listOf("Home"), again.book(other).folders)
        assertEquals(setOf("c2"), again.doneIds.value)
    }

    @Test
    fun aFolderNamedTwiceIsOneAndBlankNamesMakeNone() = runTest {
        val folders = ChatFolders(InMemoryKeyValueStore())
        folders.addFolder(gw, "Work")
        assertEquals("Work", folders.addFolder(gw, "work"))
        assertNull(folders.addFolder(gw, "   "))
        assertEquals(listOf("Work"), folders.book(gw).folders)
        assertEquals(CHAT_FOLDER_NAME_MAX, chatFolderName("x".repeat(100))!!.length)
    }

    @Test
    fun renamingTakesTheChatsAlongAndDeletingLeavesThemUnfiled() = runTest {
        val folders = ChatFolders(InMemoryKeyValueStore())
        folders.addFolder(gw, "Work")
        folders.addFolder(gw, "Home")
        folders.file(gw, "c1", "Work")
        folders.renameFolder(gw, "Work", "Home")
        assertEquals("Work", folders.book(gw).folderOf("c1"), "a taken name changes nothing")
        folders.renameFolder(gw, "Work", "Office")
        assertEquals("Office", folders.book(gw).folderOf("c1"))
        folders.deleteFolder(gw, "Office")
        assertNull(folders.book(gw).folderOf("c1"))
        assertEquals(listOf("Home"), folders.book(gw).folders)
    }

    @Test
    fun aChatFiledInAFolderThatIsGoneIsInNone() = runTest {
        val folders = ChatFolders(InMemoryKeyValueStore())
        folders.file(gw, "c1", "Nowhere")
        assertNull(folders.book(gw).folderOf("c1"))
        folders.addFolder(gw, "Work")
        folders.file(gw, "c1", "Work")
        folders.file(gw, "c1", null)
        assertNull(folders.book(gw).folderOf("c1"))
    }

    @Test
    fun forgettingChatsDropsTheirMarks() = runTest {
        val folders = ChatFolders(InMemoryKeyValueStore())
        folders.addFolder(gw, "Work")
        folders.file(gw, "c1", "Work")
        folders.setDone(gw, "c1", true)
        folders.forget(gw, listOf("c1"))
        val book = folders.book(gw)
        assertNull(book.folderOf("c1"))
        assertFalse(book.isDone("c1"))
        assertTrue(folders.doneIds.value.isEmpty())
    }
}
