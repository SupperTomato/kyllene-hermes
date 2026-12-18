package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.phone.PhoneTool
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The connector's operations and the grant each needs (`device/bridge.py` OPERATIONS), the Health categories an agent
 * may read or log, and the contact details it may see. Android answers every operation but the Reminders ones, which
 * have no Android store (the connector's README says Android answers `unavailable`).
 */
object PhoneAccessOps {
    const val CALENDAR_READ = "calendar.read"
    const val CALENDAR_WRITE = "calendar.write"
    const val CONTACTS_READ = "contacts.read"
    const val LOCATION_READ = "location.read"
    const val HEALTH_READ = "health.read"
    const val HEALTH_WRITE = "health.write"
    const val ALARMS = "alarms.manage"
    const val REMINDERS_READ = "reminders.read"
    const val REMINDERS_WRITE = "reminders.write"

    val OPERATIONS: Map<String, String> = mapOf(
        "calendar.events" to CALENDAR_READ, "calendar.create" to CALENDAR_WRITE,
        "reminders.list" to REMINDERS_READ, "reminders.create" to REMINDERS_WRITE,
        "reminders.complete" to REMINDERS_WRITE, "reminders.update" to REMINDERS_WRITE,
        "health.summary" to HEALTH_READ, "health.log" to HEALTH_WRITE,
        "location.current" to LOCATION_READ, "contacts.search" to CONTACTS_READ,
        "alarms.list" to ALARMS, "alarms.create" to ALARMS, "timers.start" to ALARMS, "alarms.cancel" to ALARMS,
    )

    /** The operations that change something on the phone. */
    val WRITES = setOf("calendar.create", "reminders.create", "reminders.complete", "reminders.update", "health.log",
        "alarms.create", "timers.start", "alarms.cancel")

    /** The grants this phone can serve, in the order the page lists them. */
    val GRANTS = listOf(CALENDAR_READ, CALENDAR_WRITE, CONTACTS_READ, LOCATION_READ, HEALTH_READ, HEALTH_WRITE, ALARMS)

    val CONTACT_FIELDS = listOf("phone", "email", "birthday", "address")

    /** The Health categories an agent may log, with their fixed units (the connector's `mobile_health_log`). */
    val HEALTH_WRITE_METRICS = listOf("water", "caffeine", "dietary_energy", "protein", "carbohydrates", "fat", "sugar", "fiber",
        "sodium", "weight", "body_fat", "mindful_minutes")

    /** Every Health category the connector names; [HEALTH_UNSUPPORTED] have no Health Connect record type. */
    val HEALTH_METRICS = listOf("steps", "walking_running_distance", "cycling_distance", "flights_climbed", "active_energy",
        "resting_energy", "exercise_minutes", "stand_minutes", "heart_rate", "resting_heart_rate", "walking_heart_rate",
        "heart_rate_variability", "vo2_max", "respiratory_rate", "blood_oxygen", "blood_pressure", "blood_glucose",
        "wrist_temperature", "lean_body_mass", "body_mass_index", "height", "sleep", "workouts") + HEALTH_WRITE_METRICS

    /** Named by the connector, but Health Connect keeps nothing for them on Android. */
    val HEALTH_UNSUPPORTED = setOf("stand_minutes", "walking_heart_rate", "wrist_temperature", "body_mass_index", "cycling_distance",
        "mindful_minutes")

    /** The categories the page offers for reading: the ones Health Connect has. */
    val HEALTH_READABLE: List<String> get() = HEALTH_METRICS.filter { it !in HEALTH_UNSUPPORTED }

    /** The categories the page offers for logging. */
    val HEALTH_LOGGABLE: List<String> get() = HEALTH_WRITE_METRICS.filter { it !in HEALTH_UNSUPPORTED }

    /** The phone tool whose switch (Settings → Phone tools) a grant also needs: the switches stay the upper bound. */
    fun toolFor(grant: String): PhoneTool? = when (grant) {
        CALENDAR_READ, CALENDAR_WRITE -> PhoneTool.Calendar
        CONTACTS_READ -> PhoneTool.Contacts
        LOCATION_READ -> PhoneTool.Location
        HEALTH_READ, HEALTH_WRITE -> PhoneTool.Health
        ALARMS -> PhoneTool.Alarms
        else -> null
    }

    fun toolForOperation(operation: String): PhoneTool? = OPERATIONS[operation]?.let(::toolFor)

    /** The grants a herald-push tool comes under, for limiting it per agent; empty for a tool no grant covers. */
    fun grantsFor(tool: PhoneTool): Set<String> = when (tool) {
        PhoneTool.Calendar -> setOf(CALENDAR_READ, CALENDAR_WRITE)
        PhoneTool.Contacts -> setOf(CONTACTS_READ)
        PhoneTool.Location, PhoneTool.Geofences -> setOf(LOCATION_READ)
        PhoneTool.Health -> setOf(HEALTH_READ, HEALTH_WRITE)
        PhoneTool.Alarms -> setOf(ALARMS)
        // Round 3's tools: a grant of their own each, on this phone only (PhoneTools3).
        else -> setOfNotNull(dev.hermeskotlin.core.phone.tools3.PhoneTools3.grantFor(tool))
    }
}

/**
 * What one agent (a Hermes profile) may use on this phone: its [grants] and their scope, the [calendars] shared with it
 * (each read-only or [ConnectorCalendar.writable]), the Health categories it may read and log, and the contact details
 * it may see. Every agent starts with none: an agent with no entry has no access through the connector.
 */
@Serializable
data class PhoneAgentAccess(
    val profile: String,
    val grants: Set<String> = emptySet(),
    val calendars: List<ConnectorCalendar> = emptyList(),
    val healthRead: Set<String> = emptySet(),
    val healthWrite: Set<String> = emptySet(),
    val contactFields: Set<String> = emptySet(),
) {
    /**
     * The grants registered: the ones given, whose phone tool is switched on, and whose scope isn't empty (as the
     * connector drops them too). Calendar writing also needs a writable shared calendar.
     */
    fun effectiveGrants(enabled: Set<PhoneTool>): Set<String> = grants.filterTo(LinkedHashSet()) { grant ->
        val tool = PhoneAccessOps.toolFor(grant) ?: return@filterTo false
        tool in enabled && when (grant) {
            PhoneAccessOps.CALENDAR_READ -> calendars.isNotEmpty()
            PhoneAccessOps.CALENDAR_WRITE -> calendars.any { it.writable }
            PhoneAccessOps.HEALTH_READ -> healthRead.isNotEmpty()
            PhoneAccessOps.HEALTH_WRITE -> healthWrite.isNotEmpty()
            PhoneAccessOps.CONTACTS_READ -> contactFields.isNotEmpty()
            else -> true
        }
    }

    fun scope(): ConnectorScope = ConnectorScope(
        calendarIds = calendars.map { it.id }.distinct().sorted().take(MAX_CALENDARS),
        calendars = calendars.distinctBy { it.id }.sortedBy { it.id }.take(MAX_CALENDARS).map { it.copy(title = it.title.take(300)) },
        healthMetrics = healthRead.filter { it in PhoneAccessOps.HEALTH_METRICS }.sorted(),
        healthWriteMetrics = healthWrite.filter { it in PhoneAccessOps.HEALTH_WRITE_METRICS }.sorted(),
        contactFields = contactFields.filter { it in PhoneAccessOps.CONTACT_FIELDS }.sorted(),
    )

    fun registration(name: String, token: String, enabled: Set<PhoneTool>): ConnectorRegistration =
        ConnectorRegistration(name.take(128).ifBlank { "Android phone" }, effectiveGrants(enabled).sorted(), token, scope())

    /**
     * Why this phone refuses [operation] with [arguments] for this agent, or null when it may run. The phone checks again
     * what the gateway checked when it queued the request: the user may have narrowed access since, and the phone's
     * own choices are the ones that count.
     */
    fun refusal(operation: String, arguments: JsonObject, enabled: Set<PhoneTool>): String? {
        val grant = PhoneAccessOps.OPERATIONS[operation] ?: return "This phone doesn't know that operation."
        if (grant == PhoneAccessOps.REMINDERS_READ || grant == PhoneAccessOps.REMINDERS_WRITE) return REMINDERS_UNAVAILABLE
        if (grant !in effectiveGrants(enabled)) return NOT_SHARED
        val shared = calendars.map { it.id }.toSet()
        return when (operation) {
            "calendar.events" -> {
                val asked = arguments.strings("calendar_ids") ?: return "calendar_ids is a list of calendar ids."
                if (asked.any { it !in shared }) "One or more calendars are not shared with this agent." else null
            }
            "calendar.create" -> {
                val id = arguments.string("calendar_id")
                when {
                    id == null -> null
                    calendars.none { it.id == id } -> "That calendar is not shared with this agent."
                    calendars.none { it.id == id && it.writable } -> "That calendar is shared read-only with this agent."
                    else -> null
                }
            }
            "health.summary" -> {
                val asked = arguments.strings("metrics") ?: return "metrics is a list of Health categories."
                if (asked.any { it !in healthRead }) "One or more Health categories are not shared with this agent." else null
            }
            "health.log" -> {
                val entries = arguments["entries"] as? JsonArray ?: return "entries is a list of 1 to 20 entries."
                val metrics = entries.map { ((it as? JsonObject)?.get("metric") as? JsonPrimitive)?.contentOrNull }
                if (metrics.any { it == null || it !in healthWrite }) "Logging one or more of these Health categories is not shared with this agent." else null
            }
            "contacts.search" -> {
                val asked = arguments.strings("fields") ?: return "fields is a list of contact details."
                if (asked.any { it !in contactFields }) "One or more contact details are not shared with this agent." else null
            }
            else -> null
        }
    }

    /** The calendars a read covers: the ones asked for among the shared ones, else every shared one. */
    fun calendarsFor(arguments: JsonObject): List<String> {
        val asked = arguments.strings("calendar_ids").orEmpty()
        val shared = calendars.map { it.id }
        return if (asked.isEmpty()) shared else asked.filter { it in shared }
    }

    /** The calendar a new event goes in: the one named when it's writable, else the only (or first) writable one. */
    fun calendarForCreate(arguments: JsonObject): ConnectorCalendar? {
        val id = arguments.string("calendar_id")
        return if (id != null) calendars.firstOrNull { it.id == id && it.writable } else calendars.firstOrNull { it.writable }
    }

    /** The contact details an answer carries: the ones asked for, else every shared one. */
    fun contactFieldsFor(arguments: JsonObject): Set<String> =
        arguments.strings("fields")?.takeIf { it.isNotEmpty() }?.filterTo(LinkedHashSet()) { it in contactFields } ?: contactFields

    /** Whether this entry lets the agent use the herald-push [tool]; tools no grant covers aren't limited here. */
    fun allowsHeraldPushTool(tool: PhoneTool): Boolean {
        val needed = PhoneAccessOps.grantsFor(tool)
        return needed.isEmpty() || needed.any { it in grants }
    }

    companion object {
        const val MAX_CALENDARS = 128
        const val NOT_SHARED = "The user hasn't shared this with the current agent on the phone."
        const val REMINDERS_UNAVAILABLE = "Android has no Reminders: there is nothing to read or change on this phone."
    }
}

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The strings of list [name]: empty when it isn't there, null when it's there but isn't a list of strings. */
private fun JsonObject.strings(name: String): List<String>? {
    val value = this[name]?.takeIf { it !is JsonNull } ?: return emptyList()
    val list = value as? JsonArray ?: return null
    return list.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null }
}
