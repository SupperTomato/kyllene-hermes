package dev.hermeskotlin.ui.admin

import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.admin.WebhookDraft
import dev.hermeskotlin.core.admin.WebhooksApi
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.gwa3_webhooks_name_invalid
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** The webhooks page's view model: a name the gateway would refuse is never sent. */
@OptIn(ExperimentalCoroutinesApi::class)
class WebhooksViewModelTest {
    private val a = GatewayUrl.parse("https://a.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun offlineConnection() = GatewayConnection(
        AuthApi(createHttpClient(MockEngine { error("no sign-in in tests") }), PersistentCookiesStorage(InMemoryKeyValueStore())),
        { _, _ -> error("not connecting in tests") },
        CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun aWebhookNameTheGatewayWouldRefuseIsNotSent() = runTest {
        val posts = mutableListOf<String>()
        val model = WebhooksViewModel(
            WebhooksApi(createHttpClient(MockEngine { req ->
                if (req.method == HttpMethod.Post) posts += req.url.encodedPath
                respond("""{"enabled":true,"base_url":"","subscriptions":[]}""", HttpStatusCode.OK, json)
            })),
            CliExecApi(offlineConnection()),
            null,
        )
        model.bind(a, null)
        model.state.first { it.list != null }

        model.create(WebhookDraft(name = "_nope"))

        assertEquals(Res.string.gwa3_webhooks_name_invalid, model.notice.value?.res)
        assertEquals(emptyList(), posts)
    }
}
