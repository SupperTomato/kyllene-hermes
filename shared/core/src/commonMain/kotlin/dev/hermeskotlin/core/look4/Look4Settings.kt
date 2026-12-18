package dev.hermeskotlin.core.look4

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Appearance3SavedTheme
import dev.hermeskotlin.core.settings.withAppearance3Theme
import kotlinx.serialization.Serializable

/**
 * Round 4's look settings. The schedule is off until set up.
 */
@Serializable
data class Look4Settings(
    /** The app switches between saved themes by the time of day ([slots]). Off until turned on. */
    val schedule: Boolean = false,
    /** The day's parts, each from its start (minute of the day) with the saved theme it shows; a blank theme skips it. */
    val slots: List<Look4Slot> = LOOK4_DEFAULT_SLOTS,
    /**
     * The part of the day whose theme was last put on (`<epoch day>|<slot id>`): each part's theme goes on once, when it
     * starts, so a theme picked by hand meanwhile stays until the next part begins.
     */
    val appliedPart: String = "",
    /** The colours before the latest reply palette, for Undo. */
    val undo: Appearance3SavedTheme? = null,
    /** Use a talking avatar during voice chat. */
    val avatar: Boolean = false,
    /** Model selected on this device. */
    val avatarModel: Look4AvatarModel = Look4AvatarModel.Round,
)

@Serializable
enum class Look4AvatarModel { Round, Cloud, Droplet }

/** One part of the day: [id] (morning, evening, night), from [startMinute] (0..1439), showing saved theme [themeId]. */
@Serializable
data class Look4Slot(val id: String, val startMinute: Int, val themeId: String = "")

/** Morning from 07:00, evening from 18:00, night from 22:00, none with a theme yet. */
val LOOK4_DEFAULT_SLOTS: List<Look4Slot> = listOf(
    Look4Slot(Look4Slots.MORNING, 7 * 60),
    Look4Slot(Look4Slots.EVENING, 18 * 60),
    Look4Slot(Look4Slots.NIGHT, 22 * 60),
)

object Look4Slots {
    const val MORNING = "morning"
    const val EVENING = "evening"
    const val NIGHT = "night"
}

/** The part of the day that is on at [minuteOfDay] and the day it began ([epochDay] or the one before); null with none set. */
data class Look4Part(val slot: Look4Slot, val startedOnDay: Long) {
    val key: String get() = "$startedOnDay|${slot.id}"
}

/**
 * The part of the day showing at [minuteOfDay] of [epochDay]: the set part ([Look4Slot.themeId] not blank) that started
 * last, wrapping to yesterday's last one before today's first. Null when no part has a theme.
 */
fun look4PartAt(slots: List<Look4Slot>, minuteOfDay: Int, epochDay: Long): Look4Part? {
    val set = slots.filter { it.themeId.isNotBlank() }.sortedBy { it.startMinute.coerceIn(0, MINUTES_A_DAY - 1) }
    if (set.isEmpty()) return null
    val today = set.lastOrNull { it.startMinute.coerceIn(0, MINUTES_A_DAY - 1) <= minuteOfDay }
    return if (today != null) Look4Part(today, epochDay) else Look4Part(set.last(), epochDay - 1)
}

/**
 * What the schedule does at [minuteOfDay] of [epochDay]: [settings] with the current part's theme put on, once per part,
 * or null to change nothing. Nothing while it's off, while the E Ink look is on (that look replaces every colour), while
 * a reply is coming ([busy]: never mid-reply; it waits for the turn to end), or when the part's theme was deleted.
 */
fun look4ScheduleStep(settings: AppSettings, minuteOfDay: Int, epochDay: Long, busy: Boolean): AppSettings? {
    val look = settings.look4
    if (!look.schedule || settings.eInk4.enabled || busy) return null
    val saved = settings.appearance3.savedThemes.associateBy { it.id }
    val part = look4PartAt(look.slots.filter { it.themeId in saved }, minuteOfDay, epochDay) ?: return null
    if (part.key == look.appliedPart) return null
    val theme = saved.getValue(part.slot.themeId)
    return settings.withAppearance3Theme(theme).copy(look4 = settings.look4.copy(appliedPart = part.key))
}

/** [settings] with [slotId]'s theme set to [themeId] (blank: skip that part) and its part to be put on again. */
fun AppSettings.withLook4SlotTheme(slotId: String, themeId: String): AppSettings =
    copy(look4 = look4.copy(slots = look4.slots.map { if (it.id == slotId) it.copy(themeId = themeId) else it }, appliedPart = ""))

/** [settings] with [slotId] starting at [minute]. */
fun AppSettings.withLook4SlotStart(slotId: String, minute: Int): AppSettings =
    copy(look4 = look4.copy(slots = look4.slots.map { if (it.id == slotId) it.copy(startMinute = minute.mod(MINUTES_A_DAY)) else it }, appliedPart = ""))

private const val MINUTES_A_DAY = 24 * 60
