package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.settings.AppSettings

/**
 * Reading other apps' notifications aloud (Settings › Voice › Read notifications aloud): which ones are read, and how
 * they're said. Pure, so the rules are tested without Android; the phone's listener supplies the notification and
 * the device's state, and says the result with the phone's own voice.
 */
object NoticeSpeech {
    /** The longest a notification is read; past it, it's cut at a word. */
    const val MAX_CHARS = 220

    /** Categories never read: playback, progress, calls and alarms have their own sound, the rest isn't news. */
    val SKIP_CATEGORIES = setOf(
        "transport", "progress", "call", "alarm", "service", "sys", "status", "err", "navigation", "stopwatch", "location_sharing",
    )

    /** One notification as the rules see it. */
    data class Notice(
        val app: String,
        val appLabel: String,
        val title: String,
        val text: String,
        val ongoing: Boolean = false,
        val groupSummary: Boolean = false,
        /** Its channel makes no sound (importance low or less). */
        val silent: Boolean = false,
        val category: String? = null,
        /** Posted by this app itself. */
        val own: Boolean = false,
    )

    /** The device as it is when a notification comes in. */
    data class Situation(
        val screenOn: Boolean,
        val headphones: Boolean,
        val inCall: Boolean,
        /** The minute of the day, local time. */
        val minuteOfDay: Int,
    )

    enum class Skip { Off, OwnApp, NotChosen, Private, Ongoing, GroupSummary, Silent, Category, ScreenOn, NoHeadphones, InCall, QuietHours, Empty }

    /** Why [notice] isn't read with [settings] in [situation]; null when it is. */
    fun skip(settings: AppSettings, notice: Notice, situation: Situation): Skip? = when {
        !settings.readNotificationsAloud -> Skip.Off
        notice.own -> Skip.OwnApp
        notice.app !in settings.readNotificationsApps -> Skip.NotChosen
        // Codes, sign-ins and banking are never read (NoticePrivacy.kt).
        settings.voiceOutput3Phone.noticePrivacy && NoticePrivacy.isPrivate(
            notice.app, notice.title, notice.text, settings.voiceOutput3Phone.noticePrivateApps, settings.voiceOutput3Phone.noticePrivateWords,
        ) -> Skip.Private
        notice.ongoing -> Skip.Ongoing
        notice.groupSummary -> Skip.GroupSummary
        notice.silent -> Skip.Silent
        notice.category?.lowercase() in SKIP_CATEGORIES -> Skip.Category
        settings.readNotificationsScreenOff && situation.screenOn -> Skip.ScreenOn
        settings.readNotificationsHeadphones && !situation.headphones -> Skip.NoHeadphones
        situation.inCall -> Skip.InCall
        quiet(settings.readNotificationsQuietStart, settings.readNotificationsQuietEnd, situation.minuteOfDay) -> Skip.QuietHours
        phrase(notice).isEmpty() -> Skip.Empty
        else -> null
    }

    /** Whether [minute] falls in the quiet hours from [start] to [end] (minutes of the day; across midnight too). */
    fun quiet(start: Int, end: Int, minute: Int): Boolean = when {
        start == end -> false
        start < end -> minute in start until end
        else -> minute >= start || minute < end
    }

    /**
     * What's said: "WhatsApp. Jane: running late". The app's name goes where the sender already is it; with no text,
     * the app and the title alone. Links become silence, emoji go, long text is cut at a word.
     */
    fun phrase(notice: Notice): String {
        val app = clean(notice.appLabel)
        val who = clean(notice.title)
        val body = clean(notice.text)
        val whoIsApp = who.isNotEmpty() && who.equals(app, ignoreCase = true)
        val lead = if (app.isEmpty()) "" else "$app. "
        val said = when {
            body.isEmpty() && (who.isEmpty() || whoIsApp) -> ""
            body.isEmpty() -> lead + who
            who.isEmpty() || whoIsApp -> lead + body
            else -> "$lead$who: $body"
        }
        return said.trim()
    }

    /** [text] tidied for speech. */
    fun clean(text: String): String {
        val tidy = text.replace(URL, " ").replace(EMOJI, " ").replace(SPACE, " ").trim()
        if (tidy.length <= MAX_CHARS) return tidy
        val cut = tidy.lastIndexOf(' ', MAX_CHARS).takeIf { it >= MAX_CHARS / 2 } ?: MAX_CHARS
        return tidy.substring(0, cut).trim() + "…"
    }

    /** Remembers what was just read, so a notification posted again with the same words isn't read twice. */
    class Recent(private val windowMs: Long = 10 * 60_000L) {
        private val seen = LinkedHashMap<String, Long>()

        /** True the first time [key] with [said] comes in the window. */
        fun fresh(key: String, said: String, now: Long): Boolean {
            seen.entries.removeAll { now - it.value > windowMs }
            val id = "$key\u0000$said"
            if (id in seen) return false
            seen[id] = now
            while (seen.size > LIMIT) seen.remove(seen.keys.first())
            return true
        }

        private companion object {
            const val LIMIT = 200
        }
    }

    private val URL = Regex("""(?i)\b(?:https?://|www\.)\S+""")
    private val SPACE = Regex("[\\s\\u00a0\\u200b\\u200e\\u200f]+")
    private val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}\\x{2B50}\\x{2B06}]")
}
