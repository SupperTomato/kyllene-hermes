package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Hermes Desktop's tool-run line (run-summary.ts, tool-render-class.ts, summarize-command.ts) and reasoning time. */
class ToolRunSummaryTest {

    private fun tool(id: String, name: String, input: String? = null, failed: Boolean = false) =
        ToolActivity(id, name, input = input, failed = failed, completed = true)

    @Test
    fun editsAndOtherCardsSplitTheRunInTheOrderTheyRan() {
        val tools = listOf(
            tool("1", "read_file"), tool("2", "terminal"), tool("3", "patch"), tool("4", "search_files"), tool("5", "clarify"),
        )

        assertEquals(listOf(listOf("1", "2"), listOf("3"), listOf("4"), listOf("5")), ToolRuns.split(tools).map { run -> run.map { it.id } })
    }

    @Test
    fun clausesComeInDesktopsOrderCountedOrNamed() {
        val summary = ToolRuns.summarize(
            listOf(
                tool("1", "terminal", "npm test"),
                tool("2", "read_file", """{"path":"src/ui/App.kt"}"""),
                tool("3", "terminal", "make", failed = true),
                tool("4", "web_search", """{"query":"compose  lazy   list"}"""),
                tool("5", "web_extract", """{"urls":["https://www.example.org/a","https://example.org/b"]}"""),
            ),
        )

        assertEquals(
            listOf(
                ToolRunClause.Named(ToolRunCategory.Explore, "App.kt"),
                ToolRunClause.Named(ToolRunCategory.Search, "“compose lazy list”"),
                ToolRunClause.Counted(ToolRunCategory.Read, 2),
                ToolRunClause.Counted(ToolRunCategory.Run, 2),
            ),
            summary.clauses,
        )
        assertEquals(1, summary.failed)
    }

    @Test
    fun aSingleCommandIsStillCountedAndSkillsReadAsLoaded() {
        val summary = ToolRuns.summarize(listOf(tool("1", "terminal", "ls"), tool("2", "skill_view", "deploy"), tool("3", "skills_list")))

        assertEquals(
            listOf(
                ToolRunClause.SkillsLoaded(1, "deploy"),
                ToolRunClause.SkillsListed,
                ToolRunClause.Counted(ToolRunCategory.Run, 1),
            ),
            summary.clauses,
        )
    }

    @Test
    fun browserToolsAndUnknownOnesHaveTheirOwnClauses() {
        assertEquals(ToolRunCategory.Interact, ToolRuns.category("browser_click"))
        assertEquals(ToolRunCategory.Browse, ToolRuns.category("browser_navigate"))
        assertEquals(ToolRunCategory.Other, ToolRuns.category("mcp_thing"))
        assertEquals("c.txt", ToolRuns.basename("a\\b/c.txt"))
    }

    @Test
    fun aCommandLineReadsWithoutItsPlumbing() {
        assertEquals(ShellSummary("npm test", 0), ShellSummary.of("""cd /tmp/app && npm test 2>&1 | tail -20; echo "exit=$?""""))
        assertEquals(ShellSummary("./gradlew build", 1), ShellSummary.of("export JAVA_HOME=/x; ./gradlew build && git status"))
        assertEquals(ShellSummary("echo 'a && b'", 0), ShellSummary.of("echo 'a && b'"))
        assertEquals(ShellSummary("cd /tmp", 0), ShellSummary.of("cd /tmp"))
        assertEquals(ShellSummary("cd a && cd b", 0), ShellSummary.of("cd a && cd b"))
        assertEquals(ShellSummary("", 0), ShellSummary.of(null))
    }

    @Test
    fun aReasoningBlockIsTimedFromItsFirstTokenToWhatFollows() {
        val streaming = ChatState(running = true, messages = listOf(ChatMessage.Assistant("r1", streaming = true)))

        val thinking = streaming.copy(messages = listOf(ChatMessage.Assistant("r1", reasoning = "Hmm", streaming = true)))
            .withReasoningTime("reasoning.delta", Json.parseToJsonElement("""{"text":"Hmm"}""").jsonObject, 100.0)
        val more = thinking.withReasoningTime("reasoning.delta", Json.parseToJsonElement("""{"text":" more"}""").jsonObject, 104.0)
        val done = more.withReasoningTime("message.delta", Json.parseToJsonElement("""{"text":"Answer"}""").jsonObject, 112.5)

        val reply = done.messages.single() as ChatMessage.Assistant
        assertEquals(listOf(ReasoningSpan(0, 12.5)), reply.reasoningSpans)
        assertNull(done.openReasoning)
        assertEquals(12.5, reply.thoughtSeconds())
        assertNull(reply.thoughtSeconds(5, 10))
    }

    @Test
    fun replaysWithoutReceiptTimesAndStoredRepliesStayUntimed() {
        val streaming = ChatState(running = true, messages = listOf(ChatMessage.Assistant("r1", reasoning = "x", streaming = true)))

        assertNull(streaming.withReasoningTime("reasoning.delta", Json.parseToJsonElement("""{"text":"x"}""").jsonObject, null).openReasoning)
        assertNull(ChatMessage.Assistant("r2", reasoning = "old").thoughtSeconds())
    }
}
