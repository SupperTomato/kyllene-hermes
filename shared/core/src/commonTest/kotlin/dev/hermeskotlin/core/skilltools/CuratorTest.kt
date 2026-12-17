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
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The curator client: its status, pause, run and the AI merge setting. */
class CuratorTest {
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
    fun curatorStatusPauseAndRun() = runTest {
        val seen = mutableListOf<Seen>()
        val api = CuratorApi(fake(seen) { req ->
            when (req.url.encodedPath) {
                "/api/curator" -> respond("""{"enabled":true,"paused":false,"interval_hours":168,"last_run_at":null,"min_idle_hours":2,"stale_after_days":30,"archive_after_days":90}""", HttpStatusCode.OK, json)
                "/api/curator/run" -> respond("""{"ok":true,"pid":1,"name":"curator-run"}""", HttpStatusCode.OK, json)
                "/api/actions/curator-run/status" -> respond("""{"name":"curator-run","running":false,"exit_code":0,"lines":["done"]}""", HttpStatusCode.OK, json)
                else -> respond("""{"ok":true,"paused":true}""", HttpStatusCode.OK, json)
            }
        })
        val status = assertIs<ApiResult.Success<CuratorStatus>>(api.status(url, "work")).value
        assertEquals(168.0, status.intervalHours)
        assertEquals(CuratorState.Active, status.state)
        assertIs<ApiResult.Success<*>>(api.setPaused(url, "work", true))
        assertEquals("curator-run", assertIs<ApiResult.Success<dev.hermeskotlin.core.admin.AdminActionStart>>(api.run(url, "work")).value.name)
        assertTrue(assertIs<ApiResult.Success<dev.hermeskotlin.core.admin.AdminActionStatus>>(api.actionStatus(url, CuratorApi.RUN_ACTION, "work")).value.succeeded)
        assertEquals("profile=work", seen[0].query)
        assertEquals(HttpMethod.Put, seen[1].method)
        assertEquals("true", seen[1].json()["paused"]!!.jsonPrimitive.content)
        assertEquals(HttpMethod.Post, seen[2].method)
    }

    @Test
    fun curatorStatusAndItsConfigKey() {
        val st = Json { ignoreUnknownKeys = true }.decodeFromString(
            CuratorStatus.serializer(),
            """{"enabled":true,"paused":true,"interval_hours":168,"last_run_at":"2026-12-01T10:00:00+00:00","min_idle_hours":2.0,"stale_after_days":30,"archive_after_days":90}""",
        )
        assertEquals(CuratorState.Paused, st.state)
        assertEquals(1796119200.0, st.lastRunEpochSeconds)
        assertEquals(1796119200.0, curatorParseTime("2026-12-01T10:00:00"))
        assertNull(curatorParseTime("yesterday"))
        assertEquals(CuratorState.Off, CuratorStatus(enabled = false, paused = true).state)
        assertTrue(CuratorApi.consolidateOf(Json.parseToJsonElement("""{"curator":{"consolidate":true}}""").jsonObject))
        assertFalse(CuratorApi.consolidateOf(JsonObject(emptyMap())))
        val body = CuratorApi.consolidateBody(true, "work")
        assertEquals("true", body["config"]!!.jsonObject["curator"]!!.jsonObject["consolidate"]!!.jsonPrimitive.content)
        assertEquals("work", body["profile"]!!.jsonPrimitive.content)
    }
}
