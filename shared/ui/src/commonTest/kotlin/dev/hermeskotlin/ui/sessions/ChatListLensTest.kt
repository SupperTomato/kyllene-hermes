package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.sessions.ChatFolderBook
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatListLensTest {

    private fun chat(id: String, source: String?) = SessionSummary(id, title = id, source = source)

    @Test
    fun sourcesGroupIntoAppTerminalMachineAndPlatforms() {
        assertEquals(ChatSourceGroup.App, chatSourceGroup(null))
        assertEquals(ChatSourceGroup.App, chatSourceGroup("desktop"))
        assertEquals(ChatSourceGroup.App, chatSourceGroup("unknown"))
        assertEquals(ChatSourceGroup.Terminal, chatSourceGroup("cli"))
        assertEquals(ChatSourceGroup.Terminal, chatSourceGroup("TUI"))
        assertEquals(ChatSourceGroup.Machine, chatSourceGroup("cron"))
        assertEquals(ChatSourceGroup.Platform("telegram"), chatSourceGroup("Telegram "))
    }

    @Test
    fun chipsShowOnlyWithTwoSourcesAppFirstThenByCount() {
        assertTrue(chatSourceCounts(listOf(chat("a", "desktop"), chat("b", null))).isEmpty())
        val counts = chatSourceCounts(
            listOf(chat("a", "discord"), chat("b", "telegram"), chat("c", "telegram"), chat("d", "cli"), chat("e", "desktop"), chat("f", "cron")),
        )
        assertEquals(
            listOf(
                ChatSourceGroup.App to 1,
                ChatSourceGroup.Terminal to 1,
                ChatSourceGroup.Platform("telegram") to 2,
                ChatSourceGroup.Platform("discord") to 1,
                ChatSourceGroup.Machine to 1,
            ),
            counts,
        )
    }

    @Test
    fun theLensKeepsBySourceFolderAndDone() {
        val book = ChatFolderBook(folders = listOf("Work"), filed = mapOf("a" to "Work"), done = setOf("b"))
        val a = chat("a", "telegram")
        val b = chat("b", "desktop")
        assertTrue(ChatListLens().keeps(a, book))
        assertFalse(ChatListLens().active)
        assertTrue(ChatListLens(source = ChatSourceGroup.Platform("telegram")).keeps(a, book))
        assertFalse(ChatListLens(source = ChatSourceGroup.Platform("telegram")).keeps(b, book))
        assertTrue(ChatListLens(folder = "Work").keeps(a, book))
        assertFalse(ChatListLens(folder = "Work").keeps(b, book))
        assertTrue(ChatListLens(done = ChatDoneFilter.Done).keeps(b, book))
        assertFalse(ChatListLens(done = ChatDoneFilter.Done).keeps(a, book))
        assertTrue(ChatListLens(done = ChatDoneFilter.InProgress).keeps(a, book))
    }

    @Test
    fun aPickThatIsGoneIsLetGo() {
        val lens = ChatListLens(source = ChatSourceGroup.Terminal, folder = "Old", done = ChatDoneFilter.Done)
        val within = lens.within(ChatFolderBook(), listOf(ChatSourceGroup.App, ChatSourceGroup.Platform("telegram")))
        assertNull(within.source)
        assertNull(within.folder)
        assertEquals(ChatDoneFilter.All, within.done)
    }

    @Test
    fun platformNamesReadAsNames() {
        assertEquals("WhatsApp", chatPlatformName("whatsapp"))
        assertEquals("Signal", chatPlatformName("signal"))
        assertEquals("Mattermost Bridge", chatPlatformName("mattermost_bridge"))
    }
}
