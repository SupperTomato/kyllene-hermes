package dev.hermeskotlin.core.widgets4

import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.kanban4.Kanban4BoardView
import dev.hermeskotlin.core.kanban4.Kanban4Task
import dev.hermeskotlin.core.sessions.SessionSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The four status widgets (upstream PR #412's Now, Chats, Tasks and Scheduled, reimplemented on Luna's widgets). */
enum class Widgets4Kind { Now, Chats, Tasks, Scheduled }

/** How a row is marked: needs the user, running, waiting its turn, done or failed, or nothing special. */
enum class Widgets4Mark { NeedsYou, Running, Waiting, Failed, Plain }

/**
 * One line of a widget: [title], a short [detail] after it, its [mark], and the `hermes://` link a tap opens (null opens
 * the app). [words] names a phrase the widget puts in the user's language instead of [detail] (a lane, "needs you").
 */
@Serializable
data class Widgets4Row(
    val title: String,
    val detail: String = "",
    val mark: Widgets4Mark = Widgets4Mark.Plain,
    val link: String? = null,
    val words: String? = null,
)

/**
 * What one widget shows, saved so a widget redrawn with no connection up shows the last of it with its time:
 * [counts] are the header's numbers by name ([Widgets4Counts]), [rows] at most [MAX_ROWS], [savedAt] epoch ms.
 */
@Serializable
data class Widgets4Snapshot(
    val kind: Widgets4Kind,
    val rows: List<Widgets4Row> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    val savedAt: Long = 0,
    /** False when the gateway doesn't serve this (no kanban plugin): the widget says so instead of "nothing". */
    val available: Boolean = true,
) {
    fun encode(): String = Widgets4Json.encodeToString(serializer(), this)

    companion object {
        const val MAX_ROWS = 6

        /** A saved snapshot, or null when there is none or it doesn't read (an older version's). */
        fun decode(raw: String?): Widgets4Snapshot? = raw?.let { runCatching { Widgets4Json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/** The header counts' names. */
object Widgets4Counts {
    const val NEEDS_YOU = "needs_you"
    const val RUNNING = "running"
    const val BLOCKED = "blocked"
    const val REVIEW = "review"
    const val READY = "ready"
    const val FAILED = "failed"
    const val ACTIVE = "active"
}

private val Widgets4Json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

/** The link that opens a stored chat ([dev.hermeskotlin.core.chat.AppLinks]' `hermes://session/<id>`). */
fun widgets4ChatLink(id: String): String = "hermes://session/" + id.encodeLinkPart()

private fun String.encodeLinkPart(): String = buildString {
    for (ch in this@encodeLinkPart) if (ch.isLetterOrDigit() && ch.code < 128 || ch in "-_.~") append(ch) else ch.toString().encodeToByteArray().forEach { append('%').append(((it.toInt() and 0xFF) + 0x100).toString(16).substring(1).uppercase()) }
}

/** How long ago [epochSeconds] was, from [nowSeconds], as "now" / "5m" / "3h" / "2d". */
fun widgets4Age(epochSeconds: Double?, nowSeconds: Double): String {
    val at = epochSeconds ?: return ""
    val s = (nowSeconds - at).toLong().coerceAtLeast(0)
    return when {
        s < 60 -> "now"
        s < 3_600 -> "${s / 60}m"
        s < 86_400 -> "${s / 3_600}h"
        else -> "${s / 86_400}d"
    }
}

/** Chats: the recent ones, those waiting on the user first, each with how long ago it was active. */
fun widgets4Chats(sessions: List<SessionSummary>, waiting: Set<String>, nowSeconds: Double, savedAt: Long): Widgets4Snapshot {
    val rows = sessions
        .sortedWith(compareByDescending<SessionSummary> { it.id in waiting }.thenByDescending { it.lastActive ?: it.startedAt ?: 0.0 })
        .take(Widgets4Snapshot.MAX_ROWS)
        .map { s ->
            Widgets4Row(
                title = s.title?.takeIf { it.isNotBlank() } ?: s.preview?.takeIf { it.isNotBlank() } ?: s.id,
                detail = widgets4Age(s.lastActive ?: s.startedAt, nowSeconds),
                mark = if (s.id in waiting) Widgets4Mark.NeedsYou else Widgets4Mark.Plain,
                link = widgets4ChatLink(s.id),
                words = if (s.id in waiting) WORDS_NEEDS_YOU else null,
            )
        }
    return Widgets4Snapshot(Widgets4Kind.Chats, rows, mapOf(Widgets4Counts.NEEDS_YOU to sessions.count { it.id in waiting }), savedAt)
}

/** The order the Tasks widget lists a board's cards in: what's stuck or needs a look first, then what's moving. */
private val TASK_ORDER = listOf("blocked", "review", "running", "ready", "todo", "triage", "scheduled")

/** Tasks: the board's running, blocked, review and ready counts, and the cards that matter most. */
fun widgets4Tasks(view: Kanban4BoardView?, savedAt: Long): Widgets4Snapshot {
    if (view == null) return Widgets4Snapshot(Widgets4Kind.Tasks, savedAt = savedAt, available = false)
    val tasks = view.columns.flatMap { it.tasks }
    val rows = tasks.filter { it.status in TASK_ORDER }
        .sortedWith(compareBy<Kanban4Task> { TASK_ORDER.indexOf(it.status) }.thenByDescending { it.priority })
        .take(Widgets4Snapshot.MAX_ROWS)
        .map { t ->
            Widgets4Row(
                title = t.title.ifBlank { t.id },
                detail = t.assignee?.let { "@$it" }.orEmpty(),
                mark = when (t.status) {
                    "blocked", "review" -> Widgets4Mark.NeedsYou
                    "running" -> Widgets4Mark.Running
                    else -> Widgets4Mark.Waiting
                },
                words = "lane:" + t.status,
            )
        }
    val counts = listOf(Widgets4Counts.RUNNING, Widgets4Counts.BLOCKED, Widgets4Counts.REVIEW, Widgets4Counts.READY).associateWith { lane -> view.count(lane) }
    return Widgets4Snapshot(Widgets4Kind.Tasks, rows, counts, savedAt)
}

/** Whether [job]'s last run went wrong (failed, couldn't deliver, or didn't fire). */
fun widgets4JobFailed(job: CronJob): Boolean =
    job.lastStatus.equals("error", true) || job.lastStatus.equals("failed", true) || !job.lastError.isNullOrBlank() ||
        !job.lastDeliveryError.isNullOrBlank() || job.state.equals("error", true)

/** Scheduled: failed jobs first, then the enabled ones soonest first, then paused ones. */
fun widgets4Scheduled(jobs: List<CronJob>, savedAt: Long): Widgets4Snapshot {
    val failed = jobs.filter { widgets4JobFailed(it) }
    val enabled = jobs.filter { it.enabled && it !in failed }.sortedBy { it.nextRunAt ?: "\uFFFF" }
    val paused = jobs.filter { !it.enabled && it !in failed }
    val rows = (failed + enabled + paused).take(Widgets4Snapshot.MAX_ROWS).map { job ->
        Widgets4Row(
            title = job.name.ifBlank { job.prompt.take(60) }.ifBlank { job.id },
            detail = if (job in failed) "" else listOfNotNull(widgets4Clock(job.nextRunAt), job.scheduleDisplay.takeIf { it.isNotBlank() }).joinToString(" · "),
            mark = when {
                job in failed -> Widgets4Mark.Failed
                job.enabled -> Widgets4Mark.Waiting
                else -> Widgets4Mark.Plain
            },
            words = when {
                job in failed -> WORDS_FAILED
                !job.enabled -> WORDS_PAUSED
                else -> null
            },
        )
    }
    return Widgets4Snapshot(Widgets4Kind.Scheduled, rows, mapOf(Widgets4Counts.FAILED to failed.size, Widgets4Counts.ACTIVE to jobs.count { it.enabled }), savedAt)
}

/**
 * Now: who needs the user (chats waiting on an answer, blocked or review cards, failed jobs), then what's running;
 * nothing of either is a quiet widget with the next scheduled job.
 */
fun widgets4Now(chats: Widgets4Snapshot?, tasks: Widgets4Snapshot?, scheduled: Widgets4Snapshot?, savedAt: Long): Widgets4Snapshot {
    val needs = chats?.rows.orEmpty().filter { it.mark == Widgets4Mark.NeedsYou } +
        tasks?.rows.orEmpty().filter { it.mark == Widgets4Mark.NeedsYou } +
        scheduled?.rows.orEmpty().filter { it.mark == Widgets4Mark.Failed }
    val running = tasks?.rows.orEmpty().filter { it.mark == Widgets4Mark.Running }
    val next = scheduled?.rows.orEmpty().firstOrNull { it.mark == Widgets4Mark.Waiting }
    val rows = (needs + running).ifEmpty { listOfNotNull(next?.copy(words = WORDS_NEXT)) }.take(Widgets4Snapshot.MAX_ROWS)
    return Widgets4Snapshot(
        Widgets4Kind.Now, rows,
        mapOf(Widgets4Counts.NEEDS_YOU to needs.size, Widgets4Counts.RUNNING to running.size),
        savedAt,
    )
}

/** The time of an ISO date-time, `HH:MM`, as the gateway wrote it; null when it isn't one. */
fun widgets4Clock(iso: String?): String? = iso?.let { Regex("""T(\d{2}:\d{2})""").find(it)?.groupValues?.get(1) }

const val WORDS_NEEDS_YOU = "needs_you"
const val WORDS_FAILED = "failed"
const val WORDS_PAUSED = "paused"
const val WORDS_NEXT = "next"
