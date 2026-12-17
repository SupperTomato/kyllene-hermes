package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.skilltools.CuratorApi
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Run now follows the curator pass to its end. */
@OptIn(ExperimentalCoroutinesApi::class)
class CuratorViewModelTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun runNowFollowsThePassToItsEnd() = runTest {
        var started = false
        val api = CuratorApi(createHttpClient(MockEngine { req ->
            when (req.url.encodedPath) {
                "/api/curator" -> respond("""{"enabled":true,"paused":false,"interval_hours":168}""", HttpStatusCode.OK, json)
                "/api/config" -> respond("""{"curator":{"consolidate":false}}""", HttpStatusCode.OK, json)
                "/api/curator/run" -> { started = true; respond("""{"ok":true,"name":"curator-run"}""", HttpStatusCode.OK, json) }
                "/api/actions/curator-run/status" ->
                    if (!started) respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json)
                    else respond("""{"running":false,"exit_code":0,"lines":["Archived 2 skills"]}""", HttpStatusCode.OK, json)
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }))
        var ended = 0
        val model = CuratorViewModel(api, DiagnosticsLog())
        model.onRunEnded = { ended++ }
        model.bind(url, "work")
        model.state.first { it.status != null && it.consolidate == false }
        assertNull(model.state.value.run)
        model.runNow()
        val done = model.state.first { it.run?.running == false }
        assertEquals(listOf("Archived 2 skills"), done.run!!.lines)
        assertEquals(Res.string.st3_curator_run_done, model.notice.value?.res)
        assertEquals(1, ended)
    }
}
