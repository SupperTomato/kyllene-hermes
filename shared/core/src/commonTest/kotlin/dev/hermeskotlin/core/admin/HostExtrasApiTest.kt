package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The kyllene-host plugin: GPU temperatures, keeping the host awake, and nothing when it isn't installed. */
class HostExtrasApiTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Seen(val method: HttpMethod, val path: String, val query: String, val body: String)

    private fun fake(seen: MutableList<Seen>, answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        createHttpClient(MockEngine { request ->
            seen += Seen(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            answer(request)
        })

    private fun Seen.json(): JsonObject = Json.parseToJsonElement(body).jsonObject

    @Test
    fun gpuTemperaturesAndKeepingTheHostAwake() = runTest {
        val seen = mutableListOf<Seen>()
        val api = HostExtrasApi(fake(seen) { req ->
            if (req.url.encodedPath.endsWith("/gpu")) {
                respond(
                    """{"version":1,"checked_at":1.0,"refresh_seconds":15,"cards":[{"id":"amd:x","vendor":"AMD","index":"0","name":"RX","bus_id":"b","sampled_at":1.0,"stale":false,
                       "sensors":[{"name":"edge","celsius":55.0,"scale_min":0,"scale_max":110,"slowdown_celsius":null},{"name":"hotspot","celsius":100.0,"scale_min":0,"scale_max":120,"slowdown_celsius":104.0}]}],"errors":[]}""",
                    HttpStatusCode.OK, json,
                )
            } else respond("""{"awake":true,"mechanism":"systemd-inhibit","supported":true}""", HttpStatusCode.OK, json)
        })

        val gpu = assertIs<ApiResult.Success<GpuTelemetry>>(api.gpu(url)).value
        val awake = assertIs<ApiResult.Success<HostAwake>>(api.setAwake(url, true)).value

        val (edge, hot) = gpu.cards.single().sensors
        assertEquals(0.5f, edge.fraction)
        assertFalse(edge.nearSlowdown)
        assertTrue(hot.nearSlowdown)
        assertEquals("systemd-inhibit", awake.mechanism)
        assertEquals("/api/plugins/kyllene-host/awake", seen[1].path)
        assertTrue(seen[1].json()["awake"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun withoutTheHostPluginTheRoutesSayNotFound() = runTest {
        val api = HostExtrasApi(fake(mutableListOf()) { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) })

        assertIs<ApiResult.Failed>(api.awake(url))
        assertIs<ApiResult.Failed>(api.gpu(url))
    }
}
