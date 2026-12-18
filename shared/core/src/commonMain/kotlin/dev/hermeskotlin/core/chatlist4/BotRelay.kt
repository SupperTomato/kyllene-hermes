package dev.hermeskotlin.core.chatlist4

import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Whether a gateway answers the relay's calls: not asked yet, yes, or it has no `bot_relay.*` methods. */
enum class RelaySupport { Unknown, Supported, Unsupported }

/** One gateway as the relay sees it. [lastDrainAt]: when its outbox was last read (epoch ms). */
data class RelayGatewayStatus(val label: String, val support: RelaySupport = RelaySupport.Unknown, val lastDrainAt: Long? = null)

/** What the relay is doing, for its settings page. */
data class BotRelayStatus(
    /** The loops are running (switched on, app open, two or more signed-in gateways). */
    val running: Boolean = false,
    /** Switched on, but waiting: the app isn't open, or fewer than two gateways are signed in. */
    val waiting: Boolean = false,
    val gateways: Map<String, RelayGatewayStatus> = emptyMap(),
    /** Messages passed on since the relay started. */
    val delivered: Int = 0,
)

/** One agent on another gateway, as `bot_relay.roster.sync` takes it (tui_gateway bots/relay.py). */
data class RelayAgent(
    val profile: String,
    val handle: String,
    val connectionId: String,
    val connectionLabel: String,
    val title: String,
    val description: String,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("profile", profile)
        put("handle", handle)
        put("connection_id", connectionId)
        put("connection_label", connectionLabel)
        put("title", title)
        put("description", description)
    }
}

/**
 * A gateway's id among the relay's peers: its address made into the gateway's handle form
 * (`[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}`), so `@bot@<id>` resolves on the others.
 */
