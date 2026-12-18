package dev.hermeskotlin.android.car4

import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.HistoryMessage
import dev.hermeskotlin.wearlink.HistoryPage
import dev.hermeskotlin.wearlink.HistoryRequest
import dev.hermeskotlin.wearlink.ReplyPhase
import dev.hermeskotlin.wearlink.ReplyUpdate
import dev.hermeskotlin.wearlink.WatchAsk
import dev.hermeskotlin.wearlink.WatchBot
import dev.hermeskotlin.wearlink.WatchChat
import dev.hermeskotlin.wearlink.WatchScope
import dev.hermeskotlin.wearlink.WearJson
import dev.hermeskotlin.wearlink.WearPaths
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class Car4HermesTest {
    private val scope = WatchScope("https://gateway.fixture.example", "work")

    private class FakeRelay : Car4Relay {
        val chatRequests = mutableListOf<String>()
        val histories = mutableListOf<HistoryRequest>()
        val asks = mutableListOf<Pair<WatchAsk, ByteArray?>>()
        val stops = mutableListOf<String>()
        override val busy = MutableStateFlow(false)
        override fun chats(requestId: String) { chatRequests += requestId }
        override fun history(request: HistoryRequest) { histories += request }
        override fun ask(ask: WatchAsk, recording: ByteArray?) { asks += ask to recording }
        override fun stop(askId: String) { stops += askId }
    }

    private class FakeSpeaker : Car4Speaker {
        val said = mutableListOf<Pair<WatchScope?, String>>()
        var stops = 0
        override val speaking = MutableStateFlow(false)
        override fun speak(scope: WatchScope?, text: String) { said += scope to text }
        override fun stop() { stops++ }
    }

    private class FakeJobs(var result: Result<List<Car4Job>>) : Car4JobSource {
        val ran = mutableListOf<String>()
        override suspend fun jobs() = result
        override suspend fun run(job: Car4Job): Boolean { ran += job.id; return true }
    }

    private val relay = FakeRelay()
    private val speaker = FakeSpeaker()
    private val outbox = Car4Outbox()
    private val jobs = FakeJobs(Result.success(emptyList()))
    private var ids = 0

    @After
    fun reset() = Car4Presence.reset()

    private fun TestScope.hermes(): Car4Hermes {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val child = kotlinx.coroutines.CoroutineScope(dispatcher)
        return Car4Hermes(relay, outbox, speaker, jobs, child, moreInChat = { "More in the chat." }, newId = { "id-${++ids}" })
            .also { it.start() }
            .also { created = child }
    }

    private var created: kotlinx.coroutines.CoroutineScope? = null

    @After
    fun stopScope() {
        created?.cancel()
    }

    private suspend fun tell(path: String, bytes: ByteArray) = outbox.send(Car4Outbox.NODE, path, bytes)

    @Test
    fun theChatListIsTheAnswerToItsOwnRequestNewestFirst() = runTest {
        val hermes = hermes()
        hermes.refreshChats()
        assertTrue(hermes.chats.value.loading)
        // An answer to another request (a watch's, an older one) changes nothing.
        tell(WearPaths.CHATS, WearJson.encode(ChatList(listOf(WatchChat("old", "Old")), requestId = "other")))
        assertTrue(hermes.chats.value.chats.isEmpty())

        tell(WearPaths.CHATS, WearJson.encode(ChatList(
            chats = listOf(WatchChat("a", "Groceries", activityAt = 10.0), WatchChat("b", "Trip plans", activityAt = 30.0)),
            bots = listOf(WatchBot("helper", "Helper", activityAt = 20.0)),
            requestId = relay.chatRequests.single(),
            scope = scope,
        )))
        val chats = hermes.chats.value
        assertFalse(chats.loading)
        assertEquals(listOf("Trip plans", "Helper", "Groceries"), chats.chats.map { it.title })
        assertEquals("helper", chats.chats[1].botProfile)
    }

    @Test
    fun aListThatFailedSaysWhy() = runTest {
        val hermes = hermes()
        hermes.refreshChats()
        tell(WearPaths.CHATS, WearJson.encode(ChatList(error = "Sign in first.", requestId = relay.chatRequests.single())))
        assertEquals("Sign in first.", hermes.chats.value.error)
    }

    private suspend fun listed(hermes: Car4Hermes) {
        hermes.refreshChats()
        tell(WearPaths.CHATS, WearJson.encode(ChatList(listOf(WatchChat("a", "Trip plans")), bots = listOf(WatchBot("helper", "Helper")),
            requestId = relay.chatRequests.last(), scope = scope)))
    }

    @Test
    fun anOpenedChatShowsItsLatestFiveMessages() = runTest {
        val hermes = hermes()
        listed(hermes)
        val chat = hermes.chats.value.chats.first { it.id == "a" }
        hermes.open(chat)
        val request = relay.histories.single()
        assertEquals("a", request.chatId)
        assertEquals(scope, request.scope)
        assertTrue(hermes.thread.value!!.loading)

        val rows = (1..7).map { HistoryMessage("m$it", if (it % 2 == 1) "user" else "assistant", "**Line $it**") } +
            HistoryMessage("tool", "tool", "ignored")
        tell(WearPaths.HISTORY, WearJson.encode(HistoryPage(request, chatId = "a", messages = rows)))
        val thread = hermes.thread.value!!
        assertFalse(thread.loading)
        assertEquals(listOf("Line 3", "Line 4", "Line 5", "Line 6", "Line 7"), thread.lines.map { it.text })
        assertTrue(thread.lines.first().fromUser)
    }

    @Test
    fun aBotIsReadAndAskedInItsOwnProfile() = runTest {
        val hermes = hermes()
        listed(hermes)
        val bot = hermes.chats.value.chats.first { it.botProfile != null }
        hermes.open(bot)
        assertEquals(WatchScope(scope.gateway, "helper"), relay.histories.single().scope)
        hermes.ask("How's the build?", bot)
        val ask = relay.asks.single().first
        assertEquals("helper", ask.botProfile)
        assertEquals("helper", ask.scope?.profile)
        assertFalse(ask.speak)
    }

    @Test
    fun withoutAListTheChatSaysToSignIn() = runTest {
        val hermes = hermes()
        hermes.open(Car4Chat("a", "Trip plans"))
        assertEquals(Car4Hermes.SIGNED_OUT, hermes.thread.value!!.error)
        assertTrue(relay.histories.isEmpty())
    }

    @Test
    fun aReplyIsReadAloudShortOnceAndTheCarGoesOnInItsChat() = runTest {
        val hermes = hermes()
        hermes.ask("What's the weather?", null)
        val ask = relay.asks.single().first
        assertNull(ask.chatId)
        assertEquals(ReplyPhase.Sending, hermes.turn.value!!.phase)
        assertEquals("What's the weather?", hermes.turn.value!!.heard)

        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate(ask.id, ReplyPhase.Working, seq = 1, chatId = "new-chat", title = "Weather", scope = scope)))
        assertEquals(ReplyPhase.Working, hermes.turn.value!!.phase)
        assertEquals("new-chat", hermes.currentChat?.id)

        val long = (1..40).joinToString(" ") { "Sentence number $it is here." }
        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate(ask.id, ReplyPhase.Done, seq = 2, chatId = "new-chat", text = long, scope = scope)))
        // A late update of the same request never undoes the newer one.
        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate(ask.id, ReplyPhase.Working, seq = 1, chatId = "new-chat", scope = scope)))
        assertEquals(ReplyPhase.Done, hermes.turn.value!!.phase)
        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate(ask.id, ReplyPhase.Done, seq = 3, chatId = "new-chat", text = long, scope = scope)))

        val (spokenScope, spoken) = speaker.said.single()
        assertEquals(scope, spokenScope)
        assertTrue(spoken.length <= Car4Text.SPOKEN_CHARS + 20, spoken)
        assertTrue(spoken.endsWith("More in the chat."))

        // The next request goes on in that chat.
        hermes.ask("And tomorrow?")
        assertEquals("new-chat", relay.asks.last().first.chatId)
        hermes.newChat()
        hermes.ask("Something else")
        assertNull(relay.asks.last().first.chatId)
    }

    @Test
    fun anotherRequestsRepliesAreNotTheCars() = runTest {
        val hermes = hermes()
        hermes.ask("Hello", null)
        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate("someone-else", ReplyPhase.Done, text = "Not yours", scope = scope)))
        assertEquals(ReplyPhase.Sending, hermes.turn.value!!.phase)
        assertTrue(speaker.said.isEmpty())
    }

    @Test
    fun aSpokenRequestGoesAsAWavAndIsWrittenDownByTheGateway() = runTest {
        val hermes = hermes()
        val wav = Car4Wav.of(ByteArray(320), 16_000)
        hermes.askSpoken(wav, Car4Chat("a", "Trip plans"))
        val (ask, recording) = relay.asks.single()
        assertEquals("audio/wav", ask.audioType)
        assertEquals("a", ask.chatId)
        assertTrue(recording.contentEquals(wav))
        assertEquals(ReplyPhase.Transcribing, hermes.turn.value!!.phase)
        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate(ask.id, ReplyPhase.Working, seq = 1, heard = "Book a table", chatId = "a")))
        assertEquals("Book a table", hermes.turn.value!!.heard)
    }

    @Test
    fun stopEndsTheRequestAndItsVoice() = runTest {
        val hermes = hermes()
        hermes.ask("Hello", null)
        val before = speaker.stops
        hermes.stop()
        assertEquals(listOf(relay.asks.single().first.id), relay.stops)
        assertEquals(before + 1, speaker.stops)
    }

    @Test
    fun aDoneReplyInTheOpenChatReadsItAgain() = runTest {
        val hermes = hermes()
        listed(hermes)
        val chat = hermes.chats.value.chats.first { it.id == "a" }
        hermes.open(chat)
        hermes.ask("Next stop?", chat)
        val ask = relay.asks.single().first
        tell(WearPaths.REPLY, WearJson.encode(ReplyUpdate(ask.id, ReplyPhase.Done, seq = 1, chatId = "a", text = "Fuel.", scope = scope)))
        assertEquals(2, relay.histories.size)
    }

    @Test
    fun jobsAreListedAndOnlyRunWhenAsked() = runTest {
        val job = Car4Job("j1", "Morning brief", "every day at 07:00", paused = false, enabled = true)
        jobs.result = Result.success(listOf(job))
        val hermes = hermes()
        hermes.refreshJobs()
        runCurrent()
        assertEquals(listOf(job), hermes.jobs.value.jobs)
        assertTrue(jobs.ran.isEmpty())
        assertTrue(hermes.runJob(job))
        assertEquals(listOf("j1"), jobs.ran)
    }

    @Test
    fun jobsThatCouldntBeReadSayWhy() = runTest {
        jobs.result = Result.failure(IllegalStateException("Gateway unreachable."))
        val hermes = hermes()
        hermes.refreshJobs()
        runCurrent()
        assertEquals("Gateway unreachable.", hermes.jobs.value.error)
        assertFalse(hermes.jobs.value.loading)
    }

    @Test
    fun theCarsRequestKeepsTheAppBusy() = runTest {
        hermes()
        assertFalse(Car4Presence.asking.value)
        relay.busy.value = true
        assertTrue(Car4Presence.asking.value)
        relay.busy.value = false
        speaker.speaking.value = true
        assertTrue(Car4Presence.asking.value)
        speaker.speaking.value = false
        assertFalse(Car4Presence.asking.value)
    }
}
