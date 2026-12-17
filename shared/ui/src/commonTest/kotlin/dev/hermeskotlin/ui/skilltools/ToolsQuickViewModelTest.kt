package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.ui.resources.*
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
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
import kotlin.test.assertTrue

/** The chat menu's switches flip back when the gateway refuses. */
@OptIn(ExperimentalCoroutinesApi::class)
class ToolsQuickViewModelTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aRefusedSwitchFlipsBackAndSaysSo() = runTest {
        val caps = CapabilitiesApi(createHttpClient(MockEngine { req ->
            when {
                req.method == HttpMethod.Put -> respond("""{"detail":"Toolset is managed"}""", HttpStatusCode.Forbidden, json)
                req.url.encodedPath.endsWith("/toolsets") -> respond("""[{"name":"web","label":"Web","enabled":false}]""", HttpStatusCode.OK, json)
                else -> respond("""{"servers":[{"name":"files","transport":"stdio","enabled":true}]}""", HttpStatusCode.OK, json)
            }
        }))
        val model = ToolsQuickViewModel(caps, DiagnosticsLog())
        model.bind(url, null)
        val loaded = model.state.first { it.toolsets != null && it.servers != null }
        model.setToolset(loaded.toolsets!!.single(), true)
        val notice = model.notice.first { it != null }!!
        assertEquals(Res.string.st3_quick_on_failed, notice.res)
        assertTrue(notice.error)
        assertFalse(model.state.value.toolsets!!.single().enabled)
    }
}
