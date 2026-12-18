package dev.hermeskotlin.ui.chatnav4

import dev.hermeskotlin.core.chat.Waiting
import dev.hermeskotlin.core.sessions.LiveSession
import dev.hermeskotlin.core.sessions.LiveStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Whom a bot's run is for (chatnav4 item 8). */
class ChatNav4RunForTest {
    @Test
    fun aRunIsForARoutineAnotherBotOrTheUser() {
        assertEquals(BotRunFor.Routine, botRunForSource("cron"))
        assertEquals(BotRunFor.Bot, botRunForSource("bot_room"))
        assertEquals(BotRunFor.Bot, botRunForSource("Subagent"))
        assertEquals(BotRunFor.User, botRunForSource("telegram"))
        assertEquals(BotRunFor.User, botRunForSource(null))
    }

    @Test
    fun aBotsRunComesFromItsProfilesRunningSessions() {
        val rows = listOf(
            LiveSession("r1", LiveStatus.Working, title = "Morning digest", profile = "ops", source = "cron"),
            LiveSession("r2", LiveStatus.Idle, title = "Old", profile = "ops", source = "desktop"),
            LiveSession("r3", LiveStatus.Waiting, title = "Deploy", profile = null, source = "desktop"),
        )
        assertEquals(BotRun(BotRunFor.Routine, "Morning digest"), botRunOf("ops", rows))
        assertEquals(BotRunFor.User, botRunOf("default", rows)?.forWhom)
        assertNull(botRunOf("scribe", rows))
        // The user's run comes first when there are several.
        val both = rows + LiveSession("r4", LiveStatus.Working, title = "Fix it", profile = "ops", source = "desktop")
        assertEquals(BotRunFor.User, botRunOf("ops", both)?.forWhom)
    }
}
