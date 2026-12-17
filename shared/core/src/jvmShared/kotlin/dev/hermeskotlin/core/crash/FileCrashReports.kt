package dev.hermeskotlin.core.crash

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.network.HermesJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Keeps the app's last crash in [file], on this device only, for the next launch to show ([pending]). [install]
 * catches every thread's uncaught exception: it writes the crash at once (a crashing process has no time for
 * coroutines), then hands it on to the handler that was there before, which ends the app as before.
 */
class FileCrashReports(
    private val file: File,
    private val appVersion: String,
    private val platform: String,
    private val os: String = "",
    private val clock: () -> Long = System::currentTimeMillis,
) : CrashReports {

    private val _pending = MutableStateFlow(read())
    override val pending: StateFlow<CrashRecord?> = _pending.asStateFlow()

    override fun dismiss() {
        _pending.value = null
        runCatching { file.delete() }
    }

    /** Catches uncaught exceptions on every thread from now on, ahead of the handler that was there. */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Catcher && previous.owner === this) return
        Thread.setDefaultUncaughtExceptionHandler(Catcher(this, previous))
    }

    /** Writes [error], thrown on [thread], as the last crash. Never throws: a crash being recorded mustn't crash again. */
    fun record(thread: Thread, error: Throwable) {
        runCatching { save(crashRecordOf(thread.name, error, clock(), appVersion, platform, os)) }
    }

    /**
     * A crash the system recorded that no handler here saw (Android's ANRs and native crashes), with only a
     * description; kept unless a newer crash is already waiting.
     */
    fun recordExit(kind: String, atMillis: Long, description: String) {
        val current = _pending.value
        if (current != null && current.atMillis >= atMillis) return
        runCatching {
            save(
                CrashRecord(
                    atMillis = atMillis, kind = kind, type = kind.uppercase(),
                    trace = DiagnosticsLog.redact(description).take(MAX_TRACE), bare = "",
                    appVersion = appVersion, platform = platform, os = os,
                ),
            )
        }
    }

    private fun save(record: CrashRecord) {
        // Crashes since the last one was looked at are counted; the newest is the one kept.
        val before = _pending.value
        val counted = if (before != null) record.copy(count = before.count + 1) else record
        file.parentFile?.mkdirs()
        val part = File(file.parentFile, file.name + ".part")
        part.writeText(HermesJson.encodeToString(CrashRecord.serializer(), counted))
        if (!part.renameTo(file)) {
            file.writeText(part.readText())
            part.delete()
        }
        _pending.value = counted
    }

    private fun read(): CrashRecord? = runCatching {
        if (!file.isFile) null else HermesJson.decodeFromString(CrashRecord.serializer(), file.readText())
    }.getOrNull()

    private class Catcher(val owner: FileCrashReports, val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            owner.record(thread, error)
            // With no handler before, as Java's own would: said on stderr (never back through the default handler).
            if (next != null) next.uncaughtException(thread, error) else {
                System.err.print("Exception in thread \"" + thread.name + "\" ")
                error.printStackTrace()
            }
        }
    }

    companion object {
        /** The most of a trace kept: enough for any real one, and a cap on what a runaway message can take. */
        const val MAX_TRACE = 64 * 1024
    }
}

/** [error] as a [CrashRecord]: its trace redacted, and a bare copy with no messages at all. */
fun crashRecordOf(thread: String, error: Throwable, atMillis: Long, appVersion: String, platform: String, os: String): CrashRecord =
    CrashRecord(
        atMillis = atMillis,
        thread = thread,
        type = error.javaClass.name,
        trace = DiagnosticsLog.redact(error.stackTraceToString()).take(FileCrashReports.MAX_TRACE),
        bare = bareTrace(error).take(FileCrashReports.MAX_TRACE),
        appVersion = appVersion,
        platform = platform,
        os = os,
    )

/**
 * [error]'s trace with no messages: each exception's class name (with `Caused by:` / `Suppressed:` as Java writes
 * them) and the frames of its code, `at class.method(File.kt:12)`. A message can hold anything (a reply's text, an
 * address), so none is kept; frames name only the app's and its libraries' code.
 */
fun bareTrace(error: Throwable): String = buildString {
    val seen = HashSet<Throwable>()
    fun walk(e: Throwable, prefix: String, indent: String, depth: Int) {
        if (!seen.add(e) || depth > MAX_CAUSES) return
        append(indent).append(prefix).append(e.javaClass.name).append('\n')
        val frames = e.stackTrace
        for (frame in frames.take(MAX_FRAMES)) {
            append(indent).append("\tat ").append(frame.className).append('.').append(frame.methodName)
            append('(').append(frame.fileName ?: "Unknown Source")
            if (frame.lineNumber >= 0) append(':').append(frame.lineNumber)
            append(")\n")
        }
        if (frames.size > MAX_FRAMES) append(indent).append("\t... ").append(frames.size - MAX_FRAMES).append(" more\n")
        e.suppressed.forEach { walk(it, "Suppressed: ", indent + "\t", depth + 1) }
        e.cause?.let { walk(it, "Caused by: ", indent, depth + 1) }
    }
    walk(error, "", "", 0)
}

private const val MAX_FRAMES = 60
private const val MAX_CAUSES = 12
