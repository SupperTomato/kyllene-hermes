package dev.hermeskotlin.core.kanban4

import dev.hermeskotlin.core.admin.AdminJson
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Kanban4Test {
    private val url = GatewayUrl.parse("https://fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private val boardJson = """
        {"columns":[
          {"name":"triage","tasks":[]},
          {"name":"todo","tasks":[{"id":"t_1","title":"Write the plan","status":"todo","priority":2,"assignee":"alpha","comment_count":3,
             "progress":{"done":1,"total":4},"warnings":{"count":2,"kinds":{"stale":2},"latest_at":0,"highest_severity":"warning"},
             "age":{"created_age_seconds":10},"link_counts":{"parents":0,"children":4},"unknown":true}]},
          {"name":"ready","tasks":[{"id":"t_2","title":"Ship it","status":"ready"}]},
          {"name":"done","tasks":[]}
        ],"tenants":[],"assignees":["alpha","beta"],"latest_event_id":41,"now":1000}
    """.trimIndent()

    @Test
    fun decodesTheBoardAndFillsTheMissingLanes() {
        val view = AdminJson.decodeFromString(Kanban4BoardView.serializer(), boardJson)
        assertEquals(41, view.latestEventId)
        val task = view.task("t_1")!!
        assertEquals(Kanban4Progress(1, 4), task.progress)
        assertEquals(2, kanban4Warnings(task))
        assertEquals(0, kanban4Warnings(view.task("t_2")!!))
        val lanes = Kanban4Workflow.lanes(view)
        assertEquals(Kanban4Workflow.LANES, lanes.map { it.name })
        assertEquals(1, lanes.first { it.name == "ready" }.tasks.size)
    }

    @Test
    fun movesFollowTheWorkflow() {
        assertEquals(listOf("triage", "scheduled", "ready"), Kanban4Workflow.movesFrom("todo"))
        assertEquals(listOf("triage", "todo", "ready", "done"), Kanban4Workflow.movesFrom("review"))
        assertTrue("running" !in Kanban4Workflow.LANES.flatMap { Kanban4Workflow.movesFrom(it) })
        assertEquals(emptyList(), Kanban4Workflow.movesFrom("archived-or-unknown"))
    }

    @Test
    fun optimisticMoveAndChange() {
        val view = AdminJson.decodeFromString(Kanban4BoardView.serializer(), boardJson)
        val moved = kanban4Moved(view, "t_1", "ready")
        assertEquals(0, moved.count("todo"))
        assertEquals(listOf("t_1", "t_2"), moved.columns.first { it.name == "ready" }.tasks.map { it.id })
        assertEquals("ready", moved.task("t_1")!!.status)
        // Into a lane the gateway didn't send: it's added.
        assertEquals(1, kanban4Moved(view, "t_2", "blocked").count("blocked"))
        // An unknown task leaves the board as it was.
        assertEquals(view, kanban4Moved(view, "nope", "done"))
        val assigned = kanban4Changed(view, "t_2") { it.copy(assignee = "beta") }
        assertEquals("beta", assigned.task("t_2")!!.assignee)
        assertEquals(1, assigned.count("ready"))
    }

    @Test
    fun agesAndSlugs() {
        assertEquals("30s", kanban4Age(970, 1000))
        assertEquals("5 min", kanban4Age(700, 1000))
        assertEquals("2 h", kanban4Age(1000 - 7_300, 1000))
        assertEquals("3 d", kanban4Age(1000 - 3 * 86_400, 1000))
        assertNull(kanban4Age(null, 1000))
        assertEquals("q1-launch-plan", kanban4Slug("Q1 Launch: Plan!"))
        assertEquals("board", kanban4Slug("!!!"))
    }

    @Test
    fun theApiSendsTheBoardAndTheChange() = runTest {
        class Seen(val method: HttpMethod, val path: String, val query: String, val body: String)
        val seen = mutableListOf<Seen>()
        val api = Kanban4Api(createHttpClient(MockEngine { request ->
            seen += Seen(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            when (request.url.encodedPath.substringAfter("/api/plugins/kanban/")) {
                "board" -> respond(boardJson, HttpStatusCode.OK, json)
                "tasks" -> respond("""{"task":{"id":"t_9","title":"New","status":"todo"}}""", HttpStatusCode.OK, json)
                "tasks/t_1" -> if (request.method == HttpMethod.Get) {
                    respond("""{"task":{"id":"t_1","title":"Write the plan","status":"todo"},"comments":[{"id":1,"author":"alpha","body":"hi","created_at":5}],
                        "events":[{"id":3,"task_id":"t_1","kind":"created","payload":{"x":1},"created_at":4}],"attachments":[{"id":2,"filename":"a.txt","stored_path":"/srv/a.txt","size":3}],
                        "runs":[{"id":7,"status":"done","started_at":1,"outcome":"completed"}],"links":{"parents":[],"children":[]}}""", HttpStatusCode.OK, json)
                } else {
                    respond("""{"task":{}}""", HttpStatusCode.OK, json)
                }
                else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
            }
        }))
        val view = assertIs<ApiResult.Success<Kanban4BoardView>>(api.board(url, "work", "ops")).value
        assertEquals(2, view.assignees.size)
        assertEquals("board=ops", seen.last().query.split('&').first { it.startsWith("board=") })
        assertTrue("profile=work" in seen.last().query)

        val detail = assertIs<ApiResult.Success<Kanban4TaskDetail>>(api.task(url, null, "ops", "t_1")).value
        assertEquals("/srv/a.txt", detail.attachments.single().storedPath)
        assertEquals("completed", detail.runs.single().outcome)
        assertEquals("hi", detail.comments.single().body)

        val created = assertIs<ApiResult.Success<Kanban4Task?>>(api.create(url, null, "ops", " New ", body = "", assignee = "beta")).value
        assertEquals("t_9", created?.id)
        val body = Json.parseToJsonElement(seen.last().body).jsonObject
        assertEquals("New", body["title"]!!.jsonPrimitive.content)
        assertEquals("beta", body["assignee"]!!.jsonPrimitive.content)
        assertNull(body["body"])

        assertIs<ApiResult.Success<Unit>>(api.move(url, null, "ops", "t_1", "ready"))
        assertEquals(HttpMethod.Patch, seen.last().method)
        assertEquals(Json.parseToJsonElement("""{"status":"ready"}"""), Json.parseToJsonElement(seen.last().body))
        assertTrue("board=ops" in seen.last().query)

        assertIs<ApiResult.Success<Unit>>(api.assign(url, null, "ops", "t_1", ""))
        assertEquals(Json.parseToJsonElement("""{"assignee":""}"""), Json.parseToJsonElement(seen.last().body))

        api.comment(url, null, "ops", "t_1", " looks good ")
        assertEquals("/api/plugins/kanban/tasks/t_1/comments", seen.last().path)

        api.createBoard(url, null, "q1", "Q1")
        assertEquals(Json.parseToJsonElement("""{"slug":"q1","name":"Q1"}"""), Json.parseToJsonElement(seen.last().body))
        api.renameBoard(url, null, "q1", "Q1 plan")
        assertEquals(HttpMethod.Patch, seen.last().method)
        api.archiveBoard(url, null, "q1")
        assertEquals(HttpMethod.Delete, seen.last().method)
        assertEquals("", seen.last().query, "archive, not a hard delete")
    }
}
