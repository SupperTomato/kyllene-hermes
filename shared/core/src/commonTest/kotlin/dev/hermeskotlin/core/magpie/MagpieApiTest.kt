package dev.hermeskotlin.core.magpie

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.plugins.PluginsApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MagpieApiTest {

    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(engine: MockEngine) = createHttpClient(engine).let { MagpieApi(it, PluginsApi(it)) }

    @Test
    fun readsARouteWithItsQueryAndProfile() = runTest {
        var request: String? = null
        val api = api(MockEngine {
            request = "${it.method.value} ${it.url.encodedPath}?${it.url.encodedQuery}"
            respond(
                """{"schema":4,"fetched_at":"2026-12-17T02:14:31+00:00","errors":["quota: timed out"],"days":30}""",
                HttpStatusCode.OK, json,
            )
        })

        val reply = assertIs<ApiResult.Success<*>>(api.get(url, "/usage-traffic", mapOf("days" to "30"), "work")).value
        reply as kotlinx.serialization.json.JsonObject

        assertEquals("GET /api/plugins/magpie-stats/usage-traffic?days=30&profile=work", request)
        assertEquals(4, reply.magpieSchema)
        assertEquals("2026-12-17T02:14:31+00:00", reply.magpieFetchedAt)
        assertEquals(listOf("quota: timed out"), reply.magpieErrors)
        assertEquals("30", reply["days"]?.jsonPrimitive?.content)
    }

    @Test
    fun aMissingPluginIsA404AndAnOddBodyAnEmptyReply() = runTest {
        val missing = api(MockEngine { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) })
        assertEquals(404, assertIs<ApiResult.Failed>(missing.get(url, "summary")).status)

        val odd = api(MockEngine { respond("[1,2]", HttpStatusCode.OK, json) })
        val reply = assertIs<ApiResult.Success<*>>(odd.get(url, "summary")).value as kotlinx.serialization.json.JsonObject
        assertTrue(reply.isEmpty())
        assertEquals(emptyList(), reply.magpieErrors)
    }

    @Test
    fun postsItsBodyAsJson() = runTest {
        var sent: String? = null
        var path: String? = null
        val api = api(MockEngine {
            path = it.url.encodedPath
            sent = (it.body as? TextContent)?.text ?: it.body.toString()
            respond("""{"ok":true}""", HttpStatusCode.OK, json)
        })

        val body = buildJsonObject { put("run", true); put("prompt", "hi") }
        assertIs<ApiResult.Success<*>>(api.post(url, "playground/chat", body))

        assertEquals("/api/plugins/magpie-stats/playground/chat", path)
        assertTrue(sent.orEmpty().contains("\"run\":true") && sent.orEmpty().contains("\"prompt\":\"hi\""), sent)
    }

    @Serializable
    private data class Row(val name: String = "", val cost: Double = 0.0, val requests: Int = 0)

    @Test
    fun decodesLeniently() {
        val reply = MagpieApi.parseReply("""{"rows":[{"name":"a","cost":null,"requests":"3","extra":1},{"name":"b"}],"errors":[{"message":"m"},null,""]}""")
        val rows = reply["rows"]!!.decodeMagpie<List<Row>>()
        assertEquals(listOf(Row("a", 0.0, 3), Row("b")), rows)
        assertEquals(listOf("m"), reply.magpieErrors)
    }
}
