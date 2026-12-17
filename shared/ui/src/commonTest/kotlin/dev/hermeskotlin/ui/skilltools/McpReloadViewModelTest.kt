package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.skilltools.McpRuntimeApi
import dev.hermeskotlin.ui.resources.*
import io.ktor.client.engine.mock.MockEngine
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
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The reload banner and the reload. */
@OptIn(ExperimentalCoroutinesApi::class)
class McpReloadViewModelTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun theReloadBannerListsServersNotLoadedAsConfigured() = runTest {
        val caps = CapabilitiesApi(createHttpClient(MockEngine {
            respond("""{"servers":[{"name":"files","enabled":true},{"name":"web","enabled":false},{"name":"p","enabled":true,"plugin":"x"}]}""", HttpStatusCode.OK, json)
        }))
        val calls = mutableListOf<String>()
        val runtime = McpRuntimeApi { _, method, _, _ ->
            calls += method
            if (method == "reload.mcp") Json.parseToJsonElement("""{"status":"reloaded"}""")
            else Json.parseToJsonElement("""{"servers":[{"name":"files","status":"configured"},{"name":"web","status":"connected","connected":true},{"name":"p","status":"disabled"}]}""")
        }
        val model = McpReloadViewModel(caps, runtime, DiagnosticsLog())
        model.bind(url, null)
        assertEquals(listOf("files", "web"), model.state.first { it.checked }.pending)
        model.reload()
        assertEquals(Res.string.st3_mcp_reloaded, model.notice.first { it != null }!!.res)
        assertTrue("reload.mcp" in calls)
    }
}
