package dev.hermeskotlin.ui.admin

import dev.hermeskotlin.core.admin.HostExtrasApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** The host extras on Maintenance: nothing shows, and nothing is said, without the kyllene-host plugin. */
@OptIn(ExperimentalCoroutinesApi::class)
class HostExtrasViewModelTest {
    private val a = GatewayUrl.parse("https://a.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun withoutTheHostPluginNothingShows() = runTest {
        val model = HostExtrasViewModel(HostExtrasApi(createHttpClient(MockEngine { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) })), null)

        model.bind(a, null)
        model.readGpu()

        assertNull(model.state.value.awake)
        assertNull(model.state.value.gpu)
        assertNull(model.notice.value)
    }
}
