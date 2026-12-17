package dev.hermeskotlin.core.crash

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The last time the app ended in a crash, kept on this device and shown at the next launch.
 *
 * [trace] is the stack trace with every message redacted ([DiagnosticsLog.redact]: keys, tokens, addresses, emails):
 * it's what the app shows and copies. [bare] is the same trace with the messages taken out altogether, only the
 * exceptions' class names and the code's frames: the only thing a report sent off the device carries, as a message
 * can quote anything (a chat's text, a reply). [kind] is `crash`, or on Android `anr` / `native` from the system's
 * record of how the app last ended, which has no trace.
 */
@Serializable
data class CrashRecord(
    val atMillis: Long,
    val kind: String = KIND_CRASH,
    val thread: String = "",
    /** The exception's class name, for a one-line summary. */
    val type: String = "",
    val trace: String = "",
    val bare: String = "",
    val appVersion: String = "",
    val platform: String = "",
    val os: String = "",
    /** How many crashes there were since the last one was looked at. */
    val count: Int = 1,
) {
    companion object {
        const val KIND_CRASH = "crash"
        const val KIND_ANR = "anr"
        const val KIND_NATIVE = "native"
    }
}

/** The app's last crash, if it hasn't been dealt with: what the next launch offers to look at, copy or send. */
interface CrashReports {
    /** The crash not yet dismissed; null when there's none. */
    val pending: StateFlow<CrashRecord?>

    /** The crash was looked at: it's forgotten, and the next launch shows nothing. */
    fun dismiss()
}

/** The crash as text to copy or read: what, when and where, then the redacted trace. */
fun CrashRecord.reportText(time: String = DiagnosticsLog.formatTime(atMillis)): String = buildString {
    appendLine("Kyllene ${appVersion.ifBlank { "?" }} on ${platform.ifBlank { "?" }}${if (os.isNotBlank()) " ($os)" else ""}")
    appendLine("When: $time (UTC)")
    appendLine("What: $kind${if (type.isNotBlank()) ", $type" else ""}${if (count > 1) " (×$count)" else ""}")
    if (thread.isNotBlank()) appendLine("Thread: ${DiagnosticsLog.redact(thread)}")
    appendLine()
    append(DiagnosticsLog.redact(trace).ifBlank { bare })
}

/**
 * [text] as a collector's OTLP/HTTP logs address: an `http(s)://` address, with `/v1/logs` added unless it's there.
 * Null for anything else (blank, another scheme, no host).
 */
fun crashCollectorEndpoint(text: String?): String? {
    val raw = text?.trim().orEmpty()
    if (raw.isEmpty() || raw.any { it.isWhitespace() }) return null
    val scheme = raw.substringBefore("://", "").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val rest = raw.substringAfter("://")
    if (rest.substringBefore('/').substringBefore('?').isEmpty()) return null
    val base = raw.substringBefore('?').substringBefore('#').trimEnd('/')
    return if (base.endsWith(OTLP_LOGS)) base else base + OTLP_LOGS
}

private const val OTLP_LOGS = "/v1/logs"

/**
 * One OTLP log record (JSON encoding of `ExportLogsServiceRequest`) for [record], from what's safe to leave the
 * device: the app's version, the platform, the OS line, the kind, the exception's class and the [CrashRecord.bare]
 * trace. Never the redacted messages, the thread's name or anything else.
 */
fun crashOtlpPayload(record: CrashRecord): JsonObject = buildJsonObject {
    putJsonArray("resourceLogs") {
        addJsonObject {
            putJsonObject("resource") {
                putJsonArray("attributes") {
                    attribute("service.name", "kyllene")
                    attribute("service.version", record.appVersion)
                    attribute("os.type", record.platform)
                    attribute("os.description", record.os)
                }
            }
            putJsonArray("scopeLogs") {
                addJsonObject {
                    putJsonObject("scope") { put("name", "kyllene.crash") }
                    putJsonArray("logRecords") {
                        addJsonObject {
                            put("timeUnixNano", (record.atMillis * 1_000_000L).toString())
                            put("severityNumber", 21)
                            put("severityText", "FATAL")
                            putJsonObject("body") { put("stringValue", "${record.kind}: ${record.type.ifBlank { "unknown" }}") }
                            putJsonArray("attributes") {
                                attribute("exception.type", record.type)
                                attribute("exception.stacktrace", record.bare)
                                attribute("kyllene.crash.kind", record.kind)
                                addJsonObject {
                                    put("key", "kyllene.crash.count")
                                    putJsonObject("value") { put("intValue", record.count.toString()) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun kotlinx.serialization.json.JsonArrayBuilder.attribute(key: String, value: String) {
    addJsonObject {
        put("key", key)
        putJsonObject("value") { put("stringValue", value) }
    }
}

/** Sends a crash to the collector the user set, only when they tap Send. Never anywhere else. */
class CrashSender(private val client: HttpClient) {
    /** True when the collector at [collector] took [record]; false for a bad address or any failure. */
    suspend fun send(collector: String, record: CrashRecord): Boolean {
        val endpoint = crashCollectorEndpoint(collector) ?: return false
        return try {
            client.post(endpoint) {
                contentType(ContentType.Application.Json)
                setBody(crashOtlpPayload(record).toString())
            }.status.isSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
