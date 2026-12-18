package dev.hermeskotlin.android.car4

import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.ReplyPhase
import dev.hermeskotlin.wearlink.ReplyUpdate
import dev.hermeskotlin.wearlink.WearJson
import dev.hermeskotlin.wearlink.WearPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Car4BasicsTest {
    @After
    fun reset() = Car4Presence.reset()

    @Test
    fun aShortReplyIsSaidWhole() {
        assertEquals("Leave at nine.", Car4Text.spoken("**Leave at nine.**", "More in the chat."))
    }

    @Test
    fun aLongReplyStopsAfterASentenceAndPointsToTheChat() {
        val reply = (1..30).joinToString(" ") { "This is sentence $it of the reply." }
        val spoken = Car4Text.spoken(reply, "More in the chat.")
        assertTrue(spoken.endsWith("of the reply. More in the chat."), spoken)
        assertTrue(spoken.length <= Car4Text.SPOKEN_CHARS + 18, spoken)
    }

    @Test
    fun codeAndLinksAreNotReadOut() {
        val spoken = Car4Text.spoken("Run it:\n```\nrm -rf build\n```\nSee [the docs](https://docs.fixture.example).", "More.")
        assertFalse("rm -rf" in spoken, spoken)
        assertFalse("https" in spoken, spoken)
    }

    @Test
    fun aRunWithoutSentencesIsCutAtASpace() {
        val text = "word ".repeat(200).trim()
        val cut = Car4Text.cut(text, 50)
        assertTrue(cut.endsWith("…"))
        assertTrue(cut.length <= 51)
        assertFalse(cut.removeSuffix("…").endsWith(" "))
    }

    @Test
    fun titlesFallBackAndStayShort() {
        assertEquals("Untitled", Car4Text.title("  ", "Untitled"))
        assertTrue(Car4Text.title("x".repeat(200), "Untitled").length <= Car4Text.TITLE_CHARS + 1)
        assertNull(Car4Text.shown("   "))
    }

    @Test
    fun theOutboxAnswersOnlyTheCar(): Unit = runBlocking {
        val outbox = Car4Outbox()
        assertFalse(outbox.send("watch-node", WearPaths.CHATS, WearJson.encode(ChatList(requestId = "r"))))
        assertNull(outbox.chats.value)
        assertTrue(outbox.send(Car4Outbox.NODE, WearPaths.CHATS, WearJson.encode(ChatList(requestId = "r"))))
        assertEquals("r", outbox.chats.value?.requestId)
        // What else a watch is sent is taken and dropped; undecodable bytes change nothing.
        assertTrue(outbox.stream(Car4Outbox.NODE, WearPaths.speechPath("a", 0, 1, "audio/mpeg"), ByteArray(8)))
        assertTrue(outbox.send(Car4Outbox.NODE, WearPaths.REPLY, "not json".encodeToByteArray()))
        assertNull(outbox.reply.value)
    }

    @Test
    fun aNewRequestsUpdateReplacesAnOlderOnesWhateverItsCount(): Unit = runBlocking {
        val outbox = Car4Outbox()
        outbox.send(Car4Outbox.NODE, WearPaths.REPLY, WearJson.encode(ReplyUpdate("a", ReplyPhase.Done, seq = 9)))
        outbox.send(Car4Outbox.NODE, WearPaths.REPLY, WearJson.encode(ReplyUpdate("b", ReplyPhase.Sending, seq = 1)))
        assertEquals("b", outbox.reply.value?.askId)
    }

    @Test
    fun theCarKeepsTheSocketAwakeWhileItsScreensAreOpen(): Unit = runBlocking {
        val watch = MutableStateFlow(false)
        val busy = Car4Presence.orBusy(watch)
        assertFalse(busy.first())
        Car4Presence.screenOpened()
        assertTrue(busy.first())
        Car4Presence.screenOpened()
        Car4Presence.screenClosed()
        assertTrue(busy.first())
        Car4Presence.screenClosed()
        Car4Presence.screenClosed()
        assertFalse(busy.first())
        watch.value = true
        assertTrue(busy.first())
        watch.value = false
        Car4Presence.asking(true)
        assertTrue(busy.first())
    }
}
