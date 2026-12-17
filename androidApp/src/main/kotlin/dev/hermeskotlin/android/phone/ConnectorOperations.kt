package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import dev.hermeskotlin.android.R
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.ConnectorCalendar
import dev.hermeskotlin.core.phone.access.ConnectorRunner
import dev.hermeskotlin.core.phone.access.ConnectorUnavailable
import dev.hermeskotlin.core.phone.access.DeviceCalendars
import dev.hermeskotlin.core.phone.access.PeopleBook
import dev.hermeskotlin.core.phone.access.PhoneAccessOps
import dev.hermeskotlin.core.phone.access.PhoneAgentAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * The connector's operations on Android, each mapped onto the phone tool that already does it, so the same switches,
 * permissions and ask-before-acting rules apply on both paths: `calendar.*` on the Calendar tool (only the calendars
 * shared with the agent), `contacts.search` on the Contacts tool and the people list, `location.current` on Location,
 * `alarms.create` and `timers.start` on the clock app as Alarms does, and `health.*` on Health Connect. Times come in
 * ISO 8601 with a zone and are read on the phone's clock.
 */
class ConnectorOperations(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val people: PeopleBook,
) : ConnectorRunner, DeviceCalendars {

    private val calendar = CalendarTool(context, confirmations)
    private val contacts = ContactsTool(context)
    private val location = LocationTool(context)
    private val alarms = AlarmTool(context, confirmations)

    /** Alarms Kyllene keeps (round 3), which the agent can list and cancel. */
    private val kept = Tools3Alarms(context, confirmations)
    private val healthRead = HealthConnectSummary(context)
    private val healthLog = HealthConnectLog(context, confirmations)

    override suspend fun run(operation: String, arguments: JsonObject, access: PhoneAgentAccess): JsonElement = withContext(Dispatchers.IO) {
        PhoneAccessOps.toolForOperation(operation)?.let(confirmations::checkEnabled)
        when (operation) {
            "calendar.events" -> calendarEvents(arguments, access)
            "calendar.create" -> calendarCreate(arguments, access)
            "contacts.search" -> contactsSearch(arguments, access)
            "location.current" -> location.run(JsonObject(emptyMap())).let { place ->
                // The names the connector's apps use, beside the tool's own.
                JsonObject(place + mapOf("timestamp" to (place["measured_at"] ?: JsonNull), "accuracy" to (place["accuracy_m"] ?: JsonNull)))
            }
            "alarms.create" -> alarmCreate(arguments, access.profile)
            "timers.start" -> timerStart(arguments, access.profile)
            // Answered from the alarms Kyllene keeps; unavailable as before while they go to the clock app.
            "alarms.list" -> kept.connectorList(access.profile)
            "alarms.cancel" -> kept.connectorCancel(arguments, access.profile)
            "health.summary" -> {
                val asked = (arguments["metrics"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
                val metrics = (asked?.takeIf { it.isNotEmpty() } ?: access.healthRead.toList()).filter { it in access.healthRead }
                healthRead.summary(arguments, metrics)
            }
            "health.log" -> healthLog.log(arguments)
            else -> throw ConnectorUnavailable(PhoneAgentAccess.REMINDERS_UNAVAILABLE)
        }
    }

    private fun calendarEvents(arguments: JsonObject, access: PhoneAgentAccess): JsonObject {
        val from = local(arguments, "start") ?: throw PhoneToolException("start is an ISO 8601 date and time with timezone.")
        val to = local(arguments, "end") ?: throw PhoneToolException("end is an ISO 8601 date and time with timezone.")
        if (Duration.between(from, to) > Duration.ofDays(31)) throw PhoneToolException("A range covers at most 31 days.")
        val listed = calendar.list(
            buildJsonObject {
                put("from", from.format(LOCAL))
                put("to", to.format(LOCAL))
            },
            calendarIds = access.calendarsFor(arguments),
        )
        val events = (listed["events"] as? JsonArray).orEmpty()
        if (events.size <= MAX_EVENTS) return listed
        return JsonObject(
            listed + mapOf(
                "events" to JsonArray(events.take(MAX_EVENTS)),
                "note" to JsonPrimitive("Only the first $MAX_EVENTS of ${events.size} events; ask for a shorter range for the rest."),
            ),
        )
    }

    private suspend fun calendarCreate(arguments: JsonObject, access: PhoneAgentAccess): JsonObject {
        val target = access.calendarForCreate(arguments) ?: throw ConnectorUnavailable("No calendar shared with this agent can be added to.")
        val start = local(arguments, "start") ?: throw PhoneToolException("start is an ISO 8601 date and time with timezone.")
        val end = local(arguments, "end") ?: throw PhoneToolException("end is an ISO 8601 date and time with timezone.")
        val args = buildJsonObject {
            arguments["title"]?.let { put("title", it) }
            arguments["notes"]?.let { put("notes", it) }
            put("start", start.format(LOCAL))
            put("end", end.format(LOCAL))
        }
        val id = target.id.toLongOrNull() ?: throw ConnectorUnavailable("That calendar isn't on this phone any more.")
        return JsonObject(calendar.add(args, target = id) + ("calendar_id" to JsonPrimitive(target.id)))
    }

    private fun contactsSearch(arguments: JsonObject, access: PhoneAgentAccess): JsonObject {
        val query = (arguments["query"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= 200 } ?: throw PhoneToolException("query is a name, email address or phone number.")
        val limit = (arguments["limit"] as? JsonPrimitive)?.doubleOrNull?.toInt()?.coerceIn(1, 10) ?: 5
        val fields = access.contactFieldsFor(arguments)
        // The people the user picked first: they come with who they are to the user.
        val picked = PeopleBook.matching(people.value.value, query, limit).map { PeopleBook.answer(it, fields) }
        val names = picked.mapNotNull { (it["name"] as? JsonPrimitive)?.content }.toSet()
        val found = contacts.search(query, limit, fields).filter { (it["name"] as? JsonPrimitive)?.content !in names }
        return buildJsonObject {
            put("contacts", JsonArray((picked + found).take(limit)))
            if (!contacts.allowed()) put("note", "Only the people list on the phone was searched: Kyllene can't read the whole address book.")
        }
    }

    private suspend fun alarmCreate(arguments: JsonObject, profile: String): JsonObject {
        val label = (arguments["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val time = (arguments["time"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        // Kept by Kyllene, an alarm can be for any date: it rings at that moment, not at a time of day.
        if (time == null && kept.inApp()) {
            val at = (arguments["at"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                ?: throw PhoneToolException("at is an ISO 8601 date and time with timezone.")
            val shown = DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
                .withZone(ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(at))
            val question = if (label == null) confirmations.text(R.string.phone_alarm_question, shown)
            else confirmations.text(R.string.phone_alarm_question_label, shown, label)
            return kept.setAt(at, label?.takeIf { it.isNotBlank() }, profile, question)
        }
        val (hour, minute) = if (time != null) {
            val parts = time.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull()
            val m = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size != 2 || h == null || m == null) throw PhoneToolException("time is a 24-hour HH:MM time on the phone's clock.")
            h to m
        } else {
            val at = local(arguments, "at") ?: throw PhoneToolException("An alarm needs either at (a date and time) or time (HH:MM).")
            val ahead = Duration.between(LocalDateTime.now(), at)
            // The clock app sets an alarm by time of day: it rings at the next one, so only the next 24 hours say when.
            if (ahead.isNegative || ahead > Duration.ofHours(24)) {
                throw ConnectorUnavailable("The phone's clock app sets alarms by time of day, so only an alarm within the next 24 hours can be set for a date.")
            }
            at.hour to at.minute
        }
        val days = (arguments["weekdays"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.take(3)?.lowercase(Locale.ROOT) }
        return alarms.run(
            buildJsonObject {
                put("kind", "alarm")
                put("hour", hour)
                put("minute", minute)
                if (!days.isNullOrEmpty()) put("days", JsonArray(days.map(::JsonPrimitive)))
                if (label != null) put("label", label)
            },
            profile,
        )
    }

    private suspend fun timerStart(arguments: JsonObject, profile: String): JsonObject {
        val seconds = (arguments["duration_seconds"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.toInt()
            ?: throw PhoneToolException("A timer needs duration_seconds between 1 and 86400.")
        val label = (arguments["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        return alarms.run(
            buildJsonObject {
                put("kind", "timer")
                put("seconds", seconds)
                if (label != null) put("label", label)
            },
            profile,
        )
    }

    override suspend fun list(): List<ConnectorCalendar> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return@withContext emptyList()
        }
        val columns = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        class Row(val id: Long, val name: String, val account: String?, val writable: Boolean)
        val rows = mutableListOf<Row>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, columns, "${CalendarContract.Calendars.VISIBLE} = 1", null,
            "${CalendarContract.Calendars._ID} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                rows += Row(
                    c.getLong(0),
                    c.getString(1)?.takeIf { it.isNotBlank() } ?: "Calendar",
                    c.getString(2)?.takeIf { it.isNotBlank() },
                    c.getInt(3) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR,
                )
            }
        }
        rows.map { r ->
            val same = rows.count { it.name == r.name } > 1
            ConnectorCalendar(r.id.toString(), if (same && r.account != null) "${r.name} (${r.account})" else r.name, r.writable)
        }
    }

    /** A connector time (ISO 8601 with its zone) on this phone's clock; null when it doesn't read as one. */
    private fun local(arguments: JsonObject, name: String): LocalDateTime? {
        val text = (arguments[name] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        return try {
            OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
        } catch (e: DateTimeParseException) {
            null
        }
    }

    private companion object {
        const val MAX_EVENTS = 50
        val LOCAL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT)
    }
}
