package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.ChatNav4SmartFolder
import dev.hermeskotlin.ui.sessions.RowStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Smart folders (chatnav4 item 5). */
class ChatNav4FoldersTest {

    private fun chat(id: String, title: String) = SessionSummary(id, title = title)

    private val chats = listOf(
        chat("1", "Standup: Monday"), chat("2", "Trip to Kyoto"), chat("3", "standup: tuesday"),
        chat("4", "[cron] backups"), chat("5", "Grocery list"),
    )

    @Test
    fun aFolderGathersTitlesByTheirStartAndMovesThemOut() {
        val folders = listOf(ChatNav4SmartFolder("Standups", "Standup:"), ChatNav4SmartFolder("Runs", "[cron]", alsoInList = true))
        val statuses = mapOf("1" to RowStatus(unread = true), "3" to RowStatus(waiting = Waiting.Question))
        val (groups, rest) = smartFolderGroups(chats, folders, statuses)
        assertEquals(listOf("Standups", "Runs"), groups.map { it.folder.name })
        assertEquals(listOf("1", "3"), groups[0].chats.map { it.id })
        assertEquals(1, groups[0].unread)
        assertEquals(1, groups[0].waiting)
        // Runs keeps its chat in the list too.
        assertEquals(listOf("2", "4", "5"), rest.map { it.id })
    }

    @Test
    fun noFoldersOrNoMatchesLeaveTheListAsItWas() {
        assertEquals(chats, smartFolderGroups(chats, emptyList(), emptyMap()).second)
        val (groups, rest) = smartFolderGroups(chats, listOf(ChatNav4SmartFolder("Empty", "Nothing starts so"), ChatNav4SmartFolder("Blank", "  ")), emptyMap())
        assertTrue(groups.isEmpty())
        assertEquals(chats, rest)
    }

    @Test
    fun theFirstMatchingFolderTakesTheChat() {
        val (groups, _) = smartFolderGroups(chats, listOf(ChatNav4SmartFolder("A", "Stand"), ChatNav4SmartFolder("B", "Standup")), emptyMap())
        assertEquals(listOf("A"), groups.map { it.folder.name })
    }

    @Test
    fun editingTheFoldersAddsChangesAndRemoves() {
        val one = listOf(ChatNav4SmartFolder("Standups", "Standup"))
        val added = smartFoldersEdited(one, null, ChatNav4SmartFolder("  ", " [cron] \n"))
        assertEquals(ChatNav4SmartFolder("[cron]", "[cron]"), added.last())
        assertEquals(one, smartFoldersEdited(one, null, ChatNav4SmartFolder("Name", " ")))
        assertEquals("Daily", smartFoldersEdited(one, 0, ChatNav4SmartFolder("Daily", "Standup")).single().name)
        assertTrue(smartFoldersEdited(one, 0, null).isEmpty())
        assertEquals(one, smartFoldersEdited(one, 5, null))
    }
}
