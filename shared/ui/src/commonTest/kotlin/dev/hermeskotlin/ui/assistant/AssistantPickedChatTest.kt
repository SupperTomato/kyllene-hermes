package dev.hermeskotlin.ui.assistant

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.*
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.CallTarget
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import kotlinx.coroutines.test.StandardTestDispatcher
import io.ktor.client.engine.mock.respond
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The chat picked for the phone's assistant, as upstream PR #418 checks it:
 * a chat gone on the gateway is said so and nothing is sent into a replacement; a picked chat listens on each call-up.
 */
class AssistantPickedChatTest {
    private val home = SavedGateway("https://hermes.fixture.example")
    private val store = InMemoryKeyValueStore()
    private val cookies = PersistentCookiesStorage(store)
    private val gateways = GatewayRepository(store)
    private val profiles = ProfileStore(store)

    /** Whether the gateway still has the picked chat `errands`. */
    private var chatThere = false
    // On the test's own dispatcher: the check's wait runs on the virtual clock, and a real-thread reply would lose to it.
    private fun TestScope.http() = createHttpClient(
        MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("ws-ticket") -> awaitCancellation()
                path.endsWith("/api/sessions/errands") ->
                    if (chatThere) respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    else respond("""{"detail":"Session not found"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
                else -> respond("", HttpStatusCode.ServiceUnavailable)
            }
            }
        }),
        cookies,
    )

    private object Silent : VoiceRecorder, SpeechPlayer {
        override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit) =
            Recording(byteArrayOf(), "audio/wav", false)

        override fun finish() = Unit

        override suspend fun play(audio: SpokenAudio) = Unit
    }

    private suspend fun TestScope.model(target: CallTarget?): AssistantPanelModel {
        gateways.save(home)
        cookies.addCookie(Url(home.url + "/"), Cookie("hermes_session_at", "token", path = "/"))
        gateways.select(home.url)
        val settings = SettingsStore(store, backgroundScope)
        settings.settings.filterNotNull().first()
        if (target != null) settings.update { it.copy(assistantTargets = mapOf(home.url to target)) }
        runCurrent()
        val client = http()
        val auth = AuthApi(client, cookies)
        val connection = GatewayConnection(auth, openSocket = { _, _ -> error("no socket in tests") }, scope = backgroundScope)
        return AssistantPanelModel(
            gateways, auth, profiles, connection, SessionsApi(client), AudioApi(client), Silent, Silent, backgroundScope,
            settings = settings,
        )
    }

    @Test
    fun onlyNotFoundOrForbiddenMeansThePickedChatIsGone() {
        assertTrue(assistantPickedChatGone(ApiResult.Failed(404, "Session not found")))
        assertTrue(assistantPickedChatGone(ApiResult.Failed(403, "Forbidden")))
        // Offline, slow or failing: no sign it's gone.
        assertFalse(assistantPickedChatGone(ApiResult.Failed(503, "Unavailable")))
        assertFalse(assistantPickedChatGone(null))
        assertFalse(assistantPickedChatGone(ApiResult.Success(Unit)))
    }

    @Test
    fun aPickedChatThatsGoneIsSaidAndNoneIsMadeInItsPlace() = runTest {
        val model = model(CallTarget(sessionId = "errands", label = "Errands"))
        model.phase.first { it == AssistantPhase.Ready }
        assertTrue(model.targetUnavailable.value)
        assertNull(model.session.value)
        // Nothing listens or is sent: there's no chat for it to go to.
        model.begin(expectText = false, expectScreenshot = false)
        model.phase.first { it == AssistantPhase.Ready }
        assertFalse(model.listenStillWanted(model.shows.value))
        model.toggleDictation()
        assertFalse(model.voice.dictation.value.active)
        model.composer.setTextAndPlaceCursorAtEnd("Add milk")
        model.send()
        runCurrent()
        assertNull(model.session.value)

        // Back on the gateway: the next call-up opens it again.
        chatThere = true
        model.begin(expectText = false, expectScreenshot = false)
        model.phase.first { it == AssistantPhase.Ready }
        assertFalse(model.targetUnavailable.value)
        assertEquals("errands", model.session.filterNotNull().first().state.value.storedSessionId)
    }

    @Test
    fun aPickedChatListensOnEveryCallUpWhileShown() = runTest {
        chatThere = true
        val model = model(CallTarget(sessionId = "errands", label = "Errands"))
        model.phase.first { it == AssistantPhase.Ready }
        // Not called up yet: nothing on screen to listen for.
        assertFalse(model.listenStillWanted(model.shows.value))
        model.begin(expectText = false, expectScreenshot = false)
        model.awaitListenReady()
        val show = model.shows.value
        assertTrue(model.listenStillWanted(show))
        assertTrue(model.screenOffered.value)
        // A newer call-up overtakes this one's start; hidden, neither starts.
        model.begin(expectText = false, expectScreenshot = false)
        model.phase.first { it == AssistantPhase.Ready }
        assertFalse(model.listenStillWanted(show))
        assertTrue(model.listenStillWanted(model.shows.value))
        model.hide()
        assertFalse(model.listenStillWanted(model.shows.value))
        model.resume()
        assertTrue(model.listenStillWanted(model.shows.value))
    }

    @Test
    fun aNewChatIsntCheckedOnTheGateway() = runTest {
        val model = model(null)
        model.phase.first { it == AssistantPhase.Ready }
        assertFalse(model.targetUnavailable.value)
        assertTrue(model.session.value != null)
    }
}
