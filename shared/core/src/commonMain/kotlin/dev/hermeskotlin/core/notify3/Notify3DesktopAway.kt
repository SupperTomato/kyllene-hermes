package dev.hermeskotlin.core.notify3

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The phone's side of "Desktop messages: only when I'm away". Hermes keeps who touched which client last
 * (`gateway/session_presence.py`), but only hands it to plugins; the official app gets it marked on each push. Until a
 * gateway answers [PRESENCE_METHOD] (see `docs/notifications3-gateway.md` for the patch), the phone goes by what it
 * saw itself: a turn this phone didn't start counts as sent from another device, and the user is taken as still there
 * while that device's last input (the prompt, an answer, a steer) is under [ACTIVE_MS] old, the gateway's own default.
 */
object Notify3DesktopAway {
    /** How long input at a computer counts as the user being there: the gateway's `active_seconds` default, 300 s. */
    const val ACTIVE_MS = 300_000L

    /** What a gateway with the presence patch answers: `{active: bool, idle_seconds: number}`. */
    const val PRESENCE_METHOD = "client.presence"

    /**
     * Whether a finished reply notifies under [setting]: a turn [startedHere] always does; one started elsewhere per
     * [setting], away meaning [presence] says no one is at a computer, or, when the gateway can't say (null), the last
     * input seen from elsewhere ([lastInputMillis], null when none was seen) is [ACTIVE_MS] old at [nowMillis].
     */
    fun notifies(
        setting: Notify3DesktopReplies,
        startedHere: Boolean,
        lastInputMillis: Long?,
        nowMillis: Long,
        presence: Boolean? = null,
    ): Boolean {
        if (startedHere) return true
        return when (setting) {
            Notify3DesktopReplies.Always -> true
            Notify3DesktopReplies.Never -> false
            Notify3DesktopReplies.WhenAway -> when (presence) {
                true -> false
                false -> true
                null -> lastInputMillis == null || nowMillis - lastInputMillis >= ACTIVE_MS
            }
        }
    }

    /**
     * Asks the gateway whether the user is at a computer now: true or false from a gateway with the presence patch,
     * null from one without it (method not found) or when it can't be asked.
     */
    suspend fun ask(connection: GatewayConnection): Boolean? {
        val client = (connection.state.value as? ConnectionState.Connected)?.client ?: return null
        return try {
            readPresence(client.request(PRESENCE_METHOD, timeoutMs = 3_000) as? JsonObject)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /** `{active}` read loosely; also `{clients: [{active}]}`, any active. */
    internal fun readPresence(reply: JsonObject?): Boolean? {
        reply ?: return null
        (reply["active"] as? JsonPrimitive)?.booleanOrNull?.let { return it }
        val clients = reply["clients"] as? JsonArray ?: return null
        return clients.any { client ->
            val obj = client as? JsonObject ?: return@any false
            (obj["active"] as? JsonPrimitive)?.booleanOrNull == true ||
                ((obj["idle_seconds"] as? JsonPrimitive)?.doubleOrNull?.let { it * 1000 < ACTIVE_MS } == true)
        }
    }
}

/**
 * Which turns this phone started, by stored chat: a send from the app in sight, from a notification's Reply or from
 * the watch is marked here, so its reply isn't taken for one sent from a computer. Main thread only.
 */
object Notify3LocalTurns {
    private val sentAt = LinkedHashMap<String, Long>()
    private val startedAt = LinkedHashMap<String, Pair<Long, Boolean>>()

    /** A prompt for [storedId] went out from this phone at [nowMillis]. */
    fun sent(storedId: String, nowMillis: Long) {
        sentAt[storedId] = nowMillis
        trim(sentAt)
    }

    /** A turn started in [storedId] at [nowMillis]; [here] when it's known to be this phone's (the app in sight). */
    fun started(storedId: String, nowMillis: Long, here: Boolean) {
        val mine = here || sentAt[storedId]?.let { nowMillis - it < SENT_WINDOW_MS } == true
        startedAt[storedId] = nowMillis to mine
        trim(startedAt)
    }

    /** Whether the turn in [storedId] was started here; true when its start wasn't seen (as before: it notifies). */
    fun startedHere(storedId: String): Boolean = startedAt[storedId]?.second ?: true

    /** When the turn in [storedId] started, the last input from wherever it came; null when it wasn't seen. */
    fun startedAtMillis(storedId: String): Long? = startedAt[storedId]?.first

    private fun <V> trim(map: LinkedHashMap<String, V>) {
        while (map.size > MAX) map.remove(map.keys.first())
    }

    /** A prompt sent this long before its turn starts still counts as the one that started it. */
    private const val SENT_WINDOW_MS = 60_000L
    private const val MAX = 64
}
