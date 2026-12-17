package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.settings.ChatSwipeAction
import dev.hermeskotlin.ui.sessions.OtherChat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Where a left swipe in a chat goes, and when it goes through. */
class ChatSwipeTest {
    private val waiting = OtherChat("s2", "Release notes", unread = true)

    @Test
    fun theSwipeOffersWhatTheSettingSaysWhenThereIsSomewhereToGo() {
        assertEquals(ChatSwipeDestination.Next(waiting), chatSwipeDestination(ChatSwipeAction.NextUnread, { waiting }, null))
        // Nothing waiting: nowhere to swipe to.
        assertNull(chatSwipeDestination(ChatSwipeAction.NextUnread, { null }, {}))
        assertNull(chatSwipeDestination(ChatSwipeAction.NextUnread, null, {}))
        assertEquals(ChatSwipeDestination.New, chatSwipeDestination(ChatSwipeAction.NewChat, { waiting }, {}))
        // Already on an untouched new chat.
        assertNull(chatSwipeDestination(ChatSwipeAction.NewChat, { waiting }, null))
        assertNull(chatSwipeDestination(ChatSwipeAction.DoNothing, { waiting }, {}))
    }

    @Test
    fun aSwipeGoesThroughPastAThirdOfTheChat() {
        assertTrue(shouldCommitChatSwipe(180f, 400f))
        assertFalse(shouldCommitChatSwipe(100f, 400f))
        assertFalse(shouldCommitChatSwipe(0f, 0f))
    }
}
