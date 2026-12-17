package dev.hermeskotlin.core.composer3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Composer3ScheduleTest {
    /** Thursday 2026-12-17, 14:00, eight hours behind UTC. */
    private val now = Composer3Clock(epochDay = 20_804, hour = 14, minute = 0, offsetMinutes = -480)

    private fun parse(text: String) = Composer3SchedulePhrases.parse(text, now)

    @Test
    fun theCalendarAndTheWeekdayMatchTheDay() {
        assertEquals(Triple(2026, 12, 17), composer3Date(20_804))
        assertEquals(Triple(1970, 1, 1), composer3Date(0))
        assertEquals(Triple(2024, 2, 29), composer3Date(19_782))
        assertEquals(4, now.dayOfWeek)
    }

    @Test
    fun aReminderTomorrowAtTenIsAOneOffInTheDevicesZone() {
        val intent = parse("remind me to call the dentist tomorrow at 10am")!!
        assertEquals(Composer3When.Once(20_805, 10, 0), intent.whenAt)
        assertEquals("call the dentist", intent.task)
        assertTrue(intent.reminder)
        assertEquals("2026-12-18T10:00:00-08:00", intent.whenAt.gatewaySchedule(now.offsetMinutes))
        assertTrue(intent.prompt.startsWith("Reminder for the user: call the dentist."))
        assertEquals("Reminder: call the dentist", intent.name)
    }

    @Test
    fun weekdaysAtNineIsACronLine() {
        val intent = parse("every weekday at 9 check the build")!!
        assertEquals(Composer3When.Days(setOf(1, 2, 3, 4, 5), 9, 0), intent.whenAt)
        assertEquals("check the build", intent.task)
        assertEquals("0 9 * * 1,2,3,4,5", intent.whenAt.gatewaySchedule(0))
        assertEquals(false, intent.reminder)
        assertEquals("check the build", intent.prompt)
    }

    @Test
    fun anIntervalIsEveryHours() {
        val intent = parse("Every 2 hours check the disk space on the NAS")!!
        assertEquals(Composer3When.Every(120), intent.whenAt)
        assertEquals("check the disk space on the NAS", intent.task)
        assertEquals("every 2h", intent.whenAt.gatewaySchedule(0))
        assertEquals("every 30m", Composer3When.Every(30).gatewaySchedule(0))
        assertEquals("every 1d", Composer3When.Every(1_440).gatewaySchedule(0))
    }

    @Test
    fun inTwentyMinutesCountsFromNow() {
        val intent = parse("Remind me in 20 minutes to take the pizza out")!!
        assertEquals(Composer3When.Once(20_804, 14, 20), intent.whenAt)
        assertEquals("take the pizza out", intent.task)
        assertEquals(Composer3When.Once(20_805, 0, 30), Composer3SchedulePhrases.parse("remind me in an hour to sleep", now.copy(hour = 23, minute = 30))!!.whenAt)
    }

    @Test
    fun anEarlyHourWithoutAmOrPmIsTheEvening() {
        assertEquals(Composer3When.Once(20_804, 18, 0), parse("remind me at 6 to call mum")!!.whenAt)
        assertEquals(Composer3When.Once(20_805, 9, 30), parse("remind me at 9:30 to stretch")!!.whenAt)
        assertEquals(Composer3When.Once(20_804, 21, 0), parse("remind me tonight to lock the door")!!.whenAt)
    }

    @Test
    fun aRepeatAtTheEndWithAClockTimeCounts() {
        val intent = parse("Summarize my inbox every morning at 8am")!!
        assertEquals(Composer3When.Days((1..7).toSet(), 8, 0), intent.whenAt)
        assertEquals("Summarize my inbox", intent.task)
        assertEquals("0 8 * * *", intent.whenAt.gatewaySchedule(0))
    }

    @Test
    fun namedDaysRepeat() {
        val intent = parse("every monday and friday at 5pm send the weekly report")!!
        assertEquals(Composer3When.Days(setOf(1, 5), 17, 0), intent.whenAt)
        assertEquals("send the weekly report", intent.task)
        assertEquals("0 17 * * 1,5", intent.whenAt.gatewaySchedule(0))
        // Sunday is 0 in a cron line.
        assertEquals("0 10 * * 0", parse("every sunday at 10am water the plants")!!.whenAt.gatewaySchedule(0))
    }

    @Test
    fun aNamedDayOnceIsTheNextOne() {
        // Thursday now: Monday is four days on; Thursday itself, its time gone, is next week's.
        assertEquals(Composer3When.Once(20_808, 9, 0), parse("remind me on monday to renew the domain")!!.whenAt)
        assertEquals(Composer3When.Once(20_811, 9, 0), parse("remind me thursday at 9am to pay rent")!!.whenAt)
    }

    @Test
    fun ordinaryMessagesAreNotSchedules() {
        assertNull(parse("what's the weather today"))
        assertNull(parse("what did I do every day last week"))
        assertNull(parse("remind me to buy milk"))
        assertNull(parse("/cron list"))
        assertNull(parse(""))
        // Today at a time already gone can't be scheduled.
        assertNull(parse("remind me today at 9am to stretch"))
    }

    @Test
    fun aScheduleVerbStartsOne() {
        val intent = parse("schedule a daily backup check at 7pm")!!
        assertEquals(Composer3When.Days((1..7).toSet(), 19, 0), intent.whenAt)
        assertEquals("backup check", intent.task)
    }
}
