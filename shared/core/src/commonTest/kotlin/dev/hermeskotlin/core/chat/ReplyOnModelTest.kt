package dev.hermeskotlin.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReplyOnModelTest {

    private val chat = ChatState(
        messages = listOf(
            ChatMessage.User("u0", "standing", hidden = true),
            ChatMessage.User("u1", "first question"),
            ChatMessage.Assistant("a1", "first answer"),
            ChatMessage.User("u2", "shown text", sentText = "second question"),
            ChatMessage.Assistant("a2", "second answer"),
        ),
    )

    @Test
    fun aRepliesQuestionAndTheChatBeforeItSeedTheComparison() {
        val (seed, question) = chat.compareSeed("a2")!!
        assertEquals("second question", question)
        assertEquals(listOf("user" to "first question", "assistant" to "first answer"), seed)
    }

    @Test
    fun theFirstReplyHasNoHistoryAndHiddenRowsAreLeftOut() {
        val (seed, question) = chat.compareSeed("a1")!!
        assertEquals("first question", question)
        assertEquals(emptyList(), seed)
    }

    @Test
    fun theHistoryKeepsTheNewestWithinItsBudget() {
        val (seed, _) = chat.compareSeed("a2", maxChars = 14)!!
        assertEquals(listOf("assistant" to "first answer"), seed)
    }

    @Test
    fun aUserRowOrUnknownKeyHasNoSeed() {
        assertNull(chat.compareSeed("u2"))
        assertNull(chat.compareSeed("nope"))
        assertNull(ChatState(messages = listOf(ChatMessage.Assistant("a", "hi"))).compareSeed("a"))
    }
}
