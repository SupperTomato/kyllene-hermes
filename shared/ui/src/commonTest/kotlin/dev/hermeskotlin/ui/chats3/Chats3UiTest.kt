package dev.hermeskotlin.ui.chats3

import dev.hermeskotlin.core.sessions.ChatFolderBook
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.ui.sessions.ChatListLens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Chats3UiTest {

    @Test
    fun tagsAreCountedMostFirstAndFilterTheList() {
        val chats = listOf(
            SessionSummary("a", title = "Router #home #net"),
            SessionSummary("b", title = "Taxes #home"),
            SessionSummary("c", title = "No tags"),
        )
        assertEquals(listOf("home" to 2, "net" to 1), chats3TagCounts(chats))
        val lens = ChatListLens(tag = "home")
        assertTrue(lens.active)
        assertEquals(listOf("a", "b"), chats.filter { lens.keeps(it, ChatFolderBook()) }.map { it.id })
        assertFalse(ChatListLens().active)
    }

    @Test
    fun aTagKeepsItsColourAndTheRailItsLetter() {
        assertEquals(tagColour("Work"), tagColour("work"))
        assertEquals("R", railInitial("  router fix"))
        assertEquals("7", railInitial("#7 things"))
        assertEquals("•", railInitial("!!!"))
    }

    @Test
    fun aChatOfAnotherProfileOpensInThatProfile() {
        val here = mutableListOf<String>()
        val elsewhere = mutableListOf<Pair<String, String>>()
        val opener = Chats3Opener("default", openHere = { here += it.id }, openInProfile = { bot, id, _ -> elsewhere += bot.name to id })
        opener.open("default", SessionSummary("s1"))
        opener.open(null, SessionSummary("s2"))
        opener.open("coder", SessionSummary("s3"))
        assertEquals(listOf("s1", "s2"), here)
        assertEquals(listOf("coder" to "s3"), elsewhere)
    }
}
