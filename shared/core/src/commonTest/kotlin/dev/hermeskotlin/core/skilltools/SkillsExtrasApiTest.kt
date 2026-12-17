package dev.hermeskotlin.core.skilltools

import dev.hermeskotlin.core.capabilities.CapabilitiesApi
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

/** Locking a skill, the hub update check, and writing a taught skill. */
class SkillsExtrasApiTest {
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
    fun lockHubUpdatesAndCreatingASkill() = runTest {
        val seen = mutableListOf<Seen>()
        val client = fake(seen) { req ->
            when (req.url.encodedPath) {
                "/api/skills/hub/updates" -> respond("""{"updates":[{"name":"pdf","identifier":"owner/repo/pdf","source":"github"}]}""", HttpStatusCode.OK, json)
                "/api/skills/content" -> respond("""{"name":"x","content":"---\nname: x\n","path":"/p"}""", HttpStatusCode.OK, json)
                else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
            }
        }
        assertIs<ApiResult.Success<Unit>>(CapabilitiesApi(client).setSkillLocked(url, null, "pdf", true))
        val extras = SkillsExtrasApi(client)
        assertEquals("pdf", assertIs<ApiResult.Success<List<HubSkillUpdate>>>(extras.hubUpdates(url, null)).value.single().name)
        assertIs<ApiResult.Success<*>>(extras.create(url, "work", "x", "---\nname: x\n", "taught"))
        assertEquals("/p", assertIs<ApiResult.Success<SkillContent>>(extras.content(url, "work", "x")).value.path)

        assertEquals("/api/skills/lock", seen[0].path)
        assertEquals(HttpMethod.Put, seen[0].method)
        assertEquals("true", seen[0].json()["locked"]!!.jsonPrimitive.content)
        assertEquals("taught", seen[2].json()["category"]!!.jsonPrimitive.content)
        assertTrue("name=x" in seen[3].query)
    }
}
