package dev.hermeskotlin.ui.admin

import dev.hermeskotlin.core.admin.DelegationPresetsApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.gwa3_presets_used
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** The delegation presets page's view model: the gateway's answer is what shows. */
@OptIn(ExperimentalCoroutinesApi::class)
class DelegationPresetsViewModelTest {
    private val a = GatewayUrl.parse("https://a.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun usingAPresetShowsTheGatewaysAnswer() = runTest {
        val model = DelegationPresetsViewModel(
            DelegationPresetsApi(createHttpClient(MockEngine { req ->
                if (req.method == HttpMethod.Post) respond("""{"names":["fast","deep"],"active":"fast"}""", HttpStatusCode.OK, json)
                else respond("""{"names":["fast","deep"],"active":"deep"}""", HttpStatusCode.OK, json)
            })),
            null,
        )
        model.bind(a, null)
        assertEquals("deep", model.state.first { it.presets != null }.presets?.active)

        model.use("fast")

        assertEquals("fast", model.state.first { it.presets?.active == "fast" }.presets?.active)
        assertEquals(Res.string.gwa3_presets_used, model.notice.first { it != null }?.res)
    }
}
