package dev.hermeskotlin.android.phone

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID

/**
 * An alarm or a timer the agent set that Kyllene keeps and rings itself (Settings → Phone tools → Alarms → Kyllene
 * keeps and rings them). [at] is a one-off ring (a timer, or an alarm for a date); a clock alarm has [hour], [minute]
 * and the [days] it repeats on (`mon`…`sun`), none for once. [profile] is the agent that set it, when the gateway said.
 */
@Serializable
data class Tools3KeptAlarm(
    val id: String,
    /** `alarm` or `timer`. */
    val kind: String,
    val label: String? = null,
    val at: Long? = null,
    val hour: Int? = null,
    val minute: Int? = null,
    val days: List<String> = emptyList(),
    val profile: String? = null,
    /** Ringing now. */
    val alerting: Boolean = false,
    /** Snoozed: rings again then, before its own next time. */
    val snoozedUntil: Long? = null,
    /** A timer's length, for the list. */
    val seconds: Int? = null,
)

/** What rings and stops alarms on the phone: AlarmManager and the alarm notification on Android, a fake in tests. */
interface Tools3AlarmRinger {
    /** Whether Android lets Kyllene ring at an exact time ("Alarms & reminders"). */
    fun canSchedule(): Boolean

    fun schedule(alarm: Tools3KeptAlarm, atMillis: Long)

    fun unschedule(id: String)

    fun ring(alarm: Tools3KeptAlarm)

    fun silence(id: String)
}

/**
 * The alarms and timers the agent set that Kyllene rings, kept in the app's encrypted store, so the agent can list and
 * cancel them (the clock app can set alarms for others but never lists or cancels them). Like an alarm clock's: each
 * rings at its exact time through Do Not Disturb with Stop and Snooze; a repeating one sets itself again when stopped,
 * a one-off goes once it rang. Android forgets them on a restart, so [rescheduleAll] sets them all again.
 * After talaria's AlarmBook (dawnforge-lab/talaria, MIT).
 */
