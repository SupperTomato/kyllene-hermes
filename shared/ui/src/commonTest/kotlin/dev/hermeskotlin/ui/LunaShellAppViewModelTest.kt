package dev.hermeskotlin.ui

import kotlin.test.assertNotSame

import kotlin.test.assertTrue

import kotlin.test.assertFalse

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

/**
 * Luna's shell (ui/shell): a phone opens on Home, and the chat shows when something outside the list asks for one
 * (a notification, a link, a link's Send); the dock's Talk opens a fresh voice chat as the assistant's Talk does.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LunaShellAppViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val home = SavedGateway("http://gateway.fixture.example:9119")
    private val store = InMemoryKeyValueStore()
    private val cookies = PersistentCookiesStorage(store)
    private val gateways = GatewayRepository(store)
    private val links = ChatLinks()

    // Nothing answers: the socket waits on its ticket for good, and every other call fails.
    private val client = createHttpClient(
        MockEngine(
            MockEngineConfig().apply {
                dispatcher = this@LunaShellAppViewModelTest.dispatcher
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
    fun signingInAsksForNoChatSoAPhoneOpensOnHome() = runTest {
        val app = signedInApp()
        runCurrent()
        assertFalse(app.chatAsked.value)
    }

    @Test
    fun aNotificationsChatAsksForTheChatOnceUntilTheScreenShowsIt() = runTest {
        val app = signedInApp()
        links.open("stored-1", "Trip notes")
        runCurrent()
        assertEquals("stored-1", app.target().storedSessionId)
        assertTrue(app.chatAsked.value)

        app.consumeChatAsked()
        assertFalse(app.chatAsked.value)
    }

    @Test
    fun aLinkThatAsksFirstLeavesHomeUntilItsSend() = runTest {
        val app = signedInApp()
        links.follow(AppLink.NewChatWith("Turn off the lights", null, null, send = true))
        runCurrent()
        // The question shows over Home: nothing to show yet.
        assertFalse(app.chatAsked.value)

        app.sendLinkText()
        runCurrent()
        assertTrue(app.chatAsked.value)
    }

    @Test
    fun aNewChatLinkAsksForItsChat() = runTest {
        val app = signedInApp()
        links.follow(AppLink.NewChat)
        runCurrent()
        assertTrue(app.chatAsked.value)
    }

    @Test
    fun talkOpensAFreshVoiceChat() = runTest {
        val app = signedInApp()
        val before = app.target()
        app.voiceCallActive = { false }
        app.talk()
        runCurrent()
        val talk = app.target()
        assertNotSame(before, talk)
        assertNull(talk.storedSessionId)
        assertEquals(DraftStart.FreshVoiceChat, talk.draft?.start)
        // The chat shows through the call's own navigation, which the screen takes once.
        assertTrue(app.consumeCallNavigation(talk))
    }

    @Test
    fun talkDuringAVoiceChatShowsItsChatInsteadOfANewOne() = runTest {
        val app = signedInApp()
        val before = app.target()
        app.voiceCallActive = { true }
        app.talk()
        runCurrent()
        assertSame(before, app.target())
        assertTrue(app.chatAsked.value)
    }
}
