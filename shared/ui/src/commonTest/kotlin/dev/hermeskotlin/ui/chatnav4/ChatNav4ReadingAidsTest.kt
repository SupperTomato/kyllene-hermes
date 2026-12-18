package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.settings.ChatNav4Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sticky prompt's and the timeline rail's rules (chatnav4 items 2 and 3). */
class ChatNav4ReadingAidsTest {
    private fun user(key: String, text: String = "Question $key", hidden: Boolean = false) = ChatMessage.User(key, text, hidden = hidden)
    private fun reply(key: String) = ChatMessage.Assistant(key, "A long answer $key")

    private val chat = listOf(user("u1"), reply("a1"), reply("a1b"), user("u2"), reply("a2"))

    @Test
    fun theReplyOnTopShowsThePromptItAnswers() {
        assertEquals(0, stickyPromptIndex(chat, firstVisible = 1))
        assertEquals(0, stickyPromptIndex(chat, firstVisible = 2))
        assertEquals(3, stickyPromptIndex(chat, firstVisible = 4))
    }

    @Test
    fun aPromptOnScreenOrOnTopShowsNone() {
        assertNull(stickyPromptIndex(chat, firstVisible = 0))
        // The next prompt reaching the top takes over: it is on screen itself.
        assertNull(stickyPromptIndex(chat, firstVisible = 3))
        assertNull(stickyPromptIndex(emptyList(), firstVisible = 0))
        assertNull(stickyPromptIndex(chat, firstVisible = 9))
    }

    @Test
    fun aHiddenOrBlankPromptIsNotPinned() {
        assertNull(stickyPromptIndex(listOf(user("u", hidden = true), reply("a")), firstVisible = 1))
        assertNull(stickyPromptIndex(listOf(user("u", text = "  \n "), reply("a")), firstVisible = 1))
        assertNull(stickyPromptIndex(listOf(reply("a0"), reply("a")), firstVisible = 1))
    }

    @Test
    fun aPromptIsShownOnOneLineOfWords() {
        assertEquals("Plan two easy days in Kyoto", stickyPromptWords("  Plan two\n easy days\tin Kyoto \n"))
    }

    @Test
    fun withoutAFingerTheTicksAreEven() {
        assertEquals(0.125f, railTickFraction(0, 4, focus = null))
        assertEquals(0.875f, railTickFraction(3, 4, focus = null))
    }

    @Test
    fun ticksNearTheFingerSpreadApartAndFarOnesStay() {
        val count = 20
        val focus = railTickFraction(10, count, null)
        val below = railTickFraction(11, count, focus)
        val above = railTickFraction(9, count, focus)
        assertTrue(below > railTickFraction(11, count, null))
        assertTrue(above < railTickFraction(9, count, null))
        assertEquals(railTickFraction(0, count, null), railTickFraction(0, count, focus))
        // Never past the rail's ends, and still in order.
        val all = (0 until count).map { railTickFraction(it, count, focus) }
        assertEquals(all.sorted(), all)
        assertTrue(all.all { it in 0f..1f })
    }

    @Test
    fun theStickyPromptIsOffAndTheRailOnUntilChanged() {
        val defaults = ChatNav4Settings()
        assertFalse(defaults.recentsGestures)
        assertFalse(defaults.stickyPrompt)
        assertFalse(defaults.timelineRail, "the timeline rail stays off until it has run on the phone")
    }
}
