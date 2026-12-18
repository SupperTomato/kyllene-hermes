package dev.hermeskotlin.core.diagnostics

import dev.hermeskotlin.core.crash.CrashRecord
import dev.hermeskotlin.core.settings.AppSettings

/**
 * A ZIP of what helps with a bug report, built on this device, even offline (ported from Wing's
 * `diagnostic_export.dart`; Hermes HQ's one-zip share is the same idea): the app and the device, how the connection
 * stands, the notification channels, the diagnostics log, the connection timing log and the last crash's bare trace.
 * No message text, prompts, tokens, keys, addresses or host names: every text goes through [DiagnosticsLog.redact],
 * the crash part is the trace without its messages ([CrashRecord.bare]), and nothing names a gateway.
 */
object Ops4DiagnosticsBundle {
    class Input(
        val appVersion: String,
        val platform: String,
        val builtAtMillis: Long,
        /** Device and system lines the platform adds (OS, model, notification channels). */
        val deviceLines: List<String>,
        /** How the connection stands, said without the address (`Ops4ConnectionWords`). */
        val connection: String,
        val gatewayCount: Int,
        val settings: AppSettings?,
        val events: String,
        val timing: String?,
        val crash: CrashRecord?,
    )

    /** The bundle's files, name to text, in the order they're written. */
    fun files(input: Input): List<Pair<String, String>> = buildList {
        add("README.txt" to readme(input))
        add("device.txt" to buildString {
            appendLine("App: Luna ${input.appVersion} (${input.platform})")
            appendLine("Built: ${DiagnosticsLog.formatTime(input.builtAtMillis)} (UTC time of day)")
            input.deviceLines.forEach { appendLine(it) }
        })
        add("connection.txt" to buildString {
            appendLine("Now: ${input.connection}")
            appendLine("Gateways saved: ${input.gatewayCount}")
            input.settings?.let { appendLine(settingsLines(it)) }
        })
        add("events.txt" to input.events)
        input.timing?.let { add("timing.txt" to it) }
        input.crash?.let { crash ->
            add("crash.txt" to buildString {
                appendLine("Last crash: ${crash.kind}, ${crash.count} since last looked at, ${DiagnosticsLog.formatTime(crash.atMillis)}")
                appendLine("App ${crash.appVersion} on ${crash.platform} ${crash.os}")
                appendLine(crash.bare.ifBlank { crash.type })
            })
        }
    }.map { (name, text) -> name to DiagnosticsLog.redact(text) }

    /** How the connection stands, by kind only: a failure's own words can quote an address. */
    fun connectionWords(state: dev.hermeskotlin.core.connection.ConnectionState): String = when (state) {
        dev.hermeskotlin.core.connection.ConnectionState.Idle -> "idle"
        is dev.hermeskotlin.core.connection.ConnectionState.Connecting -> "connecting (attempt ${state.attempt})"
        is dev.hermeskotlin.core.connection.ConnectionState.Connected -> "connected"
        is dev.hermeskotlin.core.connection.ConnectionState.Reconnecting -> "reconnecting (attempt ${state.attempt}): ${state.failure::class.simpleName}"
        dev.hermeskotlin.core.connection.ConnectionState.SessionExpired -> "sign-in expired"
        is dev.hermeskotlin.core.connection.ConnectionState.Failed -> "failed: ${state.failure::class.simpleName}"
    }

    /** The ZIP's bytes. */
    fun zip(input: Input): ByteArray = ops4Zip(files(input).map { (name, text) -> name to text.encodeToByteArray() })

    /** A file name with the UTC day and time it was made, nothing else. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun fileName(millis: Long): String =
        "luna-diagnostics-" + kotlin.time.Instant.fromEpochMilliseconds(millis).toString().take(16).replace(":", "").replace("T", "-") + ".zip"

    /** The settings that change how the connection and notifications behave, as switches only: no values that name anything. */
    internal fun settingsLines(s: AppSettings): String = listOf(
        "Notifications anywhere" to s.pushAnywhere,
        "Scheduled-job alarms" to s.cronAlarms,
        "Host health alerts" to s.ops4Device.hostAlerts,
        "Connection timing log" to s.ops4Device.timingLog,
        "Hide notification content" to s.notifyHideContent,
    ).joinToString("\n") { (name, on) -> "$name: ${if (on) "on" else "off"}" } + "\nQuiet hours: ${s.notifyQuietMode.name}"

    private fun readme(input: Input) = buildString {
        appendLine("Luna diagnostics bundle")
        appendLine()
        appendLine("Made on this device. It holds no message text, prompts, tokens, keys, addresses or host names:")
        appendLine("every line is redacted, and the crash trace keeps only class names and code lines.")
        appendLine()
        appendLine("device.txt      the app's version and this device's system")
        appendLine("connection.txt  how the connection stands, and which related settings are on")
        appendLine("events.txt      the diagnostics log: connection changes and errors (kept in memory only)")
        if (input.timing != null) appendLine("timing.txt      the connection timing log (Settings > About)")
        if (input.crash != null) appendLine("crash.txt       the last crash, without its messages")
    }
}

/** A plain ZIP of [files] (name to bytes). */
expect fun ops4Zip(files: List<Pair<String, ByteArray>>): ByteArray
