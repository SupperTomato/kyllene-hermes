package dev.hermeskotlin.ui.rooms

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.media.MediaApi
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rooms.ROOM_FOLLOW_UP_MARK
import dev.hermeskotlin.core.rooms.Room
import dev.hermeskotlin.core.rooms.RoomLine
import dev.hermeskotlin.core.rooms.RoomSeenStore
import dev.hermeskotlin.core.rooms.RoomsApi
import dev.hermeskotlin.core.rooms.RoomsBotsNote
import dev.hermeskotlin.core.rpc.RpcTransport
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.ui.inbox.words
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.roomsbots_members_busy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RoomsBotsRoomTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val gateway = SavedGateway("https://hermes.example.ts.net")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    /**
     * A ready gateway socket answering with [answer]: a result, or an error when it starts with `!` (`!reason|words`
     * carries a `data.reason`). The `groups.*` requests are kept.
     */
    private class BotsRoomSocket(private val scope: CoroutineScope, private val answer: (String, JsonObject) -> String) : RpcTransport {
        private val inbound = Channel<String>(Channel.UNLIMITED).apply {
            trySend("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","payload":{}}}""")
        }
        val requests = mutableListOf<Pair<String, JsonObject>>()
        override val incoming: Flow<String> = inbound.receiveAsFlow()

        override suspend fun send(text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
            val id = message["id"] ?: return
            val method = message["method"]?.jsonPrimitive?.content ?: return
            val params = message["params"]?.jsonObject ?: JsonObject(emptyMap())
            if (method.startsWith("groups.")) requests += method to params
            scope.launch {
                val reply = answer(method, params).replace("\n", " ")
                inbound.send(
                    if (reply.startsWith("!")) {
                        val (reason, words) = reply.drop(1).split("|", limit = 2).let { if (it.size == 2) it[0] to it[1] else null to it[0] }
                        val data = reason?.let { ""","data":{"reason":"$it"}""" }.orEmpty()
                        """{"jsonrpc":"2.0","id":$id,"error":{"code":4129,"message":"$words"$data}}"""
                    } else """{"jsonrpc":"2.0","id":$id,"result":$reply}""",
                )
            }
        }

        override suspend fun close(code: Short, reason: String) {
            inbound.close()
        }

        fun sent(method: String): List<JsonObject> = requests.filter { it.first == method }.map { it.second }
    }

    private suspend fun viewModel(socket: BotsRoomSocket): RoomsViewModel {
        val config = MockEngineConfig()
        config.dispatcher = dispatcher
        config.addHandler { respond("""{"ticket":"T","ttl_seconds":30}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val client = createHttpClient(MockEngine(config), cookies)
        val connection = GatewayConnection(AuthApi(client, cookies), { _, _ -> socket }, CoroutineScope(dispatcher))
        connection.start(gateway.gatewayUrl)
        connection.state.first { it is ConnectionState.Connected }
        return RoomsViewModel(RoomsApi(connection), connection, RoomSeenStore(InMemoryKeyValueStore()), SessionsApi(client), MediaApi(client))
    }

    private val members = """[{"member_id":"m-ada","profile":"ada","handle":"ada","display_name":"Ada"},{"member_id":"m-bob","profile":"bob","handle":"bob","display_name":"Bob"}]"""

    /** The room's log as the gateway holds it; tests add to it. */
    private val log = mutableListOf<String>()

    private fun userEvent(seq: Int, text: String) =
        """{"room_id":"a","seq":$seq,"event_id":"u$seq","kind":"message.user","actor":{"kind":"user","id":"desktop"},"payload":{"text":"$text","thread_id":"main"}}"""

    private fun botEvent(seq: Int, member: String, text: String, discussion: String) =
        """{"room_id":"a","seq":$seq,"event_id":"e$seq","kind":"message.member","actor":{"kind":"member","id":"$member"},"payload":{"member_id":"$member","text":"$text","discussion_event_id":"$discussion"}}"""

    private fun activity(seq: Int, discussion: String, status: String) =
        """{"room_id":"a","seq":$seq,"event_id":"e$seq","kind":"room.activity","actor":{"kind":"gateway","id":"g"},"payload":{"status":"$status","discussion_event_id":"$discussion","thread_id":"main","reason_code":"x"}}"""

    private fun answer(method: String, params: JsonObject, extraMethods: String = ""): String {
        val since = params["since_seq"]?.jsonPrimitive?.int ?: 0
        return when (method) {
            "groups.capabilities" -> """{"driver":true,"methods":["groups.send","groups.continue","groups.context","groups.members.update"$extraMethods]}"""
            "groups.list" -> """{"rooms":[]}"""
            "groups.state" -> """{"room":{"room_id":"a","name":"A","members":$members,"latest_seq":${log.size},"revision":3},
                "context":{"purpose":"","notes":"","routing":"everyone","lead_member_id":""}}"""
            "groups.log" -> {
                val page = log.drop(since)
                """{"events":[${page.joinToString(",")}],"cursor":${log.size},"latest_seq":${log.size},"has_more":false}"""
            }
            "groups.send" -> {
                val text = params["payload"]!!.jsonObject["text"]!!.jsonPrimitive.content
                val event = userEvent(log.size + 1, text.replace("\"", "'"))
                log += event
                """{"event":$event}"""
            }
            else -> "{}"
        }
    }

    private suspend fun opened(vm: RoomsViewModel): RoomsViewModel = vm.apply {
        bind(gateway.gatewayUrl); setVisible(true)
        state.first { !it.loading }
        open(Room(roomId = "a", name = "A"))
        opened.first { it?.loading == false }
    }

    @Test
    fun aMentionLeftUnansweredIsFollowedUpOnlyWithRoundsOnAndOnlyForWhatSettlesWhileOpen() = runTest(dispatcher) {
        // History: settled before the room opened, never followed up.
        log += listOf(userEvent(1, "Plan"), botEvent(2, "m-ada", "@bob dates?", "u1"), activity(3, "u1", "settled"))
        val socket = BotsRoomSocket(CoroutineScope(dispatcher)) { m, p -> answer(m, p) }
        val vm = opened(viewModel(socket))
        try {
            assertEquals(1, vm.opened.value!!.extras.maxRounds)
            // Off: a new settled discussion posts nothing.
            log += listOf(userEvent(4, "Again"), botEvent(5, "m-ada", "@bob still there?", "u4"), activity(6, "u4", "settled"))
            advanceTimeBy(10_001); runCurrent()
            assertTrue(socket.sent("groups.send").isEmpty())
            // On (3 rounds): the next one is followed up once, marked, addressed to the bot that didn't answer.
            vm.roomsBots.setMaxRounds(3)
            assertEquals(3, vm.opened.value!!.extras.maxRounds)
            log += listOf(userEvent(7, "Third"), botEvent(8, "m-ada", "@bob what dates?", "u7"), activity(9, "u7", "settled"))
            advanceTimeBy(10_001); runCurrent()
            val posted = socket.sent("groups.send").single()["payload"]!!.jsonObject["text"]!!.jsonPrimitive.content
            assertTrue(posted.startsWith(ROOM_FOLLOW_UP_MARK) && "@bob" in posted && "[bot round 2/3]" in posted, posted)
            advanceTimeBy(10_001); runCurrent()
            assertEquals(1, socket.sent("groups.send").size)
            // The follow-up shows as a notice, and the room says which round it's in.
            assertTrue(vm.opened.value!!.lines.any { it is RoomLine.System && it.note is RoomsBotsNote.AutoFollowUp })
            assertEquals(2, vm.opened.value!!.extras.round)
            // Stop: what settles next isn't followed up.
            vm.stop()
            val next = log.size + 1
            log += listOf(userEvent(next, "From another app"), botEvent(next + 1, "m-ada", "@bob hello?", "u$next"), activity(next + 2, "u$next", "settled"))
            advanceTimeBy(10_001); runCurrent()
            assertEquals(1, socket.sent("groups.send").size)
        } finally { vm.close(); vm.setVisible(false) }
    }

    @Test
    fun continueAsksForTheDiscussionPausedAtItsCap() = runTest(dispatcher) {
        log += listOf(userEvent(1, "Go"), botEvent(2, "m-ada", "hi", "u1"), activity(3, "u1", "bounded"))
        val socket = BotsRoomSocket(CoroutineScope(dispatcher)) { m, p -> answer(m, p) }
        val vm = opened(viewModel(socket))
        try {
            assertEquals("u1", vm.opened.value!!.extras.pausedDiscussion)
            assertTrue(vm.opened.value!!.extras.contextSupported)
            vm.roomsBots.continueDiscussion()
            runCurrent()
            assertEquals("u1", socket.sent("groups.continue").single()["discussion_event_id"]!!.jsonPrimitive.content)
        } finally { vm.close(); vm.setVisible(false) }
    }

    @Test
    fun aMemberChangeKeepsIdsSendsTheRevisionAndABusyRoomSaysStopFirst() = runTest(dispatcher) {
        var busy = false
        val socket = BotsRoomSocket(CoroutineScope(dispatcher)) { m, p ->
            if (m == "groups.members.update" && busy) "!room_membership_busy|Finish the current work first."
            else if (m == "groups.members.update") """{"room":{"room_id":"a","name":"A","members":[],"revision":4}}"""
            else answer(m, p)
        }
        val vm = opened(viewModel(socket))
        try {
            assertEquals("groups.members.update", vm.opened.value!!.extras.membersMethod)
            vm.roomsBots.updateMembers(listOf(Bot(name = "bob", displayName = "Bob"), Bot(name = "cy", displayName = "Cy")))
            runCurrent()
            val update = socket.sent("groups.members.update").single()
            assertEquals(3, update["expected_revision"]!!.jsonPrimitive.int)
            assertEquals(listOf("m-bob", "cy"), update["members"]!!.jsonArray.map { it.jsonObject["member_id"]!!.jsonPrimitive.contentOrNull })
            busy = true
            vm.roomsBots.updateMembers(listOf(Bot(name = "ada"), Bot(name = "cy")))
            runCurrent()
            assertEquals(words(Res.string.roomsbots_members_busy), vm.opened.value!!.notice)
            // Too few bots never goes out.
            vm.roomsBots.updateMembers(listOf(Bot(name = "cy")))
            runCurrent()
            assertEquals(2, socket.sent("groups.members.update").size)
        } finally { vm.close(); vm.setVisible(false) }
    }

    @Test
    fun withoutTheMethodsTheControlsStayHidden() = runTest(dispatcher) {
        val socket = BotsRoomSocket(CoroutineScope(dispatcher)) { m, p ->
            if (m == "groups.capabilities") """{"driver":true,"methods":["groups.send"]}""" else answer(m, p)
        }
        val vm = opened(viewModel(socket))
        try {
            val extras = vm.opened.value!!.extras
            assertNull(extras.membersMethod)
            assertTrue(!extras.contextSupported && !extras.discardSupported && !extras.downloadSupported)
        } finally { vm.close(); vm.setVisible(false) }
    }
}
