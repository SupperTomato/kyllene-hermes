package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.gateway.GatewayUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * One event of the Wyoming protocol (the one Home Assistant's Whisper and Piper servers speak over TCP): its [type], its
 * [data], and the raw [payload] an audio chunk carries.
 */
class WyomingEvent(val type: String, val data: JsonObject = EMPTY, val payload: ByteArray? = null) {
    /** A string in [data], or null. */
    fun text(key: String): String? = (data[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** An integer in [data], or null. */
    fun int(key: String): Int? = (data[key] as? JsonPrimitive)?.intOrNull

    override fun toString(): String = "WyomingEvent($type, $data, ${payload?.size ?: 0} bytes)"

    companion object {
        val EMPTY = JsonObject(emptyMap())
    }
}

/**
 * Where a Wyoming server listens. [parse] takes what a user types: `host`, `host:port` or `tcp://host:port/`, an IPv6
 * address in brackets too; a blank or unreadable one is null.
 */
data class WyomingAddress(val host: String, val port: Int) {
    override fun toString(): String = if (':' in host) "[$host]:$port" else "$host:$port"

    companion object {
        fun parse(text: String, defaultPort: Int): WyomingAddress? {
            var rest = text.trim()
            if ("://" in rest) rest = rest.substringAfter("://")
            rest = rest.substringBefore('/').trim()
            if (rest.isEmpty()) return null
            if (rest.startsWith("[")) {
                val host = rest.substringAfter('[').substringBefore(']')
                val port = rest.substringAfter("]", "").removePrefix(":").toIntOrNull()
                return if (host.isBlank()) null else WyomingAddress(host, port?.takeIf { it in 1..65535 } ?: defaultPort)
            }
            // A bare IPv6 address has colons but no port.
            if (rest.count { it == ':' } > 1) return WyomingAddress(rest, defaultPort)
            val host = rest.substringBefore(':')
            if (host.isBlank()) return null
            val port = rest.substringAfter(':', "").takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: return null }
            if (port != null && port !in 1..65535) return null
            return WyomingAddress(host, port ?: defaultPort)
        }

        /** The address typed in Settings, or, left blank, the gateway's own host on [defaultPort]. */
        fun resolve(typed: String, gateway: GatewayUrl?, defaultPort: Int): WyomingAddress? =
            if (typed.isBlank()) gateway?.host?.takeIf { it.isNotBlank() }?.let { WyomingAddress(it, defaultPort) } else parse(typed, defaultPort)
    }
}

/** One open connection to a Wyoming server. Every call may throw when the connection breaks. */
interface WyomingConnection {
    suspend fun send(event: WyomingEvent)

    /** The next event the server sends; throws once the server has closed the connection. */
    suspend fun receive(): WyomingEvent

    /** Closes the connection; a [receive] waiting meanwhile throws. Never throws itself. */
    fun close()
}

/** Opens [WyomingConnection]s; throws when the server can't be reached within [timeoutMs]. */
fun interface WyomingConnector {
    suspend fun connect(address: WyomingAddress, timeoutMs: Long): WyomingConnection
}

/** TCP connections from this device. */
expect fun systemWyomingConnector(): WyomingConnector

/** What a server sent for a header line: the event's type, data written in the header, and the lengths that follow. */
internal class WyomingHeader(val type: String, val inlineData: JsonObject?, val dataLength: Int, val payloadLength: Int)

private val wyomingJson = Json { ignoreUnknownKeys = true }

/** [event] as the bytes that go over the wire: a JSON header line, then its data, then its payload. */
fun encodeWyomingEvent(event: WyomingEvent): ByteArray {
    val data = event.data.toString().encodeToByteArray()
    val header = buildJsonObject {
        put("type", event.type)
        put("version", WYOMING_VERSION)
        put("data_length", data.size)
        event.payload?.let { put("payload_length", it.size) }
    }.toString().encodeToByteArray()
    val out = ByteArray(header.size + 1 + data.size + (event.payload?.size ?: 0))
    header.copyInto(out)
    out[header.size] = '\n'.code.toByte()
    data.copyInto(out, header.size + 1)
    event.payload?.copyInto(out, header.size + 1 + data.size)
    return out
}

/** Reads a header line; throws on one that isn't a Wyoming header. */
internal fun parseWyomingHeader(line: String): WyomingHeader {
    val json = wyomingJson.parseToJsonElement(line).jsonObject
    val type = (json["type"] as? JsonPrimitive)?.content ?: error("A Wyoming event without a type")
    return WyomingHeader(
        type = type,
        inlineData = json["data"] as? JsonObject,
        dataLength = (json["data_length"] as? JsonPrimitive)?.intOrNull ?: 0,
        payloadLength = (json["payload_length"] as? JsonPrimitive)?.intOrNull ?: 0,
    )
}

/** The event a [header] and the [data] bytes after it make; data in both places is merged, the bytes winning. */
internal fun wyomingEventOf(header: WyomingHeader, data: ByteArray?, payload: ByteArray?): WyomingEvent {
    val fromBytes = data?.takeIf { it.isNotEmpty() }?.let { wyomingJson.parseToJsonElement(it.decodeToString()) as? JsonObject }
    val merged = when {
        header.inlineData == null -> fromBytes ?: WyomingEvent.EMPTY
        fromBytes == null -> header.inlineData
        else -> JsonObject(header.inlineData + fromBytes)
    }
    return WyomingEvent(header.type, merged, payload)
}

/** The protocol version this client writes in its headers. */
private const val WYOMING_VERSION = "1.5.4"