fun relayConnectionId(gateway: SavedGateway): String {
    val raw = gateway.url.substringAfter("://").trimEnd('/').lowercase()
    val cleaned = raw.map { if (it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-') it else '-' }.joinToString("")
    return cleaned.trimStart('-', '_').take(64).trimEnd('-').ifEmpty { "gateway" }
}

/**
 * The app as the relay between bots on different gateways (chatlist4), so `message_agent @bot` reaches a bot on
 * another of the user's signed-in gateways, as Hermes Desktop's relay does. While it runs:
 * - every [rosterEveryMs] (60 s) each gateway is told the agents on the OTHER gateways (`bot_relay.roster.sync`);
 * - every [drainEveryMs] (30 s), and at once when a gateway signals `bot_relay.outbox.pending`, each gateway's outbox
 *   is read (`bot_relay.outbox.drain`); each message is delivered on its target gateway (`bot_relay.deliver`) and
 *   the answer is posted back on the sender's (`bot_relay.reply`).
 * A gateway without the methods (-32601) is marked unsupported and asked again on the next roster round.
 * It runs only while [setWanted] says it's switched on and the app is open: off, nothing is read or sent.
 * After 0-CYBERDYNE-SYSTEMS-0/hermes-bots' RelayEngine (MIT) and Hermes Desktop's relay.ts (MIT).
 */
class BotRelay(
    private val links: GatewayLinkSource,
    /** The saved gateways the user is signed in to now. */
    private val signedIn: suspend () -> List<SavedGateway>,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val rosterEveryMs: Long = RELAY_ROSTER_EVERY_MS,
    private val drainEveryMs: Long = RELAY_DRAIN_EVERY_MS,
) {
    private val _status = MutableStateFlow(BotRelayStatus())
    val status: StateFlow<BotRelayStatus> = _status.asStateFlow()

    private var job: Job? = null
    private var on = false
    private var open = false

    /** Switched on in Settings ([on]) and the app open ([open]): the relay runs only with both. */
    fun setWanted(on: Boolean, open: Boolean) {
        this.on = on
        this.open = open
        val run = on && open
        if (run && job?.isActive != true) {
            job = scope.launch { runRelay() }
        } else if (!run && job != null) {
            job?.cancel()
            job = null
        }
        _status.update { if (run) it.copy(waiting = !it.running) else BotRelayStatus(waiting = on) }
    }

    // ---- while running ----

    private class Peer(val gateway: SavedGateway, val id: String, val link: GatewayLink) {
        var support = RelaySupport.Unknown
        var watch: Job? = null
    }

    private class Pin(val sender: Peer, val envelope: JsonObject, val expiresAt: Long)

    private val lock = Mutex()
    private val peers = mutableMapOf<String, Peer>()
    private val agentCache = mutableMapOf<String, List<RelayAgent>>()
    private val pins = mutableMapOf<String, Pin>()
    private val inFlight = mutableSetOf<String>()
    private val lanes = mutableMapOf<String, Mutex>()
    private val drainWake = Channel<Unit>(Channel.CONFLATED)
    private var clearedFor: String? = null

    private suspend fun runRelay() {
        try {
            coroutineScope {
                launch {
                    while (true) {
                        syncPeers(this@coroutineScope)
                        syncRosters()
                        delay(rosterEveryMs)
                    }
                }
                launch {
                    var followUp = FOLLOW_UP_MIN_MS
                    while (true) {
                        val waitMs = if (pinsOutstanding()) followUp else drainEveryMs
                        withTimeoutOrNull(waitMs) { drainWake.receive() }
                        drain(this@coroutineScope)
                        followUp = if (pinsOutstanding()) minOf(followUp * 2, FOLLOW_UP_MAX_MS) else FOLLOW_UP_MIN_MS
                    }
                }
            }
        } finally {
            lock.withLock {
                peers.values.forEach { it.watch?.cancel(); it.link.close() }
                peers.clear()
                agentCache.clear()
                pins.clear()
                inFlight.clear()
                lanes.clear()
                clearedFor = null
            }
            _status.update { it.copy(running = false, gateways = emptyMap()) }
        }
    }

    private suspend fun pinsOutstanding(): Boolean = lock.withLock { pins.keys.any { it !in inFlight } }

    /** Opens links to newly signed-in gateways and lets departed ones go; each link's outbox signal wakes the drain. */
    private suspend fun syncPeers(scope: CoroutineScope) {
        val list = runCatching { signedIn() }.getOrElse { return }
        lock.withLock {
            val wanted = list.associateBy { it.url }
            for (url in peers.keys.toList()) if (url !in wanted) {
                peers.remove(url)?.let { it.watch?.cancel(); it.link.close(); agentCache.remove(it.id) }
            }
            for (gw in list) if (gw.url !in peers) {
                val peer = Peer(gw, relayConnectionId(gw), links.open(gw))
                peer.watch = scope.launch {
                    runCatching { peer.link.events.collect { if (it == OUTBOX_PENDING) drainWake.trySend(Unit) } }
                }
                peers[gw.url] = peer
            }
        }
        _status.update { s ->
            s.copy(
                running = list.size >= 2,
                waiting = list.size < 2,
                gateways = list.associate { gw -> gw.url to (s.gateways[gw.url] ?: RelayGatewayStatus(gw.label)) },
            )
        }
    }

    private fun mark(peer: Peer, support: RelaySupport, drainedAt: Long? = null) {
        peer.support = support
        _status.update { s ->
            val old = s.gateways[peer.gateway.url] ?: RelayGatewayStatus(peer.gateway.label)
            s.copy(gateways = s.gateways + (peer.gateway.url to old.copy(support = support, lastDrainAt = drainedAt ?: old.lastDrainAt)))
        }
    }

    /** Each gateway's own agents, then the union of the OTHERS pushed to it. */
    private suspend fun syncRosters() {
        val all = lock.withLock { peers.values.toList() }
        if (all.size < 2) {
            // A departed machine's agents would stay in the last gateway's roster: tell it once that there are none.
            val sole = all.singleOrNull() ?: return
            if (clearedFor == sole.id) return
            if (push(sole, emptyList())) clearedFor = sole.id
            return
        }
        clearedFor = null
        for (peer in all) {
            val agents = fetchAgents(peer)
            // A blip keeps the rows from before: an absent peer reads as offline to the gateway.
            if (agents != null && (agents.isNotEmpty() || agentCache[peer.id].isNullOrEmpty())) agentCache[peer.id] = agents
        }
        for (peer in all) {
            val others = all.filter { it !== peer }.flatMap { agentCache[it.id].orEmpty() }
            push(peer, others)
        }
    }

    private suspend fun push(peer: Peer, agents: List<RelayAgent>): Boolean = try {
        peer.link.call("bot_relay.roster.sync", buildJsonObject { put("agents", JsonArray(agents.map { it.toJson() })) }, CALL_MS)
        mark(peer, RelaySupport.Supported)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: RpcException) {
        if (e.code == METHOD_NOT_FOUND) mark(peer, RelaySupport.Unsupported)
        false
    } catch (_: Exception) {
        false
    }

    private suspend fun fetchAgents(peer: Peer): List<RelayAgent>? = try {
        val result = peer.link.call("profiles.list", buildJsonObject { put("include_sessions", false) }, CALL_MS) as? JsonObject
        val rows = (result?.get("profiles") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        relayAgents(rows, peer.id, peer.gateway.label)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Reads every supported gateway's outbox, pins what it holds, and delivers each pinned envelope in its lane. */
    private suspend fun drain(scope: CoroutineScope) {
        val all = lock.withLock { peers.values.toList() }
        if (all.size < 2) return
        val ids = all.map { it.id }
        for (sender in all) {
            if (sender.support == RelaySupport.Unsupported) continue
            val result = try {
                sender.link.call("bot_relay.outbox.drain", buildJsonObject { put("connections", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }, CALL_MS) as? JsonObject
            } catch (e: CancellationException) {
                throw e
            } catch (e: RpcException) {
                if (e.code == METHOD_NOT_FOUND) mark(sender, RelaySupport.Unsupported)
                continue
            } catch (_: Exception) {
                continue
            }
            mark(sender, RelaySupport.Supported, drainedAt = now())
            val envelopes = (result?.get("envelopes") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            lock.withLock {
                for (envelope in envelopes) {
                    val id = envelope.text("id") ?: continue
                    if (id in pins) continue
                    val sentAt = (envelope["created_at"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.let { (it * 1000).toLong() } ?: now()
                    pins[id] = Pin(sender, envelope, minOf(sentAt, now()) + REPLY_WAIT_MS)
                }
            }
        }
        val byId = all.associateBy { it.id }
        val ready = lock.withLock {
            val t = now()
            pins.entries.removeAll { it.value.expiresAt <= t }
            pins.filterKeys { it !in inFlight }.also { inFlight += it.keys }
        }
        for ((id, pin) in ready) {
            val laneKey = "${pin.envelope.text("target_connection")}::${pin.envelope.text("target_profile")}"
            val lane = lock.withLock { lanes.getOrPut(laneKey) { Mutex() } }
            scope.launch {
                try {
                    lane.withLock { deliver(id, pin, byId) }
                } finally {
                    lock.withLock { inFlight -= id }
                }
            }
        }
    }

    private suspend fun deliver(id: String, pin: Pin, byId: Map<String, Peer>) {
        val envelope = pin.envelope
        val targetId = envelope.text("target_connection").orEmpty()
        val target = byId[targetId]
        if (target == null) {
            // For a gateway this app doesn't reach: another relay (Hermes Desktop) may. The gateway offers a message
            // that stays unanswered again on every drain, and answers it itself once it expires, so it is left alone.
            lock.withLock { pins.remove(id) }
            return
        }
        val params = buildJsonObject {
            put("id", id)
            put("profile", envelope.text("target_profile").orEmpty())
            put("message", envelope.text("message").orEmpty())
            put("from_profile", envelope.text("from_profile").orEmpty())
            put("from_handle", envelope.text("from_handle").orEmpty())
            put("from_connection", pin.sender.id)
        }
        val result = try {
            target.link.call("bot_relay.deliver", params, DELIVER_MS) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcException) {
            val reason = (e.reason ?: (e.data?.get("reason") as? JsonPrimitive)?.contentOrNull).orEmpty().trim()
            // A transport refusal can follow a turn the target already took: never settle it as a failure.
            if (reason.isEmpty() || reason == "runtime_unavailable") return
            postReply(id, pin, error = e.message, reason = reason)
            return
        } catch (_: Exception) {
            return
        } ?: return
        when (val outcome = relayOutcome(result, id)) {
            is RelayOutcome.Reply -> postReply(id, pin, reply = outcome.text)
            is RelayOutcome.Failed -> postReply(id, pin, error = outcome.error, reason = outcome.reason)
            RelayOutcome.Pending -> Unit
        }
    }

    private suspend fun postReply(id: String, pin: Pin, reply: String? = null, error: String? = null, reason: String? = null) {
        try {
            pin.sender.link.call("bot_relay.reply", buildJsonObject {
                put("id", id)
                reply?.let { put("reply", it) }
                error?.let { put("error", it) }
                reason?.takeIf { it.isNotEmpty() }?.let { put("reason", it) }
            }, CALL_MS)
            lock.withLock { pins.remove(id) }
            if (reply != null) _status.update { it.copy(delivered = it.delivered + 1) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The sender's gateway is out of reach: the pin stays, and its waiter times out with guidance.
        }
    }

    companion object {
        const val METHOD_NOT_FOUND = -32601
        const val OUTBOX_PENDING = "bot_relay.outbox.pending"
        const val CALL_MS = 60_000L

        /** A delivery runs the target's whole turn: past the gateway's own 22-minute budget. */
        const val DELIVER_MS = 1_380_000L

        /** How long a pinned message is kept for its answer. */
        const val REPLY_WAIT_MS = 25 * 60_000L
        const val FOLLOW_UP_MIN_MS = 2_000L
        const val FOLLOW_UP_MAX_MS = 10_000L
    }
}

/** How often the relay tells each gateway the other gateways' agents. */
const val RELAY_ROSTER_EVERY_MS = 60_000L

/** How often the relay reads each gateway's outbox when no gateway has signalled. */
const val RELAY_DRAIN_EVERY_MS = 30_000L

/** What a `bot_relay.deliver` answer means for its envelope. */
sealed interface RelayOutcome {
    data class Reply(val text: String) : RelayOutcome
    data class Failed(val error: String, val reason: String?) : RelayOutcome

    /** Not settled yet (or not for this envelope): kept and asked again. */
    data object Pending : RelayOutcome
}

/**
 * Reads a `bot_relay.deliver` answer for envelope [id]: an older gateway answers `{reply}` alone; a newer one a
 * receipt that names the envelope and is `settled`, `failed`, or not done yet.
 */
fun relayOutcome(result: JsonObject, id: String): RelayOutcome {
    val status = result.text("status") ?: return RelayOutcome.Reply(result.text("reply").orEmpty())
    val refused = (result["refused"] as? JsonPrimitive)?.booleanOrNull == true
    val admitted = result.text("admission_id") != null
    if (result.text("delivery_id") != id || !(admitted || refused)) return RelayOutcome.Pending
    return when (status) {
        "settled" -> RelayOutcome.Reply(result.text("reply").orEmpty())
        "failed" -> RelayOutcome.Failed(result.text("error") ?: result.text("reply") ?: "delivery failed", result.text("reason"))
        else -> RelayOutcome.Pending
    }
}

/** A gateway's `profiles.list` rows as relay agents; its default is `@hermes` unless it has a real `hermes` profile. */
fun relayAgents(rows: List<JsonObject>, connectionId: String, label: String): List<RelayAgent> {
    val hermesTaken = rows.any { it.text("name") == "hermes" }
    return rows.mapNotNull { row ->
        val name = row.text("name") ?: return@mapNotNull null
        val meta = ((row["ui_meta"] as? JsonObject)?.get("hermes-bots") as? JsonObject)
        RelayAgent(
            profile = name,
            handle = if (name == "default" && !hermesTaken) "hermes" else name,
            connectionId = connectionId,
            connectionLabel = label.take(80),
            title = (meta?.text("title") ?: row.text("display_name")).orEmpty(),
            description = row.text("description").orEmpty(),
        )
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotEmpty() }
