package dev.hermeskotlin.wear

import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.WatchChat
import dev.hermeskotlin.wearlink.WatchRing
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Luna's tile counts only what the watch knows, and the watch's moon is the phone's moon. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LunaWatchTileTest {

    private val today = LocalDate.of(2026, 12, 17)

    private fun at(day: LocalDate, hour: Int): Double = day.atTime(hour, 0).toEpochSecond(ZoneOffset.UTC).toDouble()

    @Test
    fun theTileCountsTodaysChatsAndNotOlderOnesOrBots() {
        val list = ChatList(
            chats = listOf(
                WatchChat("a", "Morning", at(today, 8)),
                WatchChat("b", "Lunch", at(today, 12)),
                WatchChat("c", "Yesterday", at(today.minusDays(1), 22)),
                WatchChat("d", "Never"),
            ),
        )
        assertEquals(2, chatsActiveOn(list, today, ZoneOffset.UTC))
        assertEquals(1, chatsActiveOn(list, today.minusDays(1), ZoneOffset.UTC))
    }

    @Test
    fun ringsCountAsApprovalsOrQuestions() {
        val rings = listOf(
            WatchRing("1", "c", "A", approval = true),
            WatchRing("2", "c", "B", approval = true),
            WatchRing("3", "c", "C"),
            // An agent that wants to talk is a question, not an approval.
            WatchRing("4", "c", "D", approval = true, agent = true),
        )
        assertEquals(2 to 2, ringCounts(rings))
    }

    @Test
    fun theTileShowsAtMostTwoChipsChatsFirst() {
        assertEquals(emptyList(), lunaTileChips(LunaTileCounts()))
        assertEquals(
            listOf(R.plurals.luna_wear_tile_chats, R.plurals.luna_wear_tile_approvals),
            lunaTileChips(LunaTileCounts(chatsToday = 2, approvals = 1, questions = 3)).map { it.label },
        )
        assertEquals(
            listOf(R.plurals.luna_wear_tile_approvals, R.plurals.luna_wear_tile_questions),
            lunaTileChips(LunaTileCounts(approvals = 1, questions = 3)).map { it.label },
        )
        assertEquals(listOf(4), lunaTileChips(LunaTileCounts(questions = 4)).map { it.count })
    }

    @Test
    fun todaysCountIsForgottenTheNextDay() {
        val notes = LunaTileNotes(RuntimeEnvironment.getApplication())
        assertTrue(notes.noteChats(3, today))
        assertFalse(notes.noteChats(3, today), "the same count again changes nothing on the tile")
        assertEquals(3, notes.chatsToday(today))
        assertEquals(0, notes.chatsToday(today.plusDays(1)))
        assertTrue(notes.noteChats(0, today.plusDays(1)))
    }

    @Test
    fun theWatchsMoonMatchesPublishedPhases() {
        fun moon(y: Int, m: Int, d: Int, h: Int, min: Int) =
            WatchMoonPhase.at(ZonedDateTime.of(y, m, d, h, min, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli())
        // Full moons (2025-03-14 06:55 and 2026-03-03 11:38 UTC, both eclipses) and new moons (2025-03-29 10:58 and
        // 2026-02-17 12:01 UTC).
        assertTrue(moon(2025, 3, 14, 6, 55).litFraction > 0.97)
        assertTrue(moon(2026, 3, 3, 11, 38).litFraction > 0.97)
        assertTrue(moon(2025, 3, 29, 10, 58).litFraction < 0.03)
        assertTrue(moon(2026, 2, 17, 12, 1).litFraction < 0.03)
        // First quarter, 2025-03-06 16:32 UTC: half lit and waxing; a few days after full, waning.
        val quarter = moon(2025, 3, 6, 16, 32)
        assertTrue(kotlin.math.abs(quarter.litFraction - 0.5) < 0.06 && quarter.waxing)
        assertFalse(moon(2025, 3, 18, 0, 0).waxing)
    }
}
