package dev.hermeskotlin.ui.connect

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.gateway.AccessTokens
import dev.hermeskotlin.core.gateway.ClientCertAliases
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.gateway.ConnectLinkInbox
import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.LanGateway
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectSetupLinkTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() {
        ConnectLinkInbox.takeToken(link.url)
        Dispatchers.resetMain()
    }

    private val access = AccessTokens(InMemoryKeyValueStore())

    private fun viewModel(): ConnectViewModel {
        val config = MockEngineConfig()
        config.dispatcher = dispatcher
        config.addHandler {
            respond(
                """{"version":"0.42.0","auth_required":true,"auth_providers":["session-token"]}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        return ConnectViewModel(GatewayProbe(createHttpClient(MockEngine(config), access = access)), access, ClientCertAliases(), GatewayRepository(InMemoryKeyValueStore()))
    }

    private val link = ConnectLink("http://100.64.0.1:9119", localUrl = "http://192.168.1.5:9119", name = "Home", sessionToken = "tok")

    @Test
    fun aLinkFillsTheAddressAndTestsIt() = runTest(dispatcher) {
        val vm = viewModel()
        vm.applyLink(link)
        assertEquals(link.url, vm.url.text.toString())
        assertEquals(link, vm.fromLink.value)
        // The field reports the app's own fill as an edit: it isn't typing, so the test goes on.
        vm.onUrlEdited()
        assertNotNull(vm.state.first { it.result != null }.result)
        assertEquals(link, vm.fromLink.value)
        // The token waits for that gateway's sign-in, once.
        assertEquals("tok", ConnectLinkInbox.takeToken(link.url))
        assertNull(ConnectLinkInbox.takeToken(link.url))
    }

    @Test
    fun typingAnotherAddressLeavesTheLinkBehind() = runTest(dispatcher) {
        val vm = viewModel()
        vm.applyLink(link)
        vm.onUrlEdited()
        vm.url.setTextAndPlaceCursorAtEnd("http://100.64.0.2:9119")
        vm.onUrlEdited()
        assertNull(vm.fromLink.value)
    }

    @Test
    fun aPastedSetupLinkOrAScannedAddressFillsTheField() = runTest(dispatcher) {
        val vm = viewModel()
        vm.url.setTextAndPlaceCursorAtEnd(link.toUri())
        vm.onUrlEdited()
        assertEquals(link.url, vm.url.text.toString())
        assertEquals("Home", vm.fromLink.value?.name)

        vm.scanned("http://192.168.1.9:9119")
        assertEquals("http://192.168.1.9:9119", vm.url.text.toString())
        vm.scanned("not a gateway")
        assertEquals("http://192.168.1.9:9119", vm.url.text.toString())
    }

    @Test
    fun pickingAFoundGatewayFillsAndTestsIt() = runTest(dispatcher) {
        val vm = viewModel()
        vm.pickLan(LanGateway("http://192.168.1.7:9119", "0.42.0", authRequired = true))
        assertEquals("http://192.168.1.7:9119", vm.url.text.toString())
        vm.onUrlEdited()
        assertNotNull(vm.state.first { it.result != null }.result)
    }
}