class Tools3AlarmBook(
    private val store: KeyValueStore,
    private val ringer: Tools3AlarmRinger,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val editing = Mutex()

    suspend fun all(): List<Tools3KeptAlarm> = editing.withLock { read() }

    /** The alarms [profile] set, or every one for null; soonest first. */
    suspend fun list(profile: String? = null): List<Tools3KeptAlarm> {
        val now = clock()
        return all().filter { profile == null || it.profile == profile }
            .sortedBy { if (it.alerting) 0L else nextRing(it, now, zone()) ?: Long.MAX_VALUE }
    }

    /** A clock alarm at [hour]:[minute] on [days] (none: the next such time, once). */
    suspend fun addClock(hour: Int, minute: Int, days: List<String>, label: String?, profile: String?): Tools3KeptAlarm {
        require(hour in 0..23 && minute in 0..59)
        val repeating = Tools3KeptAlarm(newId(), KIND_ALARM, label, hour = hour, minute = minute, days = WEEKDAYS.filter { it in days }, profile = profile)
        // Once: fixed now, so a phone off then doesn't ring a day late.
        val alarm = if (repeating.days.isEmpty()) {
            repeating.copy(hour = null, minute = null, at = nextRing(repeating.copy(days = WEEKDAYS), clock(), zone()))
        } else repeating
        return add(alarm)
    }

    /** A one-off alarm at [atMillis]. */
    suspend fun addAt(atMillis: Long, label: String?, profile: String?): Tools3KeptAlarm {
        if (atMillis <= clock()) throw PhoneToolException(PAST)
        if (atMillis - clock() > MAX_AHEAD_MS) throw PhoneToolException("An alarm can be set at most a year ahead.")
        return add(Tools3KeptAlarm(newId(), KIND_ALARM, label, at = atMillis, profile = profile))
    }

    /** A timer ringing [seconds] from now. */
    suspend fun addTimer(seconds: Int, label: String?, profile: String?): Tools3KeptAlarm {
        require(seconds in 1..MAX_TIMER_S)
        return add(Tools3KeptAlarm(newId(), KIND_TIMER, label, at = clock() + seconds * 1000L, profile = profile, seconds = seconds))
    }

    /** The alarm [id] goes (and stops ringing); null when there's no such alarm (for [profile], when given). */
    suspend fun cancel(id: String, profile: String? = null): Tools3KeptAlarm? {
        val removed = editing.withLock {
            val list = read()
            val alarm = list.firstOrNull { it.id == id && (profile == null || it.profile == profile) } ?: return@withLock null
            write(list - alarm)
            alarm
        } ?: return null
        ringer.unschedule(removed.id)
        ringer.silence(removed.id)
        return removed
    }

    /** The one [id] is due: it shows as ringing until stopped or snoozed. Null when it's gone (cancelled meanwhile). */
    suspend fun ringing(id: String): Tools3KeptAlarm? {
        val alarm = editing.withLock {
            val list = read()
            val alarm = list.firstOrNull { it.id == id } ?: return@withLock null
            val now = alarm.copy(alerting = true, snoozedUntil = null)
            write(list.map { if (it.id == id) now else it })
            now
        } ?: return null
        ringer.ring(alarm)
        return alarm
    }

    /** Stop: a repeating alarm sets itself for its next day, a one-off goes. */
    suspend fun stop(id: String) {
        val next = editing.withLock {
            val list = read()
            val alarm = list.firstOrNull { it.id == id } ?: return@withLock null
            if (alarm.days.isEmpty()) {
                write(list - alarm)
                null
            } else {
                val again = alarm.copy(alerting = false, snoozedUntil = null)
                write(list.map { if (it.id == id) again else it })
                again
            }
        }
        ringer.silence(id)
        next?.let(::schedule)
    }

    /** Snooze: quiet now, and rings again [minutes] from now. */
    suspend fun snooze(id: String, minutes: Int = SNOOZE_MIN) {
        val snoozed = editing.withLock {
            val list = read()
            val alarm = list.firstOrNull { it.id == id } ?: return@withLock null
            val later = alarm.copy(alerting = false, snoozedUntil = clock() + minutes * 60_000L)
            write(list.map { if (it.id == id) later else it })
            later
        }
        ringer.silence(id)
        snoozed?.let(::schedule)
    }

    /** After a restart, an update or a clock change: every alarm is set again; a one-off missed meanwhile goes. */
    suspend fun rescheduleAll() {
        val now = clock()
        val kept = editing.withLock {
            val list = read()
            val alive = list.filter { it.alerting || nextRing(it, now, zone()) != null }
            if (alive != list) write(alive)
            alive
        }
        kept.filterNot { it.alerting }.forEach(::schedule)
    }

    private suspend fun add(alarm: Tools3KeptAlarm): Tools3KeptAlarm {
        if (!ringer.canSchedule()) throw PhoneToolException(NOT_ALLOWED)
        editing.withLock {
            val list = read()
            if (list.size >= MAX_KEPT) throw PhoneToolException(TOO_MANY)
            write(list + alarm)
        }
        schedule(alarm)
        return alarm
    }

    private fun schedule(alarm: Tools3KeptAlarm) {
        val at = nextRing(alarm, clock(), zone()) ?: return
        ringer.schedule(alarm, at)
    }

    private suspend fun read(): List<Tools3KeptAlarm> =
        store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(LIST, it) }.getOrNull() }.orEmpty()

    private suspend fun write(list: List<Tools3KeptAlarm>) {
        if (list.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(LIST, list))
    }

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    companion object {
        const val KIND_ALARM = "alarm"
        const val KIND_TIMER = "timer"
        const val NOT_ALLOWED = "Android doesn't let Kyllene ring alarms at exact times; the user can allow “Alarms & reminders” in Settings › Phone tools › Alarms."
        const val PAST = "That time has already passed."
        const val TOO_MANY = "Kyllene keeps at most 50 alarms and timers; cancel some first."
        const val NOT_FOUND = "There's no alarm or timer with that id on the phone; list them for the ids."
        const val MAX_KEPT = 50
        const val MAX_TIMER_S = 86_400
        const val SNOOZE_MIN = 10
        private const val MAX_AHEAD_MS = 366L * 24 * 3600 * 1000
        private const val KEY = "phone.tools3.alarms.v1"
        private val LIST = ListSerializer(Tools3KeptAlarm.serializer())
        val WEEKDAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
        val FULL_DAYS = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")

        /** When [alarm] rings next after [nowMs]; null for a one-off already past. */
        fun nextRing(alarm: Tools3KeptAlarm, nowMs: Long, zone: ZoneId): Long? {
            alarm.snoozedUntil?.takeIf { it > nowMs }?.let { return it }
            alarm.at?.let { return it.takeIf { at -> at > nowMs } }
            val hour = alarm.hour ?: return null
            val minute = alarm.minute ?: return null
            val days = alarm.days.mapNotNull { day -> WEEKDAYS.indexOf(day).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) } }
            if (days.isEmpty()) return null
            val start = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
            for (offset in 0..7) {
                val candidate = start.toLocalDate().plusDays(offset.toLong()).atTime(hour, minute).atZone(zone)
                if (candidate.toInstant().toEpochMilli() <= nowMs) continue
                if (candidate.dayOfWeek in days) return candidate.toInstant().toEpochMilli()
            }
            return null
        }

        /**
         * [alarm] as the agent reads it (on both paths): its id, kind, label, state, the next ring as an ISO time with
         * the phone's offset, a clock alarm's time and weekdays, a timer's seconds left.
         */
        fun wire(alarm: Tools3KeptAlarm, nowMs: Long, zone: ZoneId): JsonObject = buildJsonObject {
            put("id", alarm.id)
            put("kind", alarm.kind)
            alarm.label?.let { put("label", it) }
            put(
                "state",
                when {
                    alarm.alerting -> "alerting"
                    alarm.snoozedUntil != null && alarm.snoozedUntil > nowMs -> "snoozed"
                    alarm.kind == KIND_TIMER -> "countdown"
                    else -> "scheduled"
                },
            )
            nextRing(alarm, nowMs, zone)?.let { at ->
                put("fires_at", OffsetDateTime.ofInstant(Instant.ofEpochMilli(at), zone).withNano(0).toString())
                if (alarm.kind == KIND_TIMER) put("remaining_seconds", ((at - nowMs + 999) / 1000).toInt())
            }
            if (alarm.hour != null && alarm.minute != null) put("time", "%02d:%02d".format(Locale.ROOT, alarm.hour, alarm.minute))
            if (alarm.days.isNotEmpty()) {
                put("weekdays", JsonArray(alarm.days.map { JsonPrimitive(FULL_DAYS[WEEKDAYS.indexOf(it)]) }))
            }
            alarm.seconds?.let { put("duration_seconds", it) }
        }

        /** A connector weekday (`monday`) or a short one (`mon`) as the book keeps it; null when it's neither. */
        fun day(name: String): String? {
            val lower = name.trim().lowercase(Locale.ROOT)
            return WEEKDAYS.firstOrNull { lower == it || FULL_DAYS[WEEKDAYS.indexOf(it)] == lower }
        }
    }
}
