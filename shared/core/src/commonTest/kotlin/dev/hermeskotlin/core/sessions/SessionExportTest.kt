package dev.hermeskotlin.core.sessions

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Export as Hermes JSON: `GET /api/sessions/{id}/export` (hermes_cli/web_routers/sessions.py), saved as it came. */
class SessionExportTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")

    @Test
    fun theGatewaysExportIsReadWholeForTheProfile() = runTest {
        var path: String? = null
        var query: String? = null
        var method: HttpMethod? = null
        val body = """{"id":"s 1","title":"Chat","messages":[{"id":1,"role":"user","content":"hi","active":false}]}"""
        val api = SessionsApi(createHttpClient(MockEngine { request ->
            path = request.url.encodedPath
            query = request.url.encodedQuery
            method = request.method
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }))

        val result = assertIs<ApiResult.Success<ByteArray>>(api.export(url, "s 1", profile = "work"))

        assertEquals(HttpMethod.Get, method)
        assertEquals("/api/sessions/s%201/export", path)
        assertEquals("profile=work", query)
        assertEquals(body, result.value.decodeToString())
    }

    @Test
    fun aMissingSessionIsAFailure() = runTest {
        val api = SessionsApi(createHttpClient(MockEngine {
            respond("""{"detail":"Session not found"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
        }))

        val failed = assertIs<ApiResult.Failed>(api.export(url, "gone"))
        assertEquals(404, failed.status)
    }
}
