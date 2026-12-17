package dev.hermeskotlin.ui.bots

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.ui.settings.notify3HookSnippet
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(kotlin.time.ExperimentalTime::class)
class Notify3OverdueTest {
    private val bot = Bot(name = "scout")
    private val now = kotlin.time.Instant.parse("2026-12-11T09:10:00Z").toEpochMilliseconds()

    @Test
    fun aRoutinePastItsNextRunNeedsYou() {
        val late = CronJob(id = "brief", profile = "scout", nextRunAt = "2026-12-11T09:00:00Z")
        assertEquals(late, failingRoutines(listOf(bot), listOf(late), now)["scout"])
        // Not late enough, or not on: nothing.
        assertEquals(emptyMap(), failingRoutines(listOf(bot), listOf(late.copy(nextRunAt = "2026-12-11T09:06:00Z")), now))
        assertEquals(emptyMap(), failingRoutines(listOf(bot), listOf(late.copy(state = "paused")), now))
        assertEquals(emptyMap(), failingRoutines(listOf(bot), listOf(late.copy(enabled = false)), now))
    }

    @Test
    fun dismissingAnOverdueRunHidesOnlyThatRun() {
        val late = CronJob(id = "brief", profile = "scout", nextRunAt = "2026-12-11T09:00:00Z")
        val dismissed = bot.copy(uiMeta = JsonObject(mapOf(
            "kyllene-routine-dismissals" to JsonObject(mapOf("scout:brief" to JsonPrimitive("overdue:2026-12-11T09:00:00Z"))),
        )))
        assertEquals(emptyMap(), failingRoutines(listOf(dismissed), listOf(late), now))
        val later = late.copy(nextRunAt = "2026-12-11T09:01:00Z")
        assertEquals(later, failingRoutines(listOf(dismissed), listOf(later), now)["scout"])
    }

    @Test
    fun theHookSnippetNamesTheFourEventsAndTheTopic() {
        val snippet = notify3HookSnippet("https://ntfy.example/hp-0123456789abcdef0123456789abcdef")
        assertTrue(snippet.startsWith("hooks:\n"))
        for (event in listOf("on_session_end", "on_human_input_request", "kanban_task_completed", "kanban_task_blocked")) {
            assertTrue("  $event:\n" in snippet, event)
        }
        assertEquals(4, Regex("kyllene-hook-push.py https://ntfy.example/hp-0123456789abcdef0123456789abcdef").findAll(snippet).count())
    }
}
