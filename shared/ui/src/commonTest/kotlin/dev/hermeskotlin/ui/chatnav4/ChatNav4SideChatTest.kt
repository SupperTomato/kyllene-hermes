package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chatnav4.SideChatLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Side chats' linking (chatnav4 item 7). */
class ChatNav4SideChatTest {
    @Test
    fun aSideChatIsLinkedOnceItsNewChatExists() {
        val start = SideChatStart("parent", "Trip", "Day one", known = setOf("parent", "other"))
        // The new chat, not sent yet: still waiting.
        assertEquals(start to null, sideChatOpened(start, null, now = 1))
        val (still, link) = sideChatOpened(start, "new", now = 7)
        assertNull(still)
        assertEquals("new" to SideChatLink("parent", "Trip", "Day one", 7), link)
        // Back to the parent, or on to a chat that already was: dropped, nothing linked.
        assertEquals(null to null, sideChatOpened(start, "parent", now = 1))
        assertEquals(null to null, sideChatOpened(start, "other", now = 1))
        assertEquals(null to null, sideChatOpened(null, "new", now = 1))
    }
}
