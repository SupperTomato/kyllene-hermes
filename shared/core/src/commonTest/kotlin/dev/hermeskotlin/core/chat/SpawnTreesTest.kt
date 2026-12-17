package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpawnTreesTest {

    /** A tree as the TUI saves it (ui-tui SubagentProgress records). */
    private val tuiTree = Json.parseToJsonElement(
        """
        {"session_id":"stored-1","finished_at":1700000100,"label":"Research · Write","subagents":[
          {"id":"sa-1","parentId":null,"goal":"Research prices","status":"completed","index":0,"depth":0,"model":"m1",
           "toolCount":3,"tools":["web_search: tea prices","web_extract"],"summary":"Found 3 shops","durationSeconds":12.5,
           "filesWritten":["/tmp/prices.csv"],"notes":[],"thinking":[],"taskCount":1},
          {"id":"sa-2","parentId":"sa-1","goal":"Check one shop","status":"failed","index":0,"depth":1,"toolCount":1,"tools":[]},
          {"id":"sa-3","parentId":null,"goal":"Write it up","status":"running","index":1,"depth":0,"toolCount":0,"tools":[]},
          {"goal":"no id, left out"}
        ]}
        """.trimIndent(),
    ).jsonObject

    @Test
    fun aSavedTreeReadsBackAsSubagents() {
        val subagents = spawnTreeSubagents(tuiTree)
        assertEquals(listOf("sa-1", "sa-2", "sa-3"), subagents.map { it.id })
        assertEquals(
            Subagent(
                id = "sa-1",
                goal = "Research prices",
                status = SubagentStatus.Done,
                model = "m1",
                toolCount = 3,
                activity = listOf("web_search: tea prices", "web_extract"),
                summary = "Found 3 shops",
                durationSeconds = 12.5,
                filesWritten = listOf("/tmp/prices.csv"),
            ),
            subagents[0],
        )
        assertEquals("sa-1", subagents[1].parentId)
        assertEquals(SubagentStatus.Failed, subagents[1].status)
        // Saved while it ran: nothing watches it now.
        assertEquals(SubagentStatus.Unwatched, subagents[2].status)
        assertEquals(1, subagents[2].taskIndex)
    }

    @Test
    fun savedParamsAreInTheTuisShape() {
        val subagents = spawnTreeSubagents(tuiTree)
        val params = spawnTreeSaveParams("stored-1", subagents, 1700000200.0)
        assertEquals("stored-1", params["session_id"]!!.jsonPrimitive.content)
        assertEquals("Research prices · Write it up", params["label"]!!.jsonPrimitive.content)
        val saved = params["subagents"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("completed", "failed", "running"), saved.map { it["status"]!!.jsonPrimitive.content })
        assertEquals(listOf(0, 1, 0), saved.map { it["depth"]!!.jsonPrimitive.content.toInt() })
        // What it writes reads back the same.
        assertEquals(subagents, spawnTreeSubagents(params))
    }

    private class FakeGateway {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        var unsupported = false
        val trees = mutableMapOf<String, JsonObject>()

        suspend fun request(method: String, params: JsonObject): JsonElement {
            calls += method to params
            if (unsupported) throw RpcException(-32601, "method not found")
            return when (method) {
                "spawn_tree.list" -> {
                    val session = params["session_id"]!!.jsonPrimitive.content
                    JsonObject(mapOf("entries" to JsonArray(trees.filterKeys { it.startsWith("$session/") }.map { (path, tree) ->
                        JsonObject(mapOf("path" to JsonPrimitive(path), "finished_at" to (tree["finished_at"] ?: JsonPrimitive(0))))
                    })))
                }
                "spawn_tree.load" -> trees[params["path"]!!.jsonPrimitive.content] ?: JsonObject(emptyMap())
                "spawn_tree.save" -> {
                    val path = "${params["session_id"]!!.jsonPrimitive.content}/${trees.size}.json"
                    trees[path] = params
                    JsonObject(mapOf("path" to JsonPrimitive(path)))
                }
                else -> JsonObject(emptyMap())
            }
        }
    }

    @Test
    fun treesAreReadUnderTheStoredAndTheRuntimeIdNewestFirst() = runTest {
        val gateway = FakeGateway()
        gateway.trees["stored-1/a.json"] = tuiTree
        gateway.trees["rt-9/b.json"] = JsonObject(
            mapOf(
                "finished_at" to JsonPrimitive(1800000000),
                "subagents" to Json.parseToJsonElement("""[{"id":"sa-1","goal":"Newer copy","status":"failed"},{"id":"sa-9","goal":"From the TUI","status":"completed"}]"""),
            ),
        )
        val restored = SpawnTreeArchive().restore(gateway::request, "stored-1", "rt-9")
        // The newer tree's copy of sa-1 wins.
        assertEquals(listOf("sa-1", "sa-9", "sa-2", "sa-3"), restored.map { it.id })
        assertEquals("Newer copy", restored.first().goal)
    }

    @Test
    fun aTurnsFinishedSubagentsAreSavedOnceAndNotSavedAgainAfterARestore() = runTest {
        val gateway = FakeGateway()
        val archive = SpawnTreeArchive()
        val done = Subagent("a", goal = "One", status = SubagentStatus.Done)
        val live = Subagent("b", goal = "Two", status = SubagentStatus.Running)

        assertTrue(archive.save(gateway::request, "stored-1", listOf(done, live), 100.0))
        val saved = gateway.trees.values.single()["subagents"]!!.jsonArray
        assertEquals(listOf("a"), saved.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        // Nothing new finished: nothing more to save.
        assertFalse(archive.save(gateway::request, "stored-1", listOf(done, live), 101.0))
        assertTrue(archive.save(gateway::request, "stored-1", listOf(done, live.copy(status = SubagentStatus.Done)), 102.0))
        assertEquals(2, gateway.trees.size)

        // A new chat object for the same chat: what it read back isn't saved again.
        val reopened = SpawnTreeArchive()
        val restored = reopened.restore(gateway::request, "stored-1", null)
        assertEquals(setOf("a", "b"), restored.map { it.id }.toSet())
        assertFalse(reopened.save(gateway::request, "stored-1", restored, 200.0))
    }

    @Test
    fun aGatewayWithoutTheMethodsIsAskedOnce() = runTest {
        val gateway = FakeGateway().apply { unsupported = true }
        val archive = SpawnTreeArchive()
        assertTrue(archive.restore(gateway::request, "stored-1", "rt-1").isEmpty())
        assertFalse(archive.save(gateway::request, "stored-1", listOf(Subagent("a", status = SubagentStatus.Done)), 1.0))
        assertEquals(1, gateway.calls.size)
    }

    @Test
    fun restoredSubagentsDontReplaceOnesTheChatKnows() {
        val state = ChatState(subagents = listOf(Subagent("sa-1", goal = "Live copy", status = SubagentStatus.Running)))
        val merged = state.withRestoredSubagents(spawnTreeSubagents(tuiTree))
        assertEquals(listOf("sa-2", "sa-3", "sa-1"), merged.subagents.map { it.id })
        assertEquals("Live copy", merged.subagents.last().goal)
    }
}
