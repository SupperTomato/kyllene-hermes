package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/** One item of the gateway's own Inbox (`inbox.list`, Hermes `gateway/session_inbox.py`): a routine's finished run. */
data class Notify3InboxItem(
    /** The run's stored chat: reading it in full, marking it read, and continuing it all go by this. */
    val sessionId: String,
    val jobId: String,
    val jobName: String,
    /** When it was delivered, epoch seconds. */
    val deliveredAt: Double,
    /** The start of the report (the gateway keeps 280 characters). */
    val preview: String,
    val unread: Boolean,
    /** The run is still executing; it's read-only until it ends. */
    val running: Boolean,
) {
    /**
     * As one of the app's Inbox runs: its job, the run named by when it was delivered (as herald-push names a run by
     * its output file's time, so the same run read both ways is one), the report's start and the chat to continue.
     */
    fun asRun(bot: String = GATEWAY_INBOX_BOT): InboxRun = InboxRun(
        bot = bot,
        job = jobId.filter { it.isLetterOrDigit() || it in "_-." }.take(64).ifBlank { "inbox" },
        run = notify3RunName(deliveredAt.toLong()),
        label = jobName,
        at = deliveredAt.toLong(),
        text = preview,
        session = sessionId,
    )

    companion object {
        /**
         * The profile gateway-Inbox runs are filed under when the gateway's profiles couldn't be read: the Inbox is the
         * profile's, and then the app reads the launch one. With the roster read, each run keeps its own profile
         * (push4/Push4ProfileInbox.kt).
         */
        const val GATEWAY_INBOX_BOT = "default"
    }
}

/** [epochSeconds] as a run's name, `YYYY-MM-DD_HH-MM-SS` (UTC), the shape herald-push's run ids have. */
internal fun notify3RunName(epochSeconds: Long): String {
    val days = epochSeconds.floorDiv(86_400L)
    val secs = epochSeconds.mod(86_400L)
    // Days to a civil date (Howard Hinnant's algorithm).
    val z = days + 719_468
    val era = z.floorDiv(146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = doy - (153 * mp + 2) / 5 + 1
    val month = if (mp < 10) mp + 3 else mp - 9
    val year = yoe + era * 400 + if (month <= 2) 1 else 0
    fun two(n: Long) = n.toString().padStart(2, '0')
    return "${year.toString().padStart(4, '0')}-${two(month)}-${two(day)}_${two(secs / 3600)}-${two(secs % 3600 / 60)}-${two(secs % 60)}"
}

/** A page of the gateway's Inbox, and how many of the newest 200 are unread. */
data class Notify3InboxPage(val items: List<Notify3InboxItem>, val unreadCount: Int)

/**
 * The gateway's own Inbox over the dashboard socket: `inbox.list` and `inbox.read` (Hermes 1.0's session authority).
 * Routines made from a GUI chat deliver there by default, and its read state is the gateway's, shared by every client.
 * [supported] is false once the gateway said it doesn't know the method (older gateways), until the next connection.
 */
class Notify3GatewayInbox(private val connection: GatewayConnection) {
    private var unsupportedOn: Any? = null

    /** Whether this connection's gateway may have the Inbox: not yet turned down by it. */
    val supported: Boolean get() = (connection.state.value as? ConnectionState.Connected)?.client.let { it != null && it !== unsupportedOn }

    /**
     * The newest [limit] items of [profile]'s Inbox (the launch profile's when null); null when not connected or the
     * gateway has no Inbox. Throws on other failures.
     */
    suspend fun list(limit: Int = 50, profile: String? = null): Notify3InboxPage? {
        val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return null
        if (client === unsupportedOn) return null
        val reply = try {
            client.request("inbox.list", buildJsonObject {
                put("limit", limit.coerceIn(1, 200))
                if (profile != null) put("profile", profile)
            }) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcException) {
            if (unsupported(e)) {
                unsupportedOn = client
                return null
            }
            throw e
        }
        // An answer without items isn't the Inbox (a gateway that answers every method with something else).
        if (reply?.get("items") !is JsonArray) {
            unsupportedOn = client
            return null
        }
        return parse(reply)
    }

    /** Marks [sessionId] of [profile]'s Inbox (the launch profile's when null) read or unread; false when it couldn't. */
    suspend fun markRead(sessionId: String, read: Boolean = true, profile: String? = null): Boolean {
        val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return false
        if (client === unsupportedOn) return false
        return try {
            client.request("inbox.read", buildJsonObject {
                put("session_id", sessionId)
                put("read", read)
                if (profile != null) put("profile", profile)
            })
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is RpcException && unsupported(e)) unsupportedOn = client
            false
        }
    }

    companion object {
        private const val METHOD_NOT_FOUND = -32601

        /** An older gateway: no such method (or no session authority, which refuses it as unknown). */
        internal fun unsupported(e: RpcException): Boolean =
            e.code == METHOD_NOT_FOUND || e.reason == "unknown_method" || e.reason == "unsupported_control" ||
                e.message.contains("unknown method", ignoreCase = true)

        /** `{items: [...], unread_count}` read loosely; an item without a session id is left out. */
        fun parse(reply: JsonObject?): Notify3InboxPage {
            val items = (reply?.get("items") as? JsonArray).orEmpty().mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                fun text(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val session = text("session_id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Notify3InboxItem(
                    sessionId = session,
                    jobId = text("job_id"),
                    jobName = text("job_name").ifBlank { text("job_id") },
                    deliveredAt = (obj["delivered_at"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    preview = text("preview"),
                    unread = (obj["unread"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    running = (obj["running"] as? JsonPrimitive)?.booleanOrNull ?: false,
                )
            }
            val unread = (reply?.get("unread_count") as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: items.count { it.unread }
            return Notify3InboxPage(items, unread)
        }
    }
}
