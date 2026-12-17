package dev.hermeskotlin.ui.assistant

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.profiles.ProfileStore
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
import io.ktor.client.engine.mock.respond
import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Settings › Voice › Digital assistant chat, as the panel takes it up (AssistantRoute). */
class AssistantFixedChatTest {
    private val home = SavedGateway("https://hermes.home.example")
    private val store = InMemoryKeyValueStore()
    private val cookies = PersistentCookiesStorage(store)
    private val gateways = GatewayRepository(store)
    private val profiles = ProfileStore(store)
    private val client = createHttpClient(
        MockEngine { request ->
            if (request.url.encodedPath.endsWith("ws-ticket")) awaitCancellation()
            respond("", HttpStatusCode.ServiceUnavailable)
        },
        cookies,
    )
    private val auth = AuthApi(client, cookies)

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
        profiles.set(home.gatewayUrl, "work")
        val settings = SettingsStore(store, backgroundScope)
        settings.settings.filterNotNull().first()
        if (target != null) settings.update { it.copy(assistantTargets = mapOf(home.url to target)) }
        runCurrent()
        val connection = GatewayConnection(auth, openSocket = { _, _ -> error("no socket in tests") }, scope = backgroundScope)
        return AssistantPanelModel(
            gateways, auth, profiles, connection, SessionsApi(client), AudioApi(client), Silent, Silent, backgroundScope,
            settings = settings,
        )
    }

    @Test
    fun aPickedChatIsTheOneTheAssistantOpensEveryTime() = runTest {
        val model = model(CallTarget(sessionId = "errands", label = "Errands"))
        model.phase.first { it == AssistantPhase.Ready }
        val first = model.session.filterNotNull().first()
        assertEquals("errands", first.state.value.storedSessionId)
        // The launch profile, where the picker lists the chats.
        assertNull(first.profile)

        model.begin(expectText = false, expectScreenshot = false)
        model.phase.first { it == AssistantPhase.Ready }
        assertSame(first, model.session.value)
    }

    @Test
    fun aPickedBotAnswersAsItsProfile() = runTest {
        val model = model(CallTarget(profile = "assistant", label = "Assistant"))
        model.phase.first { it == AssistantPhase.Ready }
        val session = model.session.filterNotNull().first()
        assertEquals("assistant", session.profile)
        assertNull(session.state.value.storedSessionId)
    }

    @Test
    fun nothingPickedAnswersAsTheProfileKylleneIsOn() = runTest {
        val model = model(null)
        model.phase.first { it == AssistantPhase.Ready }
        assertEquals("work", model.session.filterNotNull().first().profile)
    }
}
