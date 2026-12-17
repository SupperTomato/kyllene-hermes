package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.phone.inQuietWindow
import dev.hermeskotlin.core.settings.EntryAutomation3CarAction
import dev.hermeskotlin.core.settings.EntryAutomation3Settings

/**
 * Context triggers (R3-17-1, R3-13-6): the phone starting to charge at night, the car's Bluetooth audio connecting, a
 * calendar event ending. Each is off until its own switch is on, watches only system broadcasts and alarms, and sends
 * its prompt (a paid turn) at most once per cooldown. Behaviour after Petasos's context triggers (AGPL: reimplemented)
 * and jarvis-hermes's BluetoothAutoManager (no licence: reimplemented).
 */
enum class Entry3Trigger(val key: String) {
    Charging("charging"),
    Car("car"),
    Meeting("meeting"),
}

/** The prompts a trigger sends while its own is left blank. */
object Entry3TriggerPrompts {
    const val CHARGING = "I'm plugging my phone in for the night. Give me a short wrap-up of today and what's on tomorrow."
    const val CAR = "I've just got in the car. Brief me: what's next on my calendar, anything urgent, and the traffic if you can tell."
    const val MEETING = "My meeting \"%s\" just ended. Help me follow up: list the decisions and next steps I should note."
}

/** The prompt [trigger] sends under [settings], with [eventTitle] for a meeting. */
fun EntryAutomation3Settings.entry3Prompt(trigger: Entry3Trigger, eventTitle: String? = null): String = when (trigger) {
    Entry3Trigger.Charging -> chargingPrompt.trim().ifEmpty { Entry3TriggerPrompts.CHARGING }
    Entry3Trigger.Car -> carPrompt.trim().ifEmpty { Entry3TriggerPrompts.CAR }
    Entry3Trigger.Meeting -> {
        val title = eventTitle?.trim()?.take(MAX_TITLE).orEmpty().ifEmpty { "untitled" }
        val own = meetingPrompt.trim()
        when {
            own.isEmpty() -> Entry3TriggerPrompts.MEETING.replace("%s", title)
            "%s" in own -> own.replace("%s", title)
            else -> "$own\n\nMeeting: $title"
        }
    }
}

/** Whether [trigger]'s switch is on. */
fun EntryAutomation3Settings.entry3On(trigger: Entry3Trigger): Boolean = when (trigger) {
    Entry3Trigger.Charging -> chargingTrigger
    Entry3Trigger.Car -> carTrigger
    Entry3Trigger.Meeting -> meetingTrigger
}

/** Whether the phone plugged in at [minuteOfDay] (this phone's clock) counts as \"for the night\". */
fun EntryAutomation3Settings.entry3InChargingWindow(minuteOfDay: Int): Boolean =
    // An empty window (from == until) is the whole day: someone who set it so wants it always.
    chargingFrom == chargingUntil || inQuietWindow(chargingFrom, chargingUntil, minuteOfDay)

/**
 * Whether a trigger that last fired at [lastFiredMs] (null: never) may fire at [nowMs] after [cooldownMinutes]. A clock
 * set back (last fired in the future) doesn't keep it quiet for good.
 */
fun entry3CooledDown(lastFiredMs: Long?, nowMs: Long, cooldownMinutes: Int): Boolean {
    if (lastFiredMs == null || lastFiredMs > nowMs) return true
    return nowMs - lastFiredMs >= cooldownMinutes.coerceIn(MIN_COOLDOWN_MIN, MAX_COOLDOWN_MIN) * 60_000L
}

/**
 * Whether the Bluetooth device [address] with major/full class [deviceClass] (Android's BluetoothClass values; null when
 * it didn't say) is the car under [settings]: one of the picked devices, or, with none picked, any device that says it is
 * car audio or a hands-free kit. Headphones never count unless picked.
 */
fun EntryAutomation3Settings.entry3IsCar(address: String?, deviceClass: Int?): Boolean {
    if (carDevices.isNotEmpty()) return address != null && carDevices.any { it.equals(address, ignoreCase = true) }
    return deviceClass == CLASS_CAR_AUDIO || deviceClass == CLASS_HANDSFREE
}

/** What the car connecting does now: nothing while the trigger is off. */
fun EntryAutomation3Settings.entry3CarConnected(): EntryAutomation3CarAction? = if (carTrigger) carAction else null

/**
 * Whether the car disconnecting ends the voice chat: only one the car's connecting started ([startedByCar]), still on,
 * with the setting on. A chat the user started stays.
 */
fun EntryAutomation3Settings.entry3EndsOnDisconnect(startedByCar: Boolean, voiceChatOn: Boolean): Boolean =
    carTrigger && carEndOnDisconnect && carAction == EntryAutomation3CarAction.VoiceChat && startedByCar && voiceChatOn

/** A calendar event, as the meeting trigger reads it: when it ends and what it's called. */
data class Entry3Event(val id: Long, val title: String?, val endMs: Long, val allDay: Boolean = false)

/**
 * The next event to end after [nowMs] that the meeting trigger waits for: not all-day ones (they end at midnight), not
 * ones that end within [GRACE_MS] of now already (fired or about to), and only within [horizonMs].
 */
fun entry3NextMeetingEnd(events: List<Entry3Event>, nowMs: Long, horizonMs: Long = MEETING_HORIZON_MS): Entry3Event? =
    events.asSequence()
        .filter { !it.allDay && it.endMs > nowMs + GRACE_MS && it.endMs - nowMs <= horizonMs }
        .minByOrNull { it.endMs }

/** Whether an alarm for the event [event] that went off at [nowMs] is still that event's end (it wasn't moved meanwhile). */
fun entry3MeetingEndedNow(event: Entry3Event, nowMs: Long): Boolean = nowMs >= event.endMs - GRACE_MS && nowMs - event.endMs <= LATE_MS

/** Android's BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO and AUDIO_VIDEO_HANDSFREE. */
const val CLASS_CAR_AUDIO = 0x0420
const val CLASS_HANDSFREE = 0x0408

private const val MAX_TITLE = 120
private const val MIN_COOLDOWN_MIN = 1
private const val MAX_COOLDOWN_MIN = 24 * 60

/** An event ending this close to now counts as ending now. */
private const val GRACE_MS = 30_000L

/** An alarm this late (the phone asleep in Doze) still fires the trigger; later, the moment has passed. */
private const val LATE_MS = 20 * 60_000L

/** How far ahead the meeting trigger looks; a calendar change or the alarm itself looks again. */
const val MEETING_HORIZON_MS = 36 * 60 * 60_000L
