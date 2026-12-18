package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chat.ChatMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The chat emoji's moment and colour (chatnav4 item 6). */
class ChatNav4EmojiUiTest {
    @Test
    fun theEmojiWaitsForTheFirstRealExchange() {
        val hi = ChatMessage.User("u0", "hi")
        val hello = ChatMessage.Assistant("a0", "Hello!")
        val ask = ChatMessage.User("u1", "Plan two easy days in Kyoto")
        assertNull(firstRealExchange(listOf(hi, hello, ask)))
        assertNull(firstRealExchange(listOf(hi, hello, ask, ChatMessage.Assistant("a1", "Day one", streaming = true))))
        assertEquals("Plan two easy days in Kyoto" to "Day one", firstRealExchange(listOf(hi, hello, ask, ChatMessage.Assistant("a1", "Day one"))))
    }

    @Test
    fun aChatKeepsItsEmojiColour() {
        assertEquals(chatEmojiTintIndex("chat-1"), chatEmojiTintIndex("chat-1"))
        assertTrue((0 until 50).map { chatEmojiTintIndex("chat-$it") }.toSet().size > 3)
    }
}
