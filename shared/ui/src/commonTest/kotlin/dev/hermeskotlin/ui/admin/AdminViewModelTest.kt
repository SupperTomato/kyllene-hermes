package dev.hermeskotlin.ui.admin

import dev.hermeskotlin.core.admin.HousekeepingApi
import dev.hermeskotlin.core.admin.MaintenanceApi
import dev.hermeskotlin.core.admin.ProvidersApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.gwadmin_not_on_gateway
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertTrue

/** The gateway-admin pages' view models against a fake gateway: one change at a time, late answers dropped, errors said. */
@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModelTest {

    private val a = GatewayUrl.parse("https://a.example.ts.net")
    private val b = GatewayUrl.parse("https://b.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun aRouteTheGatewayLacksSaysToUpdateHermes() = runTest {
        val model = KeysViewModel(ProvidersApi(createHttpClient(MockEngine { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) })), DiagnosticsLog())

        model.bind(a, null)

        assertEquals(Res.string.gwadmin_not_on_gateway, model.state.first { it.loadError != null }.loadError?.res)
    }

    @Test
    fun anAnswerForTheLastGatewayIsDropped() = runTest {
        val gate = CompletableDeferred<Unit>()
        val model = KeysViewModel(
            ProvidersApi(createHttpClient(MockEngine { request ->
                if (request.url.host.startsWith("a.")) gate.await()
                respond(if (request.url.host.startsWith("a.")) """{"FROM_A":{"is_set":true}}""" else """{"FROM_B":{"is_set":true}}""", HttpStatusCode.OK, json)
            })),
            null,
        )

        model.bind(a, null)
        model.bind(b, null)
        val shown = model.state.first { it.keys != null }.keys
        gate.complete(Unit)
        // The first gateway's answer, now let through, must not replace the second's.
        kotlinx.coroutines.withContext(Dispatchers.Default) { kotlinx.coroutines.delay(200) }

        assertEquals(listOf("FROM_B"), shown?.map { it.name })
        assertEquals(listOf("FROM_B"), model.state.value.keys?.map { it.name })
    }

    @Test
    fun aSecondTapWhileAChangeRunsSendsNothing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val posted = CompletableDeferred<Unit>()
        var posts = 0
        val model = MaintenanceViewModel(
            MaintenanceApi(createHttpClient(MockEngine { request ->
                when {
                    request.method == HttpMethod.Post -> {
                        posts++
                        posted.complete(Unit)
                        gate.await()
                        respond("""{"ok":true}""", HttpStatusCode.OK, json)
                    }
                    else -> respond("""{"ok":true,"version":"0.23.4"}""", HttpStatusCode.OK, json)
                }
            })),
            null,
        )
        model.bind(a, null)

        model.drain(cancel = false)
        model.drain(cancel = false)
        assertEquals("drain", model.busy.value)
        posted.await()
        gate.complete(Unit)
        model.busy.first { it == null }

        assertEquals(1, posts)
    }

    @Test
    fun failuresGoToTheDiagnosticsLogRedacted() = runTest {
        val log = DiagnosticsLog()
        val model = HousekeepingViewModel(
            HousekeepingApi(createHttpClient(MockEngine { respond("""{"detail":"boom at https://my-host.example:9119 token=abc123"}""", HttpStatusCode.InternalServerError, json) })),
            dev.hermeskotlin.core.admin.ForeignSessionsApi(
                dev.hermeskotlin.core.connection.GatewayConnection(
                    dev.hermeskotlin.core.auth.AuthApi(createHttpClient(MockEngine { error("no sign-in in tests") }), dev.hermeskotlin.core.auth.PersistentCookiesStorage(dev.hermeskotlin.core.storage.InMemoryKeyValueStore())),
                    { _, _ -> error("not connecting in tests") },
                    kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined),
                ),
            ),
            log,
        )

        model.bind(a, null)

        val recorded = log.events.first { it.isNotEmpty() }.joinToString { it.message }
        assertTrue(recorded.isNotEmpty())
        assertTrue("abc123" !in recorded && "my-host" !in recorded, recorded)
    }
}
