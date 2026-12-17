package dev.hermeskotlin.android.phone

import dev.hermeskotlin.core.phone.tools3.Tools3KeptAlarm
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Alarms Kyllene keeps: set, listed per agent, rung, stopped, snoozed, cancelled, set again after a restart. */
class Tools3AlarmBookTest {
    private val zone: ZoneId = ZoneOffset.UTC

    /** Monday 2026-12-14 06:00 UTC. */
    private var now = LocalDateTime.of(2026, 12, 14, 6, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private class FakeRinger(var allowed: Boolean = true) : Tools3AlarmRinger {
        val scheduled = mutableMapOf<String, Long>()
        val ringing = mutableSetOf<String>()
        override fun canSchedule() = allowed
        override fun schedule(alarm: Tools3KeptAlarm, atMillis: Long) { scheduled[alarm.id] = atMillis }
        override fun unschedule(id: String) { scheduled.remove(id) }
        override fun ring(alarm: Tools3KeptAlarm) { ringing += alarm.id }
        override fun silence(id: String) { ringing -= id }
    }

    private fun at(day: Int, hour: Int, minute: Int) = LocalDateTime.of(2026, 12, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun aOneOffClockAlarmRingsAtTheNextSuchTimeAndGoesOnceStopped() = runTest {
        val ringer = FakeRinger()
        val book = Tools3AlarmBook(InMemoryKeyValueStore(), ringer, { now }, { zone })
        val early = book.addClock(5, 30, emptyList(), "Gym", "default")
        assertEquals(at(15, 5, 30), ringer.scheduled[early.id], "05:30 has passed today: tomorrow")
        val later = book.addClock(7, 0, emptyList(), null, "default")
        assertEquals(at(14, 7, 0), ringer.scheduled[later.id])

        assertNotNull(book.ringing(later.id))
        assertTrue(later.id in ringer.ringing)
        book.stop(later.id)
        assertTrue(later.id !in ringer.ringing)
        assertEquals(listOf(early.id), book.list().map { it.id })
    }

    @Test
    fun aRepeatingAlarmSetsItselfForItsNextDayWhenStoppedAndSnoozeRingsAgainLater() = runTest {
        val ringer = FakeRinger()
        val book = Tools3AlarmBook(InMemoryKeyValueStore(), ringer, { now }, { zone })
        val weekdays = book.addClock(6, 30, listOf("fri", "mon"), null, null)
        assertEquals(listOf("mon", "fri"), weekdays.days)
        assertEquals(at(14, 6, 30), ringer.scheduled[weekdays.id])

        now = at(14, 6, 30)
        book.ringing(weekdays.id)
        book.snooze(weekdays.id)
        assertEquals(at(14, 6, 40), ringer.scheduled[weekdays.id])
        now = at(14, 6, 40)
        book.ringing(weekdays.id)
        book.stop(weekdays.id)
        assertEquals(at(18, 6, 30), ringer.scheduled[weekdays.id], "Friday next")
        assertEquals(1, book.list().size)
    }

    @Test
    fun eachAgentListsAndCancelsOnlyItsOwn() = runTest {
        val ringer = FakeRinger()
        val book = Tools3AlarmBook(InMemoryKeyValueStore(), ringer, { now }, { zone })
        val mine = book.addTimer(600, "Tea", "default")
        val theirs = book.addTimer(60, null, "work")
        assertEquals(listOf(mine.id), book.list("default").map { it.id })
        assertNull(book.cancel(theirs.id, "default"))
        assertEquals(mine.id, book.cancel(mine.id, "default")?.id)
        assertTrue(mine.id !in ringer.scheduled)
        assertEquals(listOf(theirs.id), book.list().map { it.id }, "the herald-push path lists every one")
    }

    @Test
    fun theAgentReadsATimerWithItsTimeLeftAndAnAlarmWithItsWeekdays() = runTest {
        val book = Tools3AlarmBook(InMemoryKeyValueStore(), FakeRinger(), { now }, { zone })
        val timer = book.addTimer(90, "Eggs", null)
        val wire = Tools3AlarmBook.wire(timer, now + 30_000, zone)
        assertEquals(JsonPrimitive("countdown"), wire["state"])
        assertEquals(JsonPrimitive(60), wire["remaining_seconds"])
        assertEquals(JsonPrimitive("2026-12-14T06:01:30Z"), wire["fires_at"])

        val alarm = book.addClock(7, 5, listOf("sat", "sun"), null, null)
        val out = Tools3AlarmBook.wire(alarm, now, zone)
        assertEquals(JsonPrimitive("07:05"), out["time"])
        assertEquals(JsonArray(listOf(JsonPrimitive("saturday"), JsonPrimitive("sunday"))), out["weekdays"])
        assertEquals("tue", Tools3AlarmBook.day("Tuesday"))
        assertNull(Tools3AlarmBook.day("someday"))
    }

    @Test
    fun withoutExactAlarmsNothingIsKeptAndAPastTimeIsRefused() = runTest {
        val ringer = FakeRinger(allowed = false)
        val book = Tools3AlarmBook(InMemoryKeyValueStore(), ringer, { now }, { zone })
        assertFailsWith<PhoneToolException> { book.addTimer(60, null, null) }
        assertTrue(book.list().isEmpty())
        ringer.allowed = true
        assertFailsWith<PhoneToolException> { book.addAt(now - 1, null, null) }
    }

    @Test
    fun aRestartSetsThemAllAgainAndDropsAOneOffMissedMeanwhile() = runTest {
        val store = InMemoryKeyValueStore()
        val book = Tools3AlarmBook(store, FakeRinger(), { now }, { zone })
        val missed = book.addTimer(60, null, null)
        val kept = book.addClock(8, 0, listOf("mon", "tue"), null, null)
        now = at(14, 9, 0)
        val ringer = FakeRinger()
        val again = Tools3AlarmBook(store, ringer, { now }, { zone })
        again.rescheduleAll()
        assertEquals(listOf(kept.id), again.list().map { it.id })
        assertEquals(at(15, 8, 0), ringer.scheduled[kept.id])
        assertTrue(missed.id !in ringer.scheduled)
    }
}
