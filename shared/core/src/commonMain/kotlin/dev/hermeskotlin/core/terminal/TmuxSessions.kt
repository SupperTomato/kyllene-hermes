package dev.hermeskotlin.core.terminal

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.rpc.TransportClosedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A tmux session on the gateway computer (`tmux list-sessions`). */
data class TmuxSession(
    val name: String,
    val windows: Int,
    /** Clients attached to it, this app's tabs included. */
    val attached: Int,
    /** When it was made, in seconds since 1970, if tmux said. */
    val createdSeconds: Long? = null,
)

/**
 * The tmux commands behind the terminal's tmux tabs, after delve-app's `terminal_tabs.dart` (MIT): each tab is its own
 * tmux session on the host, attached from a host shell, so the session (and what runs in it) outlives the tab, and
 * the sessions can be listed, renamed and ended. Names are matched exactly (`=name`), never as a prefix.
 */
object Tmux {
    /** New sessions are named `herald-1`, `herald-2`… */
    const val NAME_PREFIX = "herald-"

    /** One session per line: the name last, after `|` (tmux turns control characters into `_`). */
    const val LIST_COMMAND = "tmux -u list-sessions -F '#{session_attached}|#{session_windows}|#{session_created}|#{session_name}' 2>/dev/null; true"

    fun parseList(output: String): List<TmuxSession> = output.lineSequence().mapNotNull { raw ->
        val line = raw.trimEnd()
        val parts = line.split('|')
        if (parts.size < 4) return@mapNotNull null
        val name = parts.subList(3, parts.size).joinToString("|")
        if (name.isEmpty()) return@mapNotNull null
        TmuxSession(
            name = name,
            windows = parts[1].toIntOrNull() ?: 1,
            attached = parts[0].toIntOrNull() ?: 0,
            createdSeconds = parts[2].toLongOrNull(),
        )
    }.toList()

    /**
     * A name the user typed, as tmux keeps it: trimmed, 1-32 ASCII letters, digits, `-` and `_` (tmux turns `.` and
     * `:` into `_`, and other characters too without a UTF-8 locale, so the tab would name a session that doesn't
     * exist). Null when it can't be used.
     */
    fun cleanName(input: String): String? {
        val s = input.trim()
        if (s.isEmpty() || s.length > 32) return null
        return s.takeIf { NAME.matches(it) }
    }

    /** `herald-N` with the smallest N not [taken]. */
    fun nextName(taken: Collection<String>): String {
        var n = 1
        while ("$NAME_PREFIX$n" in taken) n++
        return "$NAME_PREFIX$n"
    }

    /** POSIX single quotes (fish reads them the same way). */
    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /**
     * What a tmux tab types into its new host shell: attach to [name], making it if it isn't there, with the mouse on
     * so a touch scroll (sent as wheel steps) scrolls tmux's history. `exec`: leaving tmux ends the shell and the tab.
     */
    fun attachInput(name: String): String = " exec tmux -u new-session -A -s ${quote(name)} \\; set-option mouse on\r"

    fun renameCommand(from: String, to: String): String = "tmux -u rename-session -t ${quote("=$from")} ${quote(to)}"

    fun killCommand(name: String): String = "tmux -u kill-session -t ${quote("=$name")}"

    /**
     * [command] typed into a throwaway host shell so its output can be told from the prompt and the echo: run by `sh`
     * between two markers that only the output spells joined up (the echo shows them split), with its exit status,
     * then the shell exits.
     */
    fun scriptInput(command: String): String {
        val script = "printf '%s%s\\n' $MARK_HEAD BEGIN; $command 2>&1; printf '%s%s:%s\\n' $MARK_HEAD END \$?"
        return " sh -c ${quote(script)}; exit\r"
    }

    /** The output and exit status [scriptInput]'s command left in [transcript], or null until it has finished. */
    fun parseScript(transcript: String): Pair<String, Int>? {
        val clean = stripAnsi(transcript).replace("\r", "")
        val end = END_RE.find(clean) ?: return null
        val begin = clean.lastIndexOf("$MARK_HEAD${"BEGIN"}\n", end.range.first)
        if (begin < 0) return null
        val body = clean.substring(begin + MARK_HEAD.length + "BEGIN\n".length, end.range.first)
        return body.trimEnd('\n') to (end.groupValues[1].toIntOrNull() ?: 1)
    }

    /** [text] without terminal escapes (CSI, OSC, other ESC pairs). */
    fun stripAnsi(text: String): String = ANSI.replace(text, "")

    private val NAME = Regex("^[A-Za-z0-9_][A-Za-z0-9_-]*$")
    private const val MARK_HEAD = "KYTMUX_"
    private val END_RE = Regex("""KYTMUX_END:(\d+)""")
    private val ANSI = Regex("""\u001b(\[[0-9;?<>=]*[ -/]*[@-~]|\][^\u0007\u001b]*(\u0007|\u001b\\)|[()][0-9A-Za-z]|[78=>DEHMc])""")
}

