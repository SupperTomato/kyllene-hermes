package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.phone.inQuietWindow
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.mutedChatKey
import kotlinx.serialization.Serializable

/**
 * What a finished reply to a prompt sent from another device (Hermes Desktop, the Webapp, Kyllene on a computer)
 * does on this phone: notify [Always] (as before), only [WhenAway] from that device, or [Never]. Approvals and
 * questions notify whatever this says: the turn can't go on without them.
 */
@Serializable
enum class Notify3DesktopReplies { Always, WhenAway, Never }

/**
 * What quiet hours ([AppSettings.quietFrom] to [AppSettings.quietUntil], the window the agent's calls use) do to
 * notifications: nothing ([Off]), every notification arrives without a sound ([Silent]), or everything but
 * approvals and questions is held and told as one "while you were away" notification when they end ([Digest]).
 */
@Serializable
enum class Notify3QuietMode { Off, Silent, Digest }

/** The short sound a finished reply plays, made in the app (no audio files). */
@Serializable
enum class Notify3Tone { Chime, Ding, Pop }

/**
 * What one notification is about, for the rules that decide how it's told ([Notify3Policy]). [Request] is an
 * approval, a question or a secret the turn waits on; [Automation] a cron run, a delivery or a hook alert about
 * one; [System] the gateway going away and coming back; [Test] a notification the user asked for; [CheckIn] a
 * proactive check-in or the daily brief speaking up.
 */
enum class Notify3Kind { Reply, Request, Bot, Room, Automation, System, Subagent, Kanban, Queued, Test, Other, CheckIn, ScreenUse }

/** How a notification is told. */
enum class Notify3Verdict {
    /** As it is. */
    Post,

    /** Shown, without a sound or a buzz. */
    Silent,

    /** Not shown now: kept for the digest at the end of quiet hours. */
    Hold,

    /** Not shown at all: its category is off. */
    Drop,
}

/** The rules of the notification settings, over the stored [AppSettings]; pure, so the phone and the tests share them. */
object Notify3Policy {
    /**
     * How a [kind] notification is told at [minuteOfDay] (this phone's clock), when [postedToday] notifications
     * already went out today. Requests always get through (silently in quiet hours with [Notify3QuietMode.Silent]);
     * what the user asked for ([Notify3Kind.Test]) always as it is.
     */
    fun decide(settings: AppSettings, kind: Notify3Kind, minuteOfDay: Int, postedToday: Int = 0): Notify3Verdict {
        if (kind == Notify3Kind.Test) return Notify3Verdict.Post
        if (!categoryOn(settings, kind)) return Notify3Verdict.Drop
        val quiet = settings.notifyQuietMode != Notify3QuietMode.Off &&
            inQuietWindow(settings.quietFrom, settings.quietUntil, minuteOfDay)
        if (kind == Notify3Kind.Request) {
            return if (quiet && settings.notifyQuietMode == Notify3QuietMode.Silent) Notify3Verdict.Silent else Notify3Verdict.Post
        }
        if (quiet) return if (settings.notifyQuietMode == Notify3QuietMode.Digest) Notify3Verdict.Hold else Notify3Verdict.Silent
        // Past the day's cap a chatty agent goes quiet: still shown, without a sound.
        if (settings.notifyDailyCap > 0 && postedToday >= settings.notifyDailyCap) return Notify3Verdict.Silent
        return Notify3Verdict.Post
    }

    /** Whether a [kind] notification is wanted at all: its switch in Settings › Notifications. */
    fun categoryOn(settings: AppSettings, kind: Notify3Kind): Boolean = when (kind) {
        Notify3Kind.Automation -> settings.notifyAutomations
        Notify3Kind.System -> settings.notifyGatewayStatus
        Notify3Kind.Subagent -> settings.notifySubagents
        Notify3Kind.Kanban -> settings.notifyKanban
        Notify3Kind.Queued -> settings.notifyQueuedPrompts
        // A check-in's or the daily brief's run (core/proactive): a switch of its own.
        Notify3Kind.CheckIn -> settings.proactive.notifyCheckIns
        // A bot starting to use its browser or screen (rooms-bots): off unless turned on.
        Notify3Kind.ScreenUse -> settings.roomsBots.notifyScreenUse
        else -> true
    }

    /** Whether the digest held in quiet hours is due: quiet hours (with a digest) are over at [minuteOfDay]. */
    fun digestDue(settings: AppSettings, minuteOfDay: Int): Boolean =
        settings.notifyQuietMode != Notify3QuietMode.Digest || !inQuietWindow(settings.quietFrom, settings.quietUntil, minuteOfDay)

    /** Minutes from [minuteOfDay] until quiet hours end; null outside them. */
    fun minutesUntilQuietEnds(settings: AppSettings, minuteOfDay: Int): Int? {
        if (settings.notifyQuietMode == Notify3QuietMode.Off) return null
        if (!inQuietWindow(settings.quietFrom, settings.quietUntil, minuteOfDay)) return null
        return ((settings.quietUntil - minuteOfDay) + DAY_MINUTES) % DAY_MINUTES
    }

