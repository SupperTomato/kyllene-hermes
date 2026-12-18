package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.ui.components.failureWords
import dev.hermeskotlin.ui.components.fixHint
import dev.hermeskotlin.ui.inbox.words
import dev.hermeskotlin.ui.resources.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The connect page's Pangolin token (ConnectPangolin.kt), after upstream PR #714's tests. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectPangolinTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private val access = AccessTokens(InMemoryKeyValueStore())
    private val seen = mutableListOf<HttpRequestData>()

    private fun viewModel(): ConnectViewModel {
        val config = MockEngineConfig()
        config.dispatcher = dispatcher
        config.addHandler { request ->
            seen += request
            respond(
                """{"version":"0.42.0","auth_required":true,"auth_providers":["basic"]}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val gateways = GatewayRepository(InMemoryKeyValueStore())
        return ConnectViewModel(GatewayProbe(createHttpClient(MockEngine(config), access = access)), access, ClientCertAliases(), gateways)
    }

    private suspend fun awaitResult(vm: ConnectViewModel) = vm.state.first { it.result != null }

    @Test
    fun theTokenIsSavedForTheHostAndSentWithTheProbe() = runTest(dispatcher) {
        val vm = viewModel()
        vm.url.setTextAndPlaceCursorAtEnd("https://hermes.example.com")
        vm.pangolinAccessTokenId.setTextAndPlaceCursorAtEnd(" p-id ")
        vm.pangolinAccessTokenSecret.setTextAndPlaceCursorAtEnd("p-secret")
        vm.testConnection()
        awaitResult(vm)
        assertEquals(PangolinAccessToken("p-id", "p-secret"), access.getPangolin("hermes.example.com"))
        assertEquals("p-id", seen.single().headers[PANGOLIN_ACCESS_TOKEN_ID])
        assertEquals("p-secret", seen.single().headers[PANGOLIN_ACCESS_TOKEN])
        assertTrue(vm.pangolinSaved.value)
        assertEquals("", vm.pangolinAccessTokenSecret.text.toString(), "the secret doesn't linger on screen")
    }

    @Test
    fun aSavedTokenShowsForItsAddressAndCanBeForgotten() = runTest(dispatcher) {
        access.setPangolin("hermes.example.com", PangolinAccessToken("p-id", "p-secret"))
        val vm = viewModel()

        vm.url.setTextAndPlaceCursorAtEnd("https://hermes.example.com")
        vm.onUrlEdited()
        assertTrue(vm.pangolinSaved.value)

        vm.url.setTextAndPlaceCursorAtEnd("https://other.example.com")
        vm.onUrlEdited()
        assertFalse(vm.pangolinSaved.value)

        vm.url.setTextAndPlaceCursorAtEnd("https://hermes.example.com")
        vm.onUrlEdited()
        vm.forgetPangolinAccessToken()
        assertFalse(vm.pangolinSaved.value)
        assertNull(access.getPangolin("hermes.example.com"))
    }

    @Test
    fun halfATokenIsAnErrorWithoutProbing() = runTest(dispatcher) {
        val vm = viewModel()
        vm.url.setTextAndPlaceCursorAtEnd("https://hermes.example.com")
        vm.pangolinAccessTokenId.setTextAndPlaceCursorAtEnd("p-id")
        vm.testConnection()
        assertNotNull(vm.state.value.pangolinError)
        assertNull(vm.state.value.accessError)
        assertNull(access.getPangolin("hermes.example.com"))
        assertEquals(emptyList(), seen)
    }

    @Test
    fun blankFieldsKeepTheSavedToken() = runTest(dispatcher) {
        access.setPangolin("hermes.example.com", PangolinAccessToken("p-id", "p-secret"))
        val vm = viewModel()
        vm.url.setTextAndPlaceCursorAtEnd("https://hermes.example.com")
        vm.testConnection()
        awaitResult(vm)
        assertEquals("p-id", seen.single().headers[PANGOLIN_ACCESS_TOKEN_ID])
        assertEquals("p-secret", seen.single().headers[PANGOLIN_ACCESS_TOKEN])
    }

    @Test
    fun withoutATokenNothingIsSent() = runTest(dispatcher) {
        val vm = viewModel()
        vm.url.setTextAndPlaceCursorAtEnd("https://hermes.example.com")
        vm.testConnection()
        awaitResult(vm)
        assertNull(seen.single().headers[PANGOLIN_ACCESS_TOKEN_ID])
        assertFalse(vm.pangolinSaved.value)
    }

    @Test
    fun theOfflineBannerNamesPangolin() {
        assertEquals(
            words(Res.string.port4_endpoints4_pangolin_refused, "302"),
            failureWords(GatewayFailure.PangolinAccessBlocked(302), "home.example.ts.net"),
        )
        assertEquals(
            CheckNote.Kind.FixCheckPangolinToken,
            fixHint(GatewayFailure.PangolinAccessBlocked(302), GatewayUrl.parse("https://home.example.ts.net"))?.kind,
        )
    }
}
