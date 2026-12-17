package dev.hermeskotlin.core.diagnostics

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One event in the diagnostics log; [message] is redacted when it's recorded. */
data class DiagnosticEvent(val timeMillis: Long, val category: String, val message: String)

/**
 * What happened in the app lately, kept in memory only (never written to disk, gone when the app is closed), for
 * a bug report: connection changes and the gateway-admin pages' errors. Every message is redacted as it's
 * recorded and again on export, so keys, tokens, tickets, addresses and accounts don't leave the phone in it.
 */
class DiagnosticsLog(
    private val clock: () -> Long = { getTimeMillis() },
    private val maxEntries: Int = 500,
) {
    private val _events = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val events: StateFlow<List<DiagnosticEvent>> = _events.asStateFlow()

    fun record(category: String, message: String) {
        val entry = DiagnosticEvent(clock(), category, redact(message))
        _events.update { (it + entry).takeLast(maxEntries) }
    }

    fun clear() {
        _events.value = emptyList()
    }

    /** The log as plain text for a bug report: a [header] (the app's version), then one line per event, oldest first. */
    fun exportText(header: String): String = buildString {
        appendLine(redact(header))
        appendLine("Events: ${_events.value.size} (secrets, addresses and accounts redacted)")
        for (event in _events.value) {
            append(formatTime(event.timeMillis)).append("  ").append(event.category).append("  ").appendLine(redact(event.message))
        }
    }

    companion object {
        private val RULES: List<Pair<Regex, (MatchResult) -> String>> = listOf(
            // Private key blocks first: everything inside goes.
            Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""") to { _ -> "[REDACTED_PRIVATE_KEY]" },
            Regex("""(?i)(bearer\s+)[A-Za-z0-9._~+/=-]+""") to { m -> "${m.groupValues[1]}[REDACTED]" },
            // A WebSocket ticket travels in the subprotocol list.
            Regex("""(hermes-gateway-ticket\.)[A-Za-z0-9._~+/=-]+""") to { m -> "${m.groupValues[1]}[REDACTED]" },
            Regex("""(?i)\b((?:access_|refresh_|id_)?token|ticket|password|passwd|secret|api[_-]?key|authorization|cookie|code)(["']?\s*[:=]\s*["']?)[^\s,;&"']+""") to
                { m -> "${m.groupValues[1]}${m.groupValues[2]}[REDACTED]" },
            Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""") to { _ -> "[REDACTED_JWT]" },
            Regex("""\b(?:sk|nvapi|ghp|gho|ghu|ghs|github_pat|xox[baprs]|hf)[-_][A-Za-z0-9_-]{8,}""") to { _ -> "[REDACTED_KEY]" },
            Regex("""\bAKIA[0-9A-Z]{16}\b""") to { _ -> "[REDACTED_KEY]" },
            Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""") to { _ -> "[EMAIL]" },
            // Web addresses keep their scheme only: hosts on the user's network are theirs.
            Regex("""\b(https?|wss?)://[^\s"'<>)]+""") to { m -> "${m.groupValues[1]}://[HOST]" },
            Regex("""\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b""") to { _ -> "[IP]" },
            Regex("""\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.ts\.net\b""", RegexOption.IGNORE_CASE) to { _ -> "[HOST]" },
        )

        /** [input] with keys, tokens, tickets, emails, web addresses and IP addresses taken out. */
        fun redact(input: String): String = RULES.fold(input) { text, (pattern, replace) -> pattern.replace(text, replace) }

        /** UTC `HH:MM:SS.mmm` of the day: enough to order events without saying where the phone is. */
        fun formatTime(millis: Long): String {
            val dayMs = ((millis % 86_400_000L) + 86_400_000L) % 86_400_000L
            val h = dayMs / 3_600_000
            val m = dayMs / 60_000 % 60
            val s = dayMs / 1000 % 60
            val ms = dayMs % 1000
            return "${pad(h)}:${pad(m)}:${pad(s)}.${ms.toString().padStart(3, '0')}Z"
        }

        private fun pad(v: Long) = v.toString().padStart(2, '0')
    }
}

/** Records the gateway connection's changes into [log]: connecting, connected, retrying and why, sign-in ended. */
class DiagnosticsRecorder(private val log: DiagnosticsLog, private val connection: GatewayConnection, scope: CoroutineScope) {
    init {
        scope.launch {
            connection.state.map(::describe).distinctUntilChanged().collect { line -> line?.let { log.record("connection", it) } }
        }
    }

    companion object {
        /** One line for a connection state; null for states not worth a line (an attempt number ticking). */
        internal fun describe(state: ConnectionState): String? = when (state) {
            ConnectionState.Idle -> "idle"
            is ConnectionState.Connecting -> "connecting"
            is ConnectionState.Connected -> "connected"
            is ConnectionState.Reconnecting -> "lost, retrying: ${state.reason}"
            ConnectionState.SessionExpired -> "sign-in expired"
            is ConnectionState.Failed -> "failed: ${state.reason}"
        }
    }
}