/** What a tmux command run on the gateway came to. */
sealed interface TmuxResult {
    data class Done(val output: String, val status: Int) : TmuxResult
    data class Refused(val problem: TerminalProblem) : TmuxResult
    data object TimedOut : TmuxResult
}

/**
 * Runs one tmux command on the gateway computer through a throwaway host shell (the same `/api/host-terminal` socket
 * and sign-in as a shell tab; no SSH), and ends that shell.
 */
class TmuxRunner(private val gateway: TerminalGateway, private val timeoutMillis: Long = 20_000) {
    suspend fun run(url: GatewayUrl, profile: String?, command: String): TmuxResult {
        val socket = try {
            gateway.open(url, TerminalDial(TerminalKind.HostShell, cols = 240, rows = 40, profile = profile))
        } catch (e: CancellationException) {
            throw e
        } catch (e: TerminalRefusedException) {
            return TmuxResult.Refused(
                when (e.reason) {
                    TerminalRefusal.NotSupported -> TerminalProblem.NotSupported
                    TerminalRefusal.SignIn -> TerminalProblem.SignIn
                    TerminalRefusal.Forbidden -> TerminalProblem.Forbidden
                    TerminalRefusal.Unreachable -> TerminalProblem.Unreachable
                },
            )
        }
        val transcript = StringBuilder()
        var terminalId: String? = null
        var sent = false
        var result: Pair<String, Int>? = null
        var problem: TerminalProblem? = null
        try {
            withTimeout(timeoutMillis) {
                socket.send(TerminalGateway.resizeFrame(240, 40))
                // Until the command's end marker comes; the shell's exit after it isn't waited for.
                socket.incoming.transformWhile { frame ->
                    when (frame) {
                        is TerminalFrame.Text -> if (frame.text.startsWith(TerminalGateway.META_PREFIX)) {
                            val meta = runCatching { Json.parseToJsonElement(frame.text.removePrefix(TerminalGateway.META_PREFIX)) as? JsonObject }.getOrNull()
                            terminalId = (meta?.get("terminalId") as? JsonPrimitive)?.contentOrNull ?: terminalId
                        } else {
                            transcript.append(frame.text)
                        }
                        is TerminalFrame.Binary -> transcript.append(frame.bytes.decodeToString())
                    }
                    if (!sent) {
                        sent = true
                        socket.send(Tmux.scriptInput(command))
                    }
                    result = Tmux.parseScript(transcript.toString())
                    emit(Unit)
                    result == null
                }.collect()
            }
        } catch (e: TimeoutCancellationException) {
            // Below: timed out.
        } catch (e: CancellationException) {
            throw e
        } catch (e: TransportClosedException) {
            if (result == null) problem = TerminalSession.closeOutcome(e.code, e.reason) ?: TerminalProblem.Unreachable
        } catch (_: Exception) {
            problem = TerminalProblem.Unreachable
        } finally {
            withContext(NonCancellable) {
                runCatching { socket.close() }
                // The script exits its shell; one that didn't get that far is ended here.
                val id = terminalId
                if (result == null && id != null) {
                    runCatching {
                        val closer = gateway.open(url, TerminalDial(TerminalKind.HostShell, 240, 40, profile, attach = id, closeShell = true))
                        runCatching { closer.incoming.collect { } }
                        runCatching { closer.close() }
                    }
                }
            }
        }
        result?.let { return TmuxResult.Done(it.first, it.second) }
        problem?.let { return TmuxResult.Refused(it) }
        return TmuxResult.TimedOut
    }

    suspend fun list(url: GatewayUrl, profile: String?): Result<List<TmuxSession>> = when (val r = run(url, profile, Tmux.LIST_COMMAND)) {
        is TmuxResult.Done -> Result.success(Tmux.parseList(r.output))
        is TmuxResult.Refused -> Result.failure(TmuxFailure(r.problem))
        TmuxResult.TimedOut -> Result.failure(TmuxFailure(null))
    }

    suspend fun rename(url: GatewayUrl, profile: String?, from: String, to: String): Result<Unit> =
        unit(run(url, profile, Tmux.renameCommand(from, to)))

    suspend fun kill(url: GatewayUrl, profile: String?, name: String): Result<Unit> =
        unit(run(url, profile, Tmux.killCommand(name)))

    private fun unit(r: TmuxResult): Result<Unit> = when (r) {
        is TmuxResult.Done -> if (r.status == 0) Result.success(Unit) else Result.failure(TmuxFailure(null, r.output.trim().takeLast(300)))
        is TmuxResult.Refused -> Result.failure(TmuxFailure(r.problem))
        TmuxResult.TimedOut -> Result.failure(TmuxFailure(null))
    }
}

/** A tmux command that didn't work: the terminal [problem] when the shell didn't open, else tmux's own [detail]. */
class TmuxFailure(val problem: TerminalProblem?, val detail: String? = null) : Exception(detail ?: problem?.name ?: "tmux")
