package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The running gateway's MCP servers against the config, and the reload. */
class McpRuntimeTest {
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
    fun mcpServersNotLoadedAsConfiguredAreFound() {
        val rows = McpRuntimeApi.parseStatus(
            Json.parseToJsonElement(
                """{"servers":[{"name":"a","status":"connected","connected":true,"tools":3},{"name":"b","status":"disabled","connected":false},
                   {"name":"c","status":"failed"},{"name":"d","status":"connected","connected":true},{"name":"f","status":"configured","needs_auth":true}],"checked_at":1}""",
            ) as JsonObject,
        )
        assertEquals(3, rows.first().tools)
        assertTrue(rows.last().needsAuth)
        val configured = mapOf("a" to true, "b" to true, "c" to true, "d" to false, "e" to true, "f" to true)
        assertEquals(listOf("b", "d", "e"), McpRuntimeApi.pending(configured, rows))
    }

    @Test
    fun mcpRuntimeOverTheSocket() = runTest {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        val api = McpRuntimeApi { _, method, params, _ ->
            calls += method to params
            if (method == "reload.mcp") Json.parseToJsonElement("""{"status":"reloaded","unavailable":["x"]}""")
            else Json.parseToJsonElement("""{"servers":[{"name":"a","status":"connected","connected":true,"tools":2}],"checked_at":1}""")
        }
        assertEquals("a", api.status(url, "work").single().name)
        val result = api.reload(url, sessionId = null, confirmed = true)
        assertTrue(result.reloaded)
        assertEquals(listOf("x"), result.unavailable)
        assertEquals("work", calls[0].second["profile"]!!.jsonPrimitive.content)
        assertEquals("true", calls[1].second["confirm"]!!.jsonPrimitive.content)
    }
}
