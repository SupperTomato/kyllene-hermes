package dev.hermeskotlin.core.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewChatLinksTest {

    @Test
    fun aLinkWithNothingToSayIsThePlainNewChat() {
        assertEquals(AppLink.NewChat, AppLink.parse("hermes://new-chat?"))
        assertEquals(AppLink.NewChat, AppLink.parse("hermes://new-chat?text=&send=1"))
        assertEquals(AppLink.NewChat, AppLink.parse("hermes://new-chat?text=%20%20"))
    }

    @Test
    fun textProfileTitleAndSendAreReadDecoded() {
        assertEquals(
            AppLink.NewChatWith("Wie spät ist es? 50% & mehr", "work", "Daily plan", send = true),
            AppLink.parse("hermes://new-chat?text=Wie%20sp%C3%A4t%20ist%20es%3F%2050%25%20%26%20mehr&profile=work&title=Daily%20plan&send=1"),
        )
        // The desktop's own scheme reads the same; `+` stays as written, as Conduit's link reads it.
        assertEquals(AppLink.NewChatWith("2+2", null, null, send = false), AppLink.parse("herald://new-chat?text=2+2"))
    }

    @Test
    fun sendIsOnlyOneOrTrue() {
        assertEquals(true, (AppLink.parse("hermes://new-chat?text=hi&send=true") as AppLink.NewChatWith).send)
        assertEquals(false, (AppLink.parse("hermes://new-chat?text=hi&send=0") as AppLink.NewChatWith).send)
        assertEquals(false, (AppLink.parse("hermes://new-chat?text=hi&send=yes") as AppLink.NewChatWith).send)
    }

    @Test
    fun aTitleIsOneLineAndShort() {
        val link = AppLink.parse("hermes://new-chat?title=" + "a%0Ab".padEnd(200, 'c')) as AppLink.NewChatWith
        assertTrue(link.title!!.startsWith("a b"))
        assertEquals(NewChatLinks.MAX_TITLE, link.title.length)
    }

    @Test
    fun aProfileThatIsntAPlainNameDropsTheLink() {
        assertNull(AppLink.parse("hermes://new-chat?text=hi&profile=..%2F..%2Fetc"))
        assertNull(AppLink.parse("hermes://new-chat?text=hi&profile=a%20b"))
        assertEquals("my-bot_2", (AppLink.parse("hermes://new-chat?profile=my-bot_2") as AppLink.NewChatWith).profile)
    }

    @Test
    fun theFirstOfEachValueCountsAndUnknownOnesAreIgnored() {
        assertEquals(
            AppLink.NewChatWith("one", null, null, send = false),
            AppLink.parse("hermes://new-chat?from=nfc&text=one&text=two#frag"),
        )
    }

    @Test
    fun onlyShortTextAsksToSend() {
        assertTrue(NewChatLinks.asksToSend(AppLink.NewChatWith("hello", null, null, send = true)))
        assertFalse(NewChatLinks.asksToSend(AppLink.NewChatWith("hello", null, null, send = false)))
        // Too long to show whole: it waits in the composer instead.
        assertFalse(NewChatLinks.asksToSend(AppLink.NewChatWith("x".repeat(NewChatLinks.MAX_CONFIRMED + 1), null, null, send = true)))
    }

    @Test
    fun followingALinkWithTextOpensANewChatWithItInTheComposer() {
        val links = ChatLinks()
        links.follow(AppLink.NewChatWith("Plan my day", "work", "Plans", send = false))
        val pending = links.pending.value!!
        assertNull(pending.storedSessionId)
        assertEquals("Plan my day", pending.draft?.text)
        assertEquals(DraftStart.Typing, pending.draft?.start)
        assertEquals("work", pending.profile)
        assertEquals("Plans", pending.title)
        assertFalse(pending.confirmSend)
        assertFalse(pending.chooseTarget)
    }

    @Test
    fun aLinkAskingToSendNeverStartsASendItself() {
        val links = ChatLinks()
        links.follow(AppLink.NewChatWith("Turn off the lights", null, null, send = true))
        val pending = links.pending.value!!
        assertTrue(pending.confirmSend)
        // The draft only fills the composer; a send waits for the user's Send.
        assertEquals(DraftStart.Typing, pending.draft?.start)
    }

    @Test
    fun aLinkWithOnlyATitleOpensAnEmptyChat() {
        val links = ChatLinks()
        links.follow(AppLink.NewChatWith("", null, "Groceries", send = true))
        val pending = links.pending.value!!
        assertNull(pending.draft?.text)
        assertNull(pending.draft?.start)
        assertFalse(pending.confirmSend)
    }
}
