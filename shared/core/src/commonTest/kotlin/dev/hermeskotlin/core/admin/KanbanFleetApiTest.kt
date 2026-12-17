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
import kotlin.test.assertIs
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The Kanban plugin's fleet routes against a fake gateway. */
class KanbanFleetApiTest {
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
    fun kanbanFleetReadsTheBoardAskedFor() = runTest {
        val seen = mutableListOf<Seen>()
        val api = KanbanFleetApi(fake(seen) { req ->
            when (req.url.encodedPath.substringAfter("/api/plugins/kanban/")) {
                "stats" -> respond("""{"by_status":{"ready":2,"running":1},"by_assignee":{"a":{"ready":2}},"oldest_ready_age_seconds":4000,"now":1}""", HttpStatusCode.OK, json)
                "workers/active" -> respond("""{"workers":[{"run_id":7,"task_id":"t1","task_title":"Do it","profile":"a","worker_pid":42,"started_at":1.0}],"count":1,"checked_at":5}""", HttpStatusCode.OK, json)
                "diagnostics" -> respond(
                    """{"diagnostics":[{"task_id":"t2","task_title":"Stuck","task_status":"running","task_assignee":"a",
                       "diagnostics":[{"kind":"stale","severity":"error","title":"No heartbeat","detail":"10 min","actions":[{"kind":"cli_hint","label":"Reclaim","payload":{"command":"hermes kanban reclaim t2"},"suggested":true}]}]}],"count":1}""",
                    HttpStatusCode.OK, json,
                )
                "orchestration" -> respond("""{"orchestrator_profile":"","default_assignee":"a","auto_decompose":false,"auto_promote_children":true,"resolved_orchestrator_profile":"default"}""", HttpStatusCode.OK, json)
                else -> respond("""{"spawned":["t3"],"skipped":0}""", HttpStatusCode.OK, json)
            }
        })

        val stats = assertIs<ApiResult.Success<KanbanStats>>(api.stats(url, null, "ops")).value
        val workers = assertIs<ApiResult.Success<KanbanWorkers>>(api.workers(url, null, "ops")).value
        val diag = assertIs<ApiResult.Success<KanbanDiagnosticsList>>(api.diagnostics(url, null, null)).value
        val dispatched = assertIs<ApiResult.Success<JsonObject>>(api.dispatch(url, null, "ops", dryRun = true)).value
        val o = assertIs<ApiResult.Success<KanbanOrchestration>>(api.setOrchestration(url, null, autoDecompose = true)).value

        assertEquals(2, stats.byStatus["ready"])
        assertEquals(4000L, stats.oldestReadyAgeSeconds)
        assertEquals(42L, workers.workers.single().workerPid)
        assertEquals("hermes kanban reclaim t2", diag.diagnostics.single().diagnostics.single().actions.single().command)
        assertEquals(listOf("spawned: 1", "skipped: 0"), KanbanFleetApi.dispatchSummary(dispatched))
        assertEquals("a", o.defaultAssignee)
        assertEquals("board=ops", seen[0].query)
        assertEquals("", seen[2].query)
        assertEquals("board=ops&dry_run=true", seen[3].query)
        assertEquals(HttpMethod.Put, seen[4].method)
        assertEquals(setOf("auto_decompose"), seen[4].json().keys)
    }
}
