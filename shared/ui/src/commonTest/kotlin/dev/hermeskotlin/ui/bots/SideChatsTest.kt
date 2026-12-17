package dev.hermeskotlin.ui.bots

import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.sessions.visibleSideChats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SideChatsTest {
    private val bots = setOf("vivian", "atlas")

    @Test
    fun theSectionFollowsTheOpenChatToItsBot() {
        assertEquals("vivian", sideChatsBot(shown = null, openProfile = "vivian", bots = bots))
        // A room, or a chat in no bot's profile, keeps the bot shown.
        assertEquals("atlas", sideChatsBot(shown = "atlas", openProfile = null, bots = bots))
        assertEquals("atlas", sideChatsBot(shown = "atlas", openProfile = "work", bots = bots))
        // A deleted bot shows nothing.
        assertNull(sideChatsBot(shown = "gone", openProfile = null, bots = bots))
    }

    @Test
    fun theBotChatAndMachineTurnsAreNotSideChats() {
        assertFalse(isSideChat(SessionSummary("a", title = "Bot Chat")))
        assertFalse(isSideChat(SessionSummary("b", title = " Bot Chat ")))
        assertFalse(isSideChat(SessionSummary("c", source = "api_server")))
        assertFalse(isSideChat(SessionSummary("d", source = "bot_room")))
        assertTrue(isSideChat(SessionSummary("e", title = "Trip plans")))
        assertTrue(isSideChat(SessionSummary("f", title = "Bot Chat (2)")))
    }

    @Test
    fun aFoldedSectionStillShowsTheOpenChat() {
        val rows = listOf(SessionSummary("a"), SessionSummary("b"))
        assertEquals(listOf("b"), visibleSideChats(rows, collapsed = true, selectedId = "b").map { it.id })
        assertEquals(emptyList(), visibleSideChats(rows, collapsed = true, selectedId = null))
        assertEquals(rows, visibleSideChats(rows, collapsed = false, selectedId = null))
    }
}
