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

/** The advanced-delegation plugin's presets: only names cross, each change is one action. */
class DelegationPresetsApiTest {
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
    fun delegationPresetsSendOnlyNames() = runTest {
        val seen = mutableListOf<Seen>()
        val api = DelegationPresetsApi(fake(seen) { respond("""{"names":["fast","deep"],"active":"deep"}""", HttpStatusCode.OK, json) })

        val listed = assertIs<ApiResult.Success<DelegationPresets>>(api.list(url, "p")).value
        api.use(url, "p", "fast")
        api.save(url, "p", " local ", overwrite = true)
        api.rename(url, "p", "fast", " quick ")
        api.delete(url, "p", "deep")

        assertEquals("deep", listed.active)
        assertTrue(seen.all { it.path == "/api/plugins/advanced-delegation/presets" })
        assertEquals(listOf("use", "save", "rename", "delete"), seen.drop(1).map { it.json()["action"]!!.jsonPrimitive.content })
        assertEquals("local", seen[2].json()["name"]!!.jsonPrimitive.content)
        assertTrue(seen[2].json()["overwrite"]!!.jsonPrimitive.boolean)
        assertEquals("quick", seen[3].json()["new_name"]!!.jsonPrimitive.content)
        assertFalse("new_name" in seen[1].json())
    }
}
