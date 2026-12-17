package dev.hermeskotlin.core.skilltools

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
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertNull

/** Toolset setup: providers, keys sent once and never read back. */
class ToolsetSetupApiTest {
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
    fun toolsetSetupSendsKeysOnceAndNeverAsksForThemBack() = runTest {
        val seen = mutableListOf<Seen>()
        val api = ToolsetSetupApi(fake(seen) { req ->
            when {
                req.url.encodedPath.endsWith("/config") -> respond(
                    """{"name":"web","has_category":true,"active_provider":"Exa","providers":[{"name":"Exa","env_vars":[{"key":"EXA_API_KEY","prompt":"Exa key","is_set":false}],"post_setup":null,"is_active":true,"status":"needs_keys"}]}""",
                    HttpStatusCode.OK, json,
                )
                req.url.encodedPath.endsWith("/env") && req.method == HttpMethod.Put -> respond("""{"ok":true,"saved":["EXA_API_KEY"],"skipped":[],"is_set":{"EXA_API_KEY":true}}""", HttpStatusCode.OK, json)
                else -> respond("""{"ok":true,"name":"tools-post-setup"}""", HttpStatusCode.OK, json)
            }
        })
        val config = assertIs<ApiResult.Success<ToolsetConfig>>(api.config(url, null, "web")).value
        assertEquals("EXA_API_KEY", config.providers.single().envVars.single().key)
        val saved = assertIs<ApiResult.Success<ToolsetEnvSaved>>(api.saveKeys(url, null, "web", mapOf("EXA_API_KEY" to "k", "OTHER" to ""))).value
        assertEquals(true, saved.isSet["EXA_API_KEY"])
        assertIs<ApiResult.Success<*>>(api.clearKey(url, null, "EXA_API_KEY"))
        assertIs<ApiResult.Success<*>>(api.selectProvider(url, null, "web", "Exa"))

        assertEquals(setOf("EXA_API_KEY"), seen[1].json()["env"]!!.jsonObject.keys)
        assertEquals(HttpMethod.Delete, seen[2].method)
        assertEquals("/api/env", seen[2].path)
        assertEquals("Exa", seen[3].json()["provider"]!!.jsonPrimitive.content)
        assertTrue(seen.none { it.path.contains("reveal") })
    }

    @Test
    fun blankKeysAreNotSent() {
        val keys = ToolsetSetupApi.keysBody(mapOf("A" to " x ", "B" to "  "), null)
        assertEquals(setOf("A"), keys["env"]!!.jsonObject.keys)
        assertEquals("x", keys["env"]!!.jsonObject["A"]!!.jsonPrimitive.content)
        assertNull(keys["profile"])
    }
}