    private const val DAY_MINUTES = 24 * 60
}

// --- Timed mutes ---

/** How long a mute picked from a chat's actions lasts. */
enum class Notify3MuteFor { Hour, UntilMorning, Always }

/** The morning a mute "until tomorrow morning" ends at: 8:00 on this phone's clock. */
const val NOTIFY3_MORNING_MINUTE = 8 * 60

/**
 * When a mute picked at [nowMillis] for [length] ends, in epoch ms; null for [Notify3MuteFor.Always] (until it's
 * unmuted). [minuteOfDay] is [nowMillis]'s minute on this phone's clock, so "until tomorrow morning" lands on the next
 * 8:00 (today's when it's still before 8:00).
 */
fun notify3MuteEnds(length: Notify3MuteFor, nowMillis: Long, minuteOfDay: Int): Long? = when (length) {
    Notify3MuteFor.Hour -> nowMillis + 60 * 60_000L
    Notify3MuteFor.UntilMorning -> {
        val minutes = ((NOTIFY3_MORNING_MINUTE - minuteOfDay) + 24 * 60) % (24 * 60)
        // Exactly 8:00 is the next morning's, not now.
        val until = if (minutes == 0) 24 * 60 else minutes
        // Back to the start of this minute, so it ends on 8:00 itself.
        (nowMillis - nowMillis % 60_000L) + until * 60_000L
    }
    Notify3MuteFor.Always -> null
}

/** When [key]'s timed mute ends (epoch ms), while it hasn't yet at [nowMillis]; else null. */
fun AppSettings.timedMuteEnds(key: String, nowMillis: Long): Long? = mutedChatsUntil[key]?.takeIf { it > nowMillis }

/** Whether chat [storedSessionId] on [gateway] is under a timed mute at [nowMillis]. */
fun AppSettings.isChatMutedForNow(gateway: String, profile: String?, storedSessionId: String, nowMillis: Long): Boolean =
    timedMuteEnds(mutedChatKey(gateway, profile, storedSessionId), nowMillis) != null

/**
 * [AppSettings] with the chat muted until [until] (epoch ms), or for good when null (the list round 1 keeps), and
 * the mutes that ran out by [nowMillis] forgotten.
 */
fun AppSettings.withChatMutedUntil(gateway: String, profile: String?, storedSessionId: String, until: Long?, nowMillis: Long): AppSettings {
    val key = mutedChatKey(gateway, profile, storedSessionId)
    val live = mutedChatsUntil.filterValues { it > nowMillis } - key
    return if (until == null) {
        copy(mutedChats = (mutedChats - key) + key, mutedChatsUntil = live)
    } else {
        copy(mutedChats = mutedChats - key, mutedChatsUntil = live + (key to until))
    }
}

/** [AppSettings] with the chat unmuted: for good and for a while alike. */
fun AppSettings.withChatUnmuted(gateway: String, profile: String?, storedSessionId: String): AppSettings {
    val key = mutedChatKey(gateway, profile, storedSessionId)
    return copy(mutedChats = mutedChats - key, mutedChatsUntil = mutedChatsUntil - key)
}

// --- Cron reports that notify only when they match ---

/** Where [AppSettings.cronNotifyPatterns] keeps a job's pattern: its profile and id, as an Inbox run names them. */
fun notify3CronKey(bot: String, job: String): String = "$bot/$job"

/**
 * Whether a run of job [bot]/[job] whose report says [text] notifies under its pattern: with none, it does; with one,
 * only when the pattern is found in the report (case-insensitive). A pattern that isn't a valid regular expression is
 * looked for as plain text, so a typo doesn't silence the job.
 */
fun AppSettings.cronRunNotifies(bot: String, job: String, text: String): Boolean {
    val pattern = cronNotifyPatterns[notify3CronKey(bot, job)]?.trim()?.takeIf { it.isNotEmpty() } ?: return true
    return notify3PatternMatches(pattern, text)
}

/** Whether [pattern] is found in [text]: as a regular expression, else as plain text; never throws. */
fun notify3PatternMatches(pattern: String, text: String): Boolean {
    val regex = runCatching { Regex(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)) }.getOrNull()
    return regex?.containsMatchIn(text) ?: text.contains(pattern, ignoreCase = true)
}

/** Whether [pattern] reads as a regular expression; the dialog says so when it doesn't. */
fun notify3PatternValid(pattern: String): Boolean = runCatching { Regex(pattern) }.isSuccess

/** [AppSettings] with job [bot]/[job]'s pattern set, or cleared when [pattern] is blank. */
fun AppSettings.withCronPattern(bot: String, job: String, pattern: String): AppSettings {
    val key = notify3CronKey(bot, job)
    val trimmed = pattern.trim()
    return copy(cronNotifyPatterns = if (trimmed.isEmpty()) cronNotifyPatterns - key else cronNotifyPatterns + (key to trimmed))
}

/** Sends one test notification through the platform's notification rules; false when the app may not post. */
fun interface Notify3Tester {
    fun sendTest(): Boolean
}
