package dev.hermeskotlin.ui

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.bots.BotChatBackend
import dev.hermeskotlin.core.bots.BotChats
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.chat.LastChatStore
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.AccessTokens
import dev.hermeskotlin.core.gateway.ClientCertAliases
import dev.hermeskotlin.core.gateway.GatewayFailover
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.push.PushSetup
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.ui.chat.ChatTarget
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** `hermes://new-chat?text=…&profile=…&title=…&send=1` as the app opens it: a link that sends asks first. */
@OptIn(ExperimentalCoroutinesApi::class)
class NewChatLinkFlowTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val home = SavedGateway("http://100.64.0.1:9119")
    private val store = InMemoryKeyValueStore()
    private val cookies = PersistentCookiesStorage(store)
    private val gateways = GatewayRepository(store)
    private val links = ChatLinks()

    // Nothing answers: the socket waits on its ticket for good, and every other call fails.
    private val client = createHttpClient(
        MockEngine(
            MockEngineConfig().apply {
                dispatcher = this@NewChatLinkFlowTest.dispatcher
                addHandler { request ->
                    if (request.url.encodedPath.endsWith("ws-ticket")) awaitCancellation()
                    respond("", HttpStatusCode.ServiceUnavailable)
                }
            },
        ),
        cookies,
    )
    private val auth = AuthApi(client, cookies)

    private object NoBots : BotChatBackend {
        override suspend fun botChat(profile: String) = error("no bots here")
        override suspend fun startBotChat(profile: String) = error("no bots here")
    }

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.signedInApp(): AppViewModel {
        // On the test's own clock, as AppViewModelTest's link tests run.
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        gateways.save(home)
        cookies.addCookie(Url(home.url + "/"), Cookie("hermes_session_at", "token", path = "/"))
        val connection = GatewayConnection(auth, openSocket = { _, _ -> error("no socket in tests") }, scope = backgroundScope)
        val host = ChatHost(connection, SessionsApi(client), backgroundScope)
        val settings = SettingsStore(store, backgroundScope)
        val push = PushSetup(PushApi(connection), AppViewModelTest.NoPushKeys, connection, gateways, settings, backgroundScope) { "Test" }
        val app = AppViewModel(
            gateways, auth, connection, LastChatStore(store), host, ProfileStore(store), links, BotChats(NoBots), push,
            AccessTokens(store), settings, SessionsApi(client), BotsApi(connection),
            failover = GatewayFailover { testScheduler.currentTime }, certs = ClientCertAliases(),
        )
        runCurrent()
        app.route.first { it is Route.Chat }
        settings.settings.first { it != null }
        return app
    }

    private fun AppViewModel.target(): ChatTarget = assertIs<Route.Chat>(route.value).target

    @Test
    fun aLinkAskingToSendOpensNothingUntilTheUserSends() = runTest {
        val app = signedInApp()
        val before = app.target()
        links.follow(AppLink.NewChatWith("Turn off the lights", null, null, send = true))
        runCurrent()

        // Asked first: the chat on screen stays, and nothing is on its way.
        assertEquals("Turn off the lights", app.linkSend.value?.draft?.text)
        assertSame(before, app.target())

        app.sendLinkText()
        runCurrent()
        val opened = app.target()
        assertNull(opened.storedSessionId)
        assertEquals("Turn off the lights", opened.draft?.text)
        assertEquals(DraftStart.Send, opened.draft?.start)
        assertNull(app.linkSend.value)
        // Once: a second tap finds nothing waiting.
        app.sendLinkText()
        runCurrent()
        assertSame(opened, app.target())
    }

    @Test
    fun editPutsTheTextInTheComposerUnsentAndCancelOpensNothing() = runTest {
        val app = signedInApp()
        links.follow(AppLink.NewChatWith("Draft me a reply", null, "Replies", send = true))
        runCurrent()
        app.editLinkText()
        runCurrent()
        val edited = app.target()
        assertEquals("Draft me a reply", edited.draft?.text)
        assertEquals(DraftStart.Typing, edited.draft?.start)
        assertEquals("Replies", edited.title)

        links.follow(AppLink.NewChatWith("Never mind", null, null, send = true))
        runCurrent()
        app.dismissLinkText()
        runCurrent()
        assertNull(app.linkSend.value)
        assertSame(edited, app.target())
    }

    @Test
    fun aLinkNamingAnotherProfileOpensItsNewChatThereWithoutMovingTheChatList() = runTest {
        val app = signedInApp()
        links.follow(AppLink.NewChatWith("Status of the build?", "work", null, send = false))
        runCurrent()
        val opened = app.target()
        assertEquals("work", opened.profile)
        assertEquals("Status of the build?", opened.draft?.text)
        assertEquals(DraftStart.Typing, opened.draft?.start)
        // The chat list stays on the profile it was on.
        assertNotEquals("work", app.chatsProfile.value)
    }

    @Test
    fun aPlainNewChatLinkStillOpensAnEmptyNewChat() = runTest {
        val app = signedInApp()
        val before = app.target()
        links.follow(AppLink.parse("hermes://new-chat")!!)
        runCurrent()
        val opened = app.target()
        assertNotEquals(before.nonce, opened.nonce)
        assertNull(opened.draft?.text)
        assertNull(opened.draft?.start)
        assertNull(app.linkSend.value)
    }
}
