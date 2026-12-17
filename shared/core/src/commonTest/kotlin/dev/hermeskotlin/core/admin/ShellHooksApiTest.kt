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

/** Shell hooks, checkpoints and the extra host operations against a fake gateway. */
class ShellHooksApiTest {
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
    fun shellHooksAreListedAddedApprovedAndRemoved() = runTest {
        val seen = mutableListOf<Seen>()
        val api = ShellHooksApi(fake(seen) { req ->
            if (req.method == HttpMethod.Get) {
                respond(
                    """{"hooks":[{"event":"on_session_end","matcher":null,"command":"~/n.sh","timeout":30,"allowed":true,"approved_at":"x","executable":false}],
                       "valid_events":["on_session_end","pre_tool_call"]}""",
                    HttpStatusCode.OK, json,
                )
            } else respond("""{"ok":true}""", HttpStatusCode.OK, json)
        })

        val hooks = assertIs<ApiResult.Success<ShellHooks>>(api.list(url, "p")).value
        api.add(url, "p", " pre_tool_call ", " ~/x.sh ", "  ", 0)
        api.remove(url, "p", "on_session_end", "~/n.sh")

        assertEquals(listOf("on_session_end", "pre_tool_call"), hooks.validEvents)
        assertTrue(hooks.hooks.single().allowed)
        assertFalse(hooks.hooks.single().executable)
        val add = seen[1].json()
        assertEquals("pre_tool_call", add["event"]!!.jsonPrimitive.content)
        assertEquals("~/x.sh", add["command"]!!.jsonPrimitive.content)
        assertTrue(add["approve"]!!.jsonPrimitive.boolean)
        assertFalse("matcher" in add)
        assertFalse("timeout" in add)
        assertEquals(HttpMethod.Delete, seen[2].method)
        assertEquals("/api/ops/hooks", seen[2].path)
        assertEquals("~/n.sh", seen[2].json()["command"]!!.jsonPrimitive.content)
    }

    @Test
    fun theExtraHostOperationsStartTheirActions() = runTest {
        val seen = mutableListOf<Seen>()
        val api = MaintenanceApi(fake(seen) { req -> respond("""{"ok":true,"name":"${req.url.encodedPath.substringAfterLast('/')}"}""", HttpStatusCode.OK, json) })

        api.promptSize(url, "p")
        api.configMigrate(url, "p")
        api.dump(url, "p")
        val prune = assertIs<ApiResult.Success<AdminActionStart>>(api.pruneCheckpoints(url, "p")).value

        assertEquals(listOf("/api/ops/prompt-size", "/api/ops/config-migrate", "/api/ops/dump", "/api/ops/checkpoints/prune"), seen.map { it.path })
        assertTrue(seen.all { it.method == HttpMethod.Post && it.query == "profile=p" })
        assertEquals("prune", prune.name)
    }

    @Test
    fun checkpointsReadTheirSize() = runTest {
        val api = ShellHooksApi(fake(mutableListOf()) { respond("""{"sessions":[{"session":"a","files":3,"bytes":2048}],"total_bytes":2048}""", HttpStatusCode.OK, json) })

        val cp = assertIs<ApiResult.Success<Checkpoints>>(api.checkpoints(url, null)).value

        assertEquals(2048L, cp.totalBytes)
        assertEquals(3, cp.sessions.single().files)
    }
}
