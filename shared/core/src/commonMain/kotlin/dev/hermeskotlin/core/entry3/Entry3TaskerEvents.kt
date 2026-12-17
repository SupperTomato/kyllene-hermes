package dev.hermeskotlin.core.entry3

/**
 * Tasker events (R3-17-20): what a Tasker profile can react to, after HermesAndroid's event plugin (MIT). The app asks
 * Tasker to query (REQUEST_QUERY) when one happens; Tasker asks back for each profile using the event, and the answer
 * is whether that profile's event matched, with the variables. Off until turned on; the reply's text goes along only when
 * the user allows it.
 */
enum class Entry3TaskerEvent(val id: String, val label: String) {
    ReplyFinished("reply_finished", "Reply finished"),
    ReplyFailed("reply_failed", "Reply failed"),
    NeedsYou("needs_you", "A chat needs you (approval or question)"),
    JobReport("job_report", "A scheduled job reported"),
    JobFailed("job_failed", "A scheduled job failed"),
    Any("any", "Anything above"),
    ;

    companion object {
        fun byId(id: String?): Entry3TaskerEvent? = entries.firstOrNull { it.id == id }
    }
}

/** One thing that happened, as the app keeps it for Tasker's query: [chat] the chat's id or the job's name. */
data class Entry3TaskerHappened(
    val event: Entry3TaskerEvent,
    val chat: String,
    val title: String?,
    val text: String?,
    val atMs: Long,
)

/** Whether a profile set up for [wanted] (and [chatFilter], blank for any) fires on [happened]. */
fun entry3TaskerMatches(wanted: Entry3TaskerEvent, chatFilter: String, happened: Entry3TaskerHappened): Boolean {
    val filter = chatFilter.trim()
    if (filter.isNotEmpty() && !filter.startsWith('%') &&
        !filter.equals(happened.chat, ignoreCase = true) && !filter.equals(happened.title, ignoreCase = true)
    ) {
        return false
    }
    return when (wanted) {
        Entry3TaskerEvent.Any -> true
        // A failed job is a report too: a profile for reports hears both.
        Entry3TaskerEvent.JobReport -> happened.event == Entry3TaskerEvent.JobReport || happened.event == Entry3TaskerEvent.JobFailed
        else -> happened.event == wanted
    }
}

/**
 * The variables Tasker gets for [happened]: what happened, where and when, and the text only [withText] (Settings ›
 * Tasker events › Include the reply's text). Titles are cut short, the text more so.
 */
fun entry3TaskerVariables(happened: Entry3TaskerHappened, withText: Boolean): Map<String, String> = buildMap {
    put("%hermes_event", happened.event.id)
    put("%hermes_chat_id", happened.chat.take(MAX_VALUE))
    put("%hermes_chat_title", happened.title.orEmpty().take(MAX_VALUE))
    put("%hermes_time", (happened.atMs / 1000).toString())
    put("%hermes_text", if (withText) happened.text.orEmpty().take(MAX_TEXT) else "")
}

/** The variables an event's settings lists for Tasker: name, label, what it holds. */
val ENTRY3_TASKER_RELEVANT = arrayOf(
    "%hermes_event\nEvent\nreply_finished, reply_failed, needs_you, job_report or job_failed",
    "%hermes_chat_id\nChat or job\nThe chat's id, or the scheduled job's name",
    "%hermes_chat_title\nTitle\nThe chat's title or the job's",
    "%hermes_time\nTime\nWhen it happened (seconds since 1970)",
    "%hermes_text\nText\nThe reply or report, only when Kyllene's settings allow it",
)

/** How long a happening is kept for Tasker to ask about: Tasker asks within moments. */
const val ENTRY3_TASKER_KEEP_MS = 10 * 60_000L

private const val MAX_VALUE = 200
private const val MAX_TEXT = 2000
