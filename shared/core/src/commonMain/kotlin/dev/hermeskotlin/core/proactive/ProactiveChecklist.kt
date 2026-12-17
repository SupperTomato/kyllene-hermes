package dev.hermeskotlin.core.proactive

import dev.hermeskotlin.core.files.FileSaveOutcome
import dev.hermeskotlin.core.files.saveGatewayText
import dev.hermeskotlin.core.media.FileText
import dev.hermeskotlin.core.network.ApiResult

/*
 * Ticking task lines in Inbox reports. A report's `- [ ]` lines show as real checkboxes; a tick is kept with the report
 * on this device, and when the report names the note it came from (one file, by path) and the line is found in that
 * file exactly once, the note on the gateway is changed too, through the gateway's text-file routes with the same
 * "changed since read" check the file editor makes. Otherwise it says why it couldn't.
 */

/** A part of a report: plain Markdown, or one task line. */
sealed interface ProactiveReportPart {
    data class Text(val markdown: String) : ProactiveReportPart

    /** Task [index] (counting tasks in the report), its [text], whether it's [done], and how deep it's indented. */
    data class Task(val index: Int, val text: String, val done: Boolean, val indent: Int) : ProactiveReportPart
}

private val TASK = Regex("^(\\s*)[-*+]\\s+\\[([ xX])\\]\\s+(.*)$")

/** [markdown] split into text and task lines, in order; outside code fences only. */
fun proactiveReportParts(markdown: String): List<ProactiveReportPart> {
    val parts = ArrayList<ProactiveReportPart>()
    val text = StringBuilder()
    var fenced = false
    var index = 0
    fun flush() {
        if (text.isNotBlank()) parts += ProactiveReportPart.Text(text.toString().trimEnd('\n'))
        text.clear()
    }
    for (line in markdown.lines()) {
        if (line.trimStart().startsWith("```")) fenced = !fenced
        val match = if (fenced) null else TASK.matchEntire(line)
        if (match == null) {
            text.append(line).append('\n')
            continue
        }
        flush()
        parts += ProactiveReportPart.Task(index++, match.groupValues[3].trim(), match.groupValues[2] != " ", match.groupValues[1].length / 2)
    }
    flush()
    return parts
}

/** Whether a report has task lines at all. */
fun proactiveHasTasks(markdown: String): Boolean = proactiveReportParts(markdown).any { it is ProactiveReportPart.Task }

private val NAMED_FILE = Regex("(?im)^\\s*(?:[*_]*)(?:file|note|source|daily note|path)(?:[*_]*)\\s*[:：]\\s*`?([~/][^`\\s]+\\.(?:md|markdown|txt|org))`?")
private val PATH_IN_TEXT = Regex("`([~/][^`\\s]+\\.(?:md|markdown|txt|org))`")

/**
 * The one note the report names: a "File:" / "Note:" / "Source:" line, else a single path in backticks. Null when it
 * names none, or more than one different file.
 */
fun proactiveReportFile(markdown: String): String? {
    val labelled = NAMED_FILE.findAll(markdown).map { it.groupValues[1] }.toSet()
    if (labelled.size == 1) return labelled.single()
    if (labelled.size > 1) return null
    val quoted = PATH_IN_TEXT.findAll(markdown).map { it.groupValues[1] }.toSet()
    return quoted.singleOrNull()
}

/** A task's words compared loosely: case, spacing, Markdown emphasis and trailing punctuation don't count. */
fun proactiveTaskKey(text: String): String =
    text.lowercase().replace(Regex("[*_`~]"), "").replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', ';', ':', ',')

/** How flipping a task in a note went. */
sealed interface ProactiveTickOutcome {
    data object Written : ProactiveTickOutcome

    /** Kept on this device only: the report names no note, or names several. */
    data object NoFile : ProactiveTickOutcome

    /** The note has no line with this task. */
    data object NotFound : ProactiveTickOutcome

    /** The note has this task on more than one line, so which to change can't be told. */
    data object Ambiguous : ProactiveTickOutcome

    /** The note changed on the gateway while it was being written; nothing was written. */
    data object Conflict : ProactiveTickOutcome

    /** The note couldn't be read or written. */
    data class Failed(val result: ApiResult<*>?) : ProactiveTickOutcome
}

/** [note] with the line of task [text] set to [done]; [ProactiveTickOutcome] when it isn't there exactly once. */
fun proactiveFlipTask(note: String, text: String, done: Boolean): Pair<String?, ProactiveTickOutcome> {
    val want = proactiveTaskKey(text)
    val lines = note.split('\n')
    val hits = lines.withIndex().filter { (_, line) -> TASK.matchEntire(line.trimEnd('\r'))?.let { proactiveTaskKey(it.groupValues[3]) == want } == true }
    return when {
        hits.isEmpty() -> null to ProactiveTickOutcome.NotFound
        hits.size > 1 -> null to ProactiveTickOutcome.Ambiguous
        else -> {
            val (i, line) = hits.single()
            val box = line.indexOf('[')
            val flipped = line.substring(0, box + 1) + (if (done) "x" else " ") + line.substring(box + 2)
            lines.toMutableList().apply { this[i] = flipped }.joinToString("\n") to ProactiveTickOutcome.Written
        }
    }
}

/** Flips task [text] in the note at [path]: read, change the one line, write back unless the note moved meanwhile. */
suspend fun proactiveTickInNote(
    path: String,
    text: String,
    done: Boolean,
    read: suspend (String) -> ApiResult<FileText>,
    write: suspend (String, String) -> ApiResult<Long>,
): ProactiveTickOutcome {
    val opened = read(path)
    if (opened !is ApiResult.Success || opened.value.binary || opened.value.truncated) return ProactiveTickOutcome.Failed(opened)
    val (next, outcome) = proactiveFlipTask(opened.value.text, text, done)
    if (next == null) return outcome
    return when (val saved = saveGatewayText(opened.value.text, next, force = false, reread = { read(path) }, write = { write(path, it) })) {
        is FileSaveOutcome.Saved, FileSaveOutcome.Unchanged -> ProactiveTickOutcome.Written
        FileSaveOutcome.Conflict -> ProactiveTickOutcome.Conflict
        FileSaveOutcome.TooLarge -> ProactiveTickOutcome.Failed(null)
        is FileSaveOutcome.Failed -> ProactiveTickOutcome.Failed(saved.result)
    }
}
