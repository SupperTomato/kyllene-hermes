package dev.hermeskotlin.ui.apiserver

import dev.hermeskotlin.ui.components.LocalMoment
import dev.hermeskotlin.ui.components.TimeWords
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Jobs tab's next run: near ones by day, later ones by date (polish9). */
class ApiServerNextRunTest {
    private val words = NextRunWords("Next run today at %1\$s", "Next run tomorrow at %1\$s", "Next run %1\$s at %2\$s")
    private val time = TimeWords()

    // 2026-12-18 was a Friday (day 5); epoch day 20805.
    private val now = LocalMoment(epochDay = 20805, year = 2026, month = 12, day = 18, dayOfWeek = 5, hour = 14, minute = 0)

    private fun at(daysAhead: Long, year: Int = 2026, month: Int = 12, day: Int = 18 + daysAhead.toInt(), hour: Int = 8) =
        LocalMoment(20805 + daysAhead, year, month, day, ((4 + daysAhead) % 7 + 1).toInt(), hour, 0)

    @Test
    fun nearRunsSayTheirDay() {
        assertEquals("Next run today at 20:00", apiServerNextRun(at(0, hour = 20), now, true, words, time))
        assertEquals("Next run tomorrow at 08:00", apiServerNextRun(at(1), now, true, words, time))
        assertEquals("Next run Monday at 8:00 AM", apiServerNextRun(at(3), now, false, words, time))
    }

    @Test
    fun laterRunsSayTheirDate() {
        assertEquals("Next run Dec 28 at 08:00", apiServerNextRun(at(10, day = 28), now, true, words, time))
        assertEquals("Next run Jan 2, 2027 at 08:00", apiServerNextRun(at(15, year = 2027, month = 1, day = 2), now, true, words, time))
    }
}
