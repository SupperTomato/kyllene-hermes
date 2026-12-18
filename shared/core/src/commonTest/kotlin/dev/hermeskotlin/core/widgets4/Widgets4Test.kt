package dev.hermeskotlin.core.widgets4

import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.kanban4.Kanban4BoardView
import dev.hermeskotlin.core.kanban4.Kanban4Column
import dev.hermeskotlin.core.kanban4.Kanban4Task
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class Widgets4Test {

    private fun chat(id: String, title: String?, at: Double) = SessionSummary(id = id, title = title, lastActive = at)

    @Test
    fun chatsPutWaitingOnesFirstAndLinkToThem() {
        val s = widgets4Chats(
            listOf(chat("a", "Older", 100.0), chat("b", "Newest", 900.0), chat("c", null, 500.0)),
            waiting = setOf("a"), nowSeconds = 1_000.0, savedAt = 7,
        )
        assertEquals(listOf("Older", "Newest", "c"), s.rows.map { it.title })
        assertEquals(Widgets4Mark.NeedsYou, s.rows[0].mark)
        assertEquals("hermes://session/a", s.rows[0].link)
        assertEquals("1m", s.rows[1].detail)
        assertEquals(1, s.counts[Widgets4Counts.NEEDS_YOU])
        assertEquals("hermes://session/a%2Fb%20c", widgets4ChatLink("a/b c"))
    }

    @Test
    fun tasksOrderStuckFirstAndCountTheLanes() {
        val view = Kanban4BoardView(
            columns = listOf(
                Kanban4Column("ready", listOf(Kanban4Task("1", "low", status = "ready", priority = 0), Kanban4Task("2", "high", status = "ready", priority = 5))),
                Kanban4Column("running", listOf(Kanban4Task("3", "run", status = "running", assignee = "ops"))),
                Kanban4Column("blocked", listOf(Kanban4Task("4", "stuck", status = "blocked"))),
                Kanban4Column("done", listOf(Kanban4Task("5", "old", status = "done"))),
            ),
        )
        val s = widgets4Tasks(view, 1)
        assertEquals(listOf("stuck", "run", "high", "low"), s.rows.map { it.title })
        assertEquals("@ops", s.rows[1].detail)
        assertEquals(mapOf("running" to 1, "blocked" to 1, "review" to 0, "ready" to 2), s.counts)
        assertFalse(widgets4Tasks(null, 1).available)
    }

    @Test
    fun scheduledPutsFailuresFirstThenSoonest() {
        val jobs = listOf(
            CronJob(id = "1", name = "Later", nextRunAt = "2026-12-19T09:00:00Z"),
            CronJob(id = "2", name = "Sooner", nextRunAt = "2026-12-18T21:30:00Z", scheduleDisplay = "daily"),
            CronJob(id = "3", name = "Broken", lastStatus = "error"),
            CronJob(id = "4", name = "Paused", enabled = false),
        )
        val s = widgets4Scheduled(jobs, 1)
        assertEquals(listOf("Broken", "Sooner", "Later", "Paused"), s.rows.map { it.title })
        assertEquals("21:30 · daily", s.rows[1].detail)
        assertEquals(WORDS_FAILED, s.rows[0].words)
        assertEquals(WORDS_PAUSED, s.rows[3].words)
        assertEquals(1, s.counts[Widgets4Counts.FAILED])
        assertNull(widgets4Clock("tomorrow"))
    }

    @Test
    fun nowShowsWhoNeedsYouElseTheNextJob() {
        val chats = widgets4Chats(listOf(chat("a", "Question", 1.0)), setOf("a"), 10.0, 1)
        val tasks = widgets4Tasks(Kanban4BoardView(listOf(Kanban4Column("running", listOf(Kanban4Task("3", "run", status = "running"))))), 1)
        val jobs = widgets4Scheduled(listOf(CronJob(id = "2", name = "Digest", nextRunAt = "2026-12-18T21:30:00Z")), 1)
        val busy = widgets4Now(chats, tasks, jobs, 1)
        assertEquals(listOf("Question", "run"), busy.rows.map { it.title })
        assertEquals(1, busy.counts[Widgets4Counts.NEEDS_YOU])
        val quiet = widgets4Now(null, null, jobs, 1)
        assertEquals(listOf("Digest"), quiet.rows.map { it.title })
        assertEquals(WORDS_NEXT, quiet.rows.single().words)
        assertEquals(emptyList(), widgets4Now(null, null, null, 1).rows)
    }

    @Test
    fun snapshotsRoundTripAndOldOnesAreIgnored() {
        val s = widgets4Chats(listOf(chat("a", "T", 1.0)), emptySet(), 10.0, 42)
        assertEquals(s, Widgets4Snapshot.decode(s.encode()))
        assertNull(Widgets4Snapshot.decode("not json"))
        assertNull(Widgets4Snapshot.decode(null))
    }
}
