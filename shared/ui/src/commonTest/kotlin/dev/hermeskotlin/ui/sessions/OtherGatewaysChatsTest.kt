package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.DraftStore
import dev.hermeskotlin.core.chat.LastChatStore
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.*
import dev.hermeskotlin.core.projects.ProjectsApi
import dev.hermeskotlin.core.sessions.ActiveSessions
import dev.hermeskotlin.core.sessions.SeenStore
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.threads.ThreadsApi
import dev.hermeskotlin.core.threads.ThreadsRepository
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Upstream #742: the other signed-in gateways' chats beside the bound gateway's, read only while the list shows. */
@OptIn(ExperimentalCoroutinesApi::class)
class OtherGatewaysChatsTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val gateway = SavedGateway("https://hermes.fixture.example")
    private val other = SavedGateway("https://other.fixture.example", name = "Other")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    /** A view model over both gateways; [signedIn] says whether [other] holds a session; [otherReads] counts its list reads. */
    private suspend fun viewModel(signedIn: Boolean, otherReads: MutableList<String?> = mutableListOf()): SessionsViewModel {
        val repo = GatewayRepository(InMemoryKeyValueStore())
        repo.save(other)
        repo.save(gateway)
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        if (signedIn) cookies.addCookie(Url(other.url + "/api"), Cookie(name = "hermes_session_at", value = "x", domain = "other.fixture.example", path = "/"))
        val profileStore = ProfileStore(InMemoryKeyValueStore())
        profileStore.set(other.gatewayUrl, "work")
        val client = createHttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = this@OtherGatewaysChatsTest.dispatcher
            addHandler { request ->
                when {
                    request.url.host == "other.fixture.example" && request.url.encodedPath == "/api/sessions" -> {
                        otherReads += request.url.parameters["profile"]
                        respond("""{"sessions":[{"id":"c","title":"Other chat","last_active":1300.0},{"id":"z","title":"Gone","archived":true}],"total":2}""", HttpStatusCode.OK, json)
                    }
                    request.url.encodedPath == "/api/sessions" ->
                        respond("""{"sessions":[{"id":"a","title":"Alpha","last_active":1200.0}],"total":1}""", HttpStatusCode.OK, json)
                    request.url.encodedPath.startsWith("/api/profiles") ->
                        respond("""{"profiles":[{"name":"default","is_default":true}],"current":"default"}""", HttpStatusCode.OK, json)
                    else -> respond("""{"display_name":"Me"}""", HttpStatusCode.OK, json)
                }
            }
        }), cookies)
        val auth = AuthApi(client, cookies)
        val connection = GatewayConnection(auth, { _, _ -> error("no socket") }, CoroutineScope(dispatcher))
        val scope = CoroutineScope(dispatcher)
        val attention = AttentionTracker(connection, ChatHost(connection, SessionsApi(client), scope), ActiveSessions(connection, scope), scope)
        return SessionsViewModel(
            SessionsApi(client), auth, connection, LastChatStore(InMemoryKeyValueStore()), ProfilesApi(client),
            attention, SeenStore(InMemoryKeyValueStore()) { 0.0 }, DraftStore(InMemoryKeyValueStore()), ProjectsApi(connection),
            ThreadsRepository(ThreadsApi(connection), SessionsApi(client), ProfilesApi(client)),
            gateways = repo,
            profileStore = profileStore,
        )
    }

    @Test
    fun theOtherSignedInGatewaysChatsAreListedInTheirPickedProfile() = runTest(dispatcher) {
        val reads = mutableListOf<String?>()
        val vm = viewModel(signedIn = true, otherReads = reads)
        vm.bind(gateway)
        vm.setVisible(true)
        runCurrent()

        val listed = vm.otherGateways.value
        assertEquals(listOf("Other"), listed.map { it.gateway.name })
        assertEquals("work", listed.single().profile)
        // An archived chat stays out, as it does from the bound gateway's recent list.
        assertEquals(listOf("Other chat"), listed.single().sessions.map { it.displayTitle })
        assertEquals(listOf<String?>("work"), reads)
        vm.setVisible(false)
    }

    @Test
    fun aGatewayNotSignedInIsNotRead() = runTest(dispatcher) {
        val reads = mutableListOf<String?>()
        val vm = viewModel(signedIn = false, otherReads = reads)
        vm.bind(gateway)
        vm.setVisible(true)
        runCurrent()
        assertEquals(emptyList(), vm.otherGateways.value)
        assertEquals(emptyList(), reads)
        vm.setVisible(false)
    }

    @Test
    fun nothingIsReadWhileTheListIsHiddenOrTheSettingIsOff() = runTest(dispatcher) {
        val reads = mutableListOf<String?>()
        val vm = viewModel(signedIn = true, otherReads = reads)
        vm.bind(gateway)
        runCurrent()
        assertEquals(0, reads.size, "hidden: nothing read")

        vm.setVisible(true)
        runCurrent()
        assertEquals(1, reads.size)
        advanceTimeBy(OTHERS_EVERY_TEST_MS + 1)
        assertEquals(2, reads.size, "read again while on screen")

        vm.setVisible(false)
        advanceTimeBy(OTHERS_EVERY_TEST_MS * 3)
        assertEquals(2, reads.size, "no reads in the background")

        vm.setOtherGatewaysShown(false)
        vm.setVisible(true)
        advanceTimeBy(OTHERS_EVERY_TEST_MS * 2)
        assertEquals(2, reads.size, "the setting off reads nothing")
        assertEquals(emptyList(), vm.otherGateways.value)
        vm.setVisible(false)
    }

    @Test
    fun aChatOfAnotherGatewayIsKeyedApartFromTheBoundGatewaysOwn() {
        val rows = listOf(SessionSummary("a", title = "Shared id", pinned = true))
        val (listed, byKey) = foreignRows(listOf(GatewayChats(other, profile = null, sessions = rows, loading = false)))
        val key = foreignKey(other.url, "a")
        assertEquals(key, listed.single().id)
        assertTrue(key != "a", "the row's key must not collide with the bound gateway's chat id")
        assertEquals(other, byKey.getValue(key).gateway)
        assertEquals("a", byKey.getValue(key).session.id)
        // Its pin is the other gateway's: it doesn't join this gateway's Pinned.
        assertEquals(false, listed.single().pinned)
    }

    @Test
    fun aChatListedTwiceIsShownOnceAndRowsInterleaveByActivity() {
        val chat = SessionSummary("a", title = "Alpha", lastActive = 1500.0)
        val (listed, _) = foreignRows(
            listOf(
                GatewayChats(other, null, listOf(chat), loading = false),
                GatewayChats(other, null, listOf(chat), loading = false),
                GatewayChats(gateway, null, listOf(chat), loading = false),
            ),
        )
        assertEquals(2, listed.size)
        val own = listOf(SessionSummary("x", title = "Mine", lastActive = 1600.0), SessionSummary("y", title = "Older", lastActive = 1000.0))
        assertEquals(listOf("x", foreignKey(other.url, "a"), foreignKey(gateway.url, "a"), "y"), interleaveForeign(own, listed).map { it.id })
        assertEquals(own, interleaveForeign(own, emptyList()))
        assertEquals("Other \u00B7 work", chatOrigin("Other", "work"))
        assertEquals("Other \u00B7 default \u00B7 Project", withOrigin(chatOrigin("Other", null), "Project"))
    }
}

private const val OTHERS_EVERY_TEST_MS = 30_000L
