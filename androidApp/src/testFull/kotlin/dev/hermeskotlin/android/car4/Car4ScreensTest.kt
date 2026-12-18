package dev.hermeskotlin.android.car4

import android.app.Application
import androidx.car.app.HandshakeInfo
import androidx.car.app.OnDoneCallback
import androidx.car.app.messaging.model.ConversationItem
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.testing.TestCarContext
import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.HistoryMessage
import dev.hermeskotlin.wearlink.HistoryPage
import dev.hermeskotlin.wearlink.HistoryRequest
import dev.hermeskotlin.wearlink.WatchAsk
import dev.hermeskotlin.wearlink.WatchChat
import dev.hermeskotlin.wearlink.WatchScope
import dev.hermeskotlin.wearlink.WearJson
import dev.hermeskotlin.wearlink.WearPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class Car4ScreensTest {
    private val app = RuntimeEnvironment.getApplication()
    private val scope = WatchScope("https://gateway.fixture.example", null)

    private class Relay : Car4Relay {
        val chats = mutableListOf<String>()
        val histories = mutableListOf<HistoryRequest>()
        val asks = mutableListOf<WatchAsk>()
        override val busy = MutableStateFlow(false)
        override fun chats(requestId: String) { chats += requestId }
        override fun history(request: HistoryRequest) { histories += request }
        override fun ask(ask: WatchAsk, recording: ByteArray?) { asks += ask }
        override fun stop(askId: String) = Unit
    }

    private class Speaker : Car4Speaker {
        override val speaking = MutableStateFlow(false)
        override fun speak(scope: WatchScope?, text: String) = Unit
        override fun stop() = Unit
    }

    private val relay = Relay()
    private val outbox = Car4Outbox()
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val hermes = Car4Hermes(relay, outbox, Speaker(), work, moreInChat = { "More in the chat." }).also { it.start() }

    @After
    fun stop() {
        work.cancel()
        Car4Presence.reset()
    }

    private fun car(api: Int): TestCarContext = TestCarContext.createCarContext(app).also {
        it.updateHandshakeInfo(HandshakeInfo("com.fixture.host", api))
    }

    private fun rows(template: ListTemplate): List<String> =
        template.singleList!!.items.map { (it as Row).title.toString() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun listed() = runBlocking {
        outbox.send(Car4Outbox.NODE, WearPaths.CHATS, WearJson.encode(ChatList(
            listOf(WatchChat("a", "Trip plans", activityAt = 20.0), WatchChat("b", "Groceries", activityAt = 10.0)),
            requestId = relay.chats.last(), scope = scope,
        )))
    }

    private fun opened(lines: Int): Car4Chat {
        hermes.refreshChats()
        listed()
        val chat = hermes.chats.value.chats.first()
        hermes.open(chat)
        val request = relay.histories.last()
        runBlocking {
            outbox.send(Car4Outbox.NODE, WearPaths.HISTORY, WearJson.encode(HistoryPage(request, chatId = chat.id,
                messages = (1..lines).map { HistoryMessage("m$it", if (it % 2 == 1) "user" else "assistant", "Message $it") })))
        }
        return chat
    }

    @Test
    fun theHomeHasChatsAndCall() {
        val template = Car4HomeScreen(car(7), hermes).onGetTemplate() as ListTemplate
        assertEquals(listOf("Chats", "Call Hermes"), rows(template))
    }

    @Test
    fun chatsLoadThenList() {
        val screen = Car4ChatsScreen(car(7), hermes)
        assertTrue((screen.onGetTemplate() as ListTemplate).isLoading)
        listed()
        assertEquals(listOf("Trip plans", "Groceries"), rows(screen.onGetTemplate() as ListTemplate))
    }

    @Test
    fun aChatIsAConversationTheCarReadsAndAnswers() {
        val chat = opened(lines = 7)
        val template = Car4ConversationScreen(car(7), hermes, chat).onGetTemplate() as ListTemplate
        val item = template.singleList!!.items.single() as ConversationItem
        assertEquals("Trip plans", item.title.toString())
        assertEquals((3..7).map { "Message $it" }, item.messages.map { it.body.toString() })

        // A reply dictated in the car goes to that chat.
        item.conversationCallbackDelegate.sendTextReply("Add fuel stop", object : OnDoneCallback {})
        idle()
        assertEquals("Add fuel stop", relay.asks.single().text)
        assertEquals("a", relay.asks.single().chatId)
    }

    @Test
    fun anOlderCarShowsTheLatestMessagesWithReadAloud() {
        val chat = opened(lines = 4)
        val template = Car4ConversationScreen(car(6), hermes, chat).onGetTemplate() as PaneTemplate
        val shown = template.pane.rows.map { it.texts.single().toString() }
        assertEquals(listOf("Message 2", "Message 3", "Message 4"), shown)
        assertEquals(listOf("Read aloud"), template.pane.actions.map { it.title.toString() })
    }
}
