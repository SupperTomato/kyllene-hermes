package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionMessage
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProactiveIdeasGoalsTest {
    private val url = GatewayUrl.parse("https://hermes.example.test")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun ideasReadOnlyAllowedChatsAndLearnFromDismissalsAndRatings() = runTest {
        var now = 1_000_000_000_000L
        val read = mutableListOf<String>()
        var prompt = ""
        val ideas = ProactiveIdeas(
            ProactiveStore(InMemoryKeyValueStore()),
            messages = { _, _, session, _ ->
                read += session
                listOf(SessionMessage(role = "user", content = JsonPrimitive("I'll call the plumber tomorrow"), timestamp = 1.0))
            },
            writer = { _, p, _ ->
                prompt = p
                """{"cards":[{"title":"Call the plumber","detail":"You said you would.","kind":"step","chat":":s1","quote":"call the plumber"},
                            {"title":"Read this","kind":"weird","chat":":secret"}]}"""
            },
            now = { now },
        )
        val model = ProactiveModel(null, null)
        val none = ideas.refresh(url, emptyList(), emptyList(), 8, "today", model, null, { "t" })
        assertTrue(none.cards.isEmpty() && read.isEmpty(), "nothing is read or asked with no chats allowed")
        val first = ideas.refresh(url, listOf(":s1" to "Home"), emptyList(), 8, "today", model, null, { "t" })
        assertEquals(listOf("s1"), read)
        assertEquals(listOf("Call the plumber", "Read this"), first.cards.map { it.title })
        assertEquals(":s1", first.cards[0].chat)
        assertNull(first.cards[1].chat, "a chat that wasn't allowed isn't linked")
        assertEquals("step", first.cards[1].kind)
        now += 3_600_000
        ideas.refresh(url, listOf(":s1" to "Home"), emptyList(), 8, "today", model, null, { "t" })
        assertEquals(1, read.size, "not due yet")
        ideas.change(url) { s, at -> s.dismiss(s.cards[0], at).rate(s.cards[1], 1, at) }
        val forced = ideas.refresh(url, listOf(":s1" to "Home"), emptyList(), 8, "today", model, null, { "t" }, force = true)
        assertTrue("Do not suggest these again" in prompt && "call the plumber" in prompt.lowercase())
        assertTrue("found cards like these useful: Read this" in prompt)
        assertEquals(listOf("Read this"), forced.shown.map { it.title }, "the dismissed card stays away")
        // Dismissals are forgotten after 90 days.
        assertTrue(forced.pruned(now + 91 * 86_400_000L).dismissed.isEmpty())
    }

    @Test
    fun goalsComeFromThePluginAndItsAbsenceIsSaid() = runTest {
        var body = ""
        val api = ProactiveGoalsApi(createHttpClient(MockEngine { request ->
            when (request.method) {
                HttpMethod.Get -> respond(
                    """{"goals":[{"id":"g1","title":"Run 1000 km","owner":"user","current":340,"target":1000,"unit":"km","status":"On track"},
                                 {"id":"g2","title":"Tidy the backups","owner":"agent","milestones":[{"title":"a","done":true},{"title":"b"}]}]}""",
                    HttpStatusCode.OK, json,
                )
                HttpMethod.Post -> {
                    body = request.body.toByteArray().decodeToString()
                    respond("""{"goal":{"id":"g3","title":"New"}}""", HttpStatusCode.OK, json)
                }
                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }))
        val goals = assertIs<ProactiveGoalsResult.Loaded>(api.list(url)).goals
        assertEquals("340 / 1000 km", proactiveMeasure(goals[0]))
        assertEquals(0.34, goals[0].progress)
        assertTrue(goals[1].byAgent)
        assertEquals(0.5, goals[1].progress)
        val made = assertIs<ApiResult.Success<ProactiveGoal?>>(api.create(url, ProactiveGoal(title = "New"))).value
        assertEquals("g3", made?.id)
        assertTrue("\"title\":\"New\"" in body)
        val missing = ProactiveGoalsApi(createHttpClient(MockEngine { respond("""{"detail":"Not Found"}""", HttpStatusCode.NotFound, json) }))
        assertIs<ProactiveGoalsResult.NoPlugin>(missing.list(url))
    }

    @Test
    fun taskLinesSplitOutsideCodeAndTheNamedNoteIsFound() {
        val report = """
            Daily plan
            File: `~/notes/2026-12-17.md`
            - [ ] Call **Sam**
              - [x] Book room
            ```
            - [ ] not a task
            ```
            Done.
        """.trimIndent()
        val parts = proactiveReportParts(report)
        val tasks = parts.filterIsInstance<ProactiveReportPart.Task>()
        assertEquals(listOf("Call **Sam**", "Book room"), tasks.map { it.text })
        assertEquals(listOf(false, true), tasks.map { it.done })
        assertEquals(1, tasks[1].indent)
        assertTrue((parts.last() as ProactiveReportPart.Text).markdown.contains("not a task"))
        assertEquals("~/notes/2026-12-17.md", proactiveReportFile(report))
        assertNull(proactiveReportFile("- [ ] a\nSee `/a.md` and `/b.md`"), "two files: which one isn't clear")
        assertEquals("/only.md", proactiveReportFile("- [ ] a\nfrom `/only.md`"))
    }

    @Test
    fun aTickChangesTheNoteOnlyWhenTheLineIsThereOnce() = runTest {
        val (flipped, ok) = proactiveFlipTask("# Today\n- [ ] Call sam.\n- [ ] Other", "call **Sam**", done = true)
        assertEquals(ProactiveTickOutcome.Written, ok)
        assertEquals("# Today\n- [x] Call sam.\n- [ ] Other", flipped)
        assertEquals(ProactiveTickOutcome.NotFound, proactiveFlipTask("- [ ] Other", "Call Sam", true).second)
        assertEquals(ProactiveTickOutcome.Ambiguous, proactiveFlipTask("- [ ] Call Sam\n* [x] call sam", "Call Sam", true).second)

        var note = "- [ ] Call Sam\n"
        var writes = 0
        val outcome = proactiveTickInNote(
            "/n.md", "Call Sam", true,
            read = { ApiResult.Success(FileText(note, note.length.toLong(), truncated = false, binary = false)) },
            write = { _, text -> writes++; note = text; ApiResult.Success(text.length.toLong()) },
        )
        assertEquals(ProactiveTickOutcome.Written, outcome)
        assertEquals("- [x] Call Sam\n", note)
        assertEquals(1, writes)
        // The note moved on between the read and the write: nothing is written.
        var reads = 0
        val conflict = proactiveTickInNote(
            "/n.md", "Call Sam", false,
            read = { reads++; val t = if (reads == 1) "- [x] Call Sam" else "- [x] Call Sam\n- [ ] new"; ApiResult.Success(FileText(t, 1, false, false)) },
            write = { _, _ -> error("must not write") },
        )
        assertEquals(ProactiveTickOutcome.Conflict, conflict)
        assertIs<FileSaveOutcome>(FileSaveOutcome.Unchanged)
    }

    @Test
    fun activityRowsComeFromTheChatsWithoutThePlugin() = runTest {
        val reader = ProactiveActivityReader(
            plugin = { _, _ -> ApiResult.Failed(404, "") },
            chats = { _, _, _ -> listOf(SessionSummary("c1", title = "Trip", lastActive = 500.0, source = "telegram"), SessionSummary("old", lastActive = 1.0)) },
            messages = { _, _, _, _ ->
                listOf(
                    SessionMessage(role = "user", content = JsonPrimitive("Book a train\nfor Friday"), timestamp = 100.0),
                    SessionMessage(role = "assistant", content = JsonPrimitive("Booked the 9:10 train to the coast. Seat 42."), timestamp = 110.0),
                    SessionMessage(role = "user", content = JsonPrimitive("Thanks"), timestamp = 200.0),
                )
            },
        )
        val result = reader.read(url, listOf(null), sinceSeconds = 50.0)
        assertEquals(ProactiveActivityReader.From.Chats, result.from)
        assertEquals(listOf("Thanks", "Book a train"), result.rows.map { it.title })
        assertEquals("unanswered", result.rows[0].status)
        assertEquals("Booked the 9:10 train to the coast.", result.rows[1].summary)
        assertEquals("telegram", result.rows[1].source)
        val plugin = ProactiveActivityReader(
            plugin = { _, _ -> ApiResult.Success("""{"tasks":[{"at":300,"title":"Checked mail","summary":"Two new","status":"done","session_id":"x"}]}""") },
            chats = { _, _, _ -> error("not read") },
            messages = { _, _, _, _ -> error("not read") },
        )
        val fromPlugin = plugin.read(url, listOf(null), 50.0)
        assertEquals(ProactiveActivityReader.From.Plugin, fromPlugin.from)
        assertEquals("Two new", fromPlugin.rows.single().summary)
    }
}
