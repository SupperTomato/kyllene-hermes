package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.connection.NetworkChanges
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Where the tailnet node is. */
enum class TailnetPhase {
    /** This build has no node (the desktop, the `foss` build, a phone that isn't 64-bit ARM). */
    Unavailable,
    Off,
    Starting,

    /** Waiting for the user to sign in with the link ([TailnetStatus.authUrl]). */
    NeedsLogin,

    /** Signed in, waiting for the tailnet's admin to approve this device. */
    NeedsApproval,
    Running,
    Stopped,
    Error,
}

@Serializable
data class TailnetPeer(
    val name: String = "",
    val dns: String = "",
    val ip: String = "",
    val os: String? = null,
    val online: Boolean = false,
    val direct: String? = null,
    val relay: String? = null,
)

data class TailnetStatus(
    val phase: TailnetPhase,
    val authUrl: String? = null,
    /** This node's MagicDNS name. */
    val name: String? = null,
    val ip: String? = null,
    val tailnet: String? = null,
    val peers: List<TailnetPeer> = emptyList(),
    val health: List<String> = emptyList(),
    val error: String? = null,
) {
    /** The peer [host] names (its MagicDNS name or tailnet address), if it's on this tailnet. */
    fun peerFor(host: String): TailnetPeer? {
        val h = host.lowercase().trim('[', ']').trimEnd('.')
        return peers.firstOrNull { it.dns.lowercase().trimEnd('.') == h || it.ip == h || it.dns.substringBefore('.').lowercase() == h }
    }
}

data class TailnetPing(val ok: Boolean, val millis: Double? = null, val path: String? = null, val error: String? = null)

/**
 * Luna's own tailnet node (Android `full` build): a full tailnet device inside the app, not a VPN. It carries only
 * the app's own connections to tailnet hosts, and only once the user turned it on and signed in.
 */
interface TailnetNode {
    val available: Boolean
    val status: StateFlow<TailnetStatus>

    /** Starts it as [name] (keeps its login from last time); nothing when already running. */
    suspend fun start(name: String)

    /** Stops it; its login stays for the next start. */
    suspend fun stop()

    /** Asks for a sign-in link ([TailnetStatus.authUrl] once it comes). */
    suspend fun signIn()

    /** Logs this device out of the tailnet. */
    suspend fun signOut()

    /** A ping through the tunnel to [host] (a tailnet address or name). */
    suspend fun ping(host: String): TailnetPing

    /** Stops it and deletes its keys and state from this device. */
    suspend fun forget()

    /** Reads its state again now. */
    suspend fun refresh()

    /** The phone's network changed: look for paths again. */
    suspend fun networkChanged()

    /** Traffic stalled: rebind and look for a new path. */
    suspend fun unstick()
}

/** Where there is no built-in node. */
object NoTailnetNode : TailnetNode {
    override val available = false
    override val status: StateFlow<TailnetStatus> = MutableStateFlow(TailnetStatus(TailnetPhase.Unavailable))
    override suspend fun start(name: String) = Unit
    override suspend fun stop() = Unit
    override suspend fun signIn() = Unit
    override suspend fun signOut() = Unit
    override suspend fun ping(host: String) = TailnetPing(false, error = "unavailable")
    override suspend fun forget() = Unit
    override suspend fun refresh() = Unit
    override suspend fun networkChanged() = Unit
    override suspend fun unstick() = Unit
}

@Serializable
private data class SnapshotJson(
    val state: String = "",
    val authUrl: String? = null,
    val name: String? = null,
    val ip: String? = null,
    val tailnet: String? = null,
    val health: List<String> = emptyList(),
    val peers: List<TailnetPeer> = emptyList(),
    val error: String? = null,
)

@Serializable
private data class PingJson(val ok: Boolean = false, val ms: Double? = null, val path: String? = null, val error: String? = null)

/** The node's own state report (tailnet/tailnode.go Snapshot) as [TailnetStatus]. */
fun tailnetParseSnapshot(json: String): TailnetStatus {
    val s = runCatching { HermesJson.decodeFromString(SnapshotJson.serializer(), json) }.getOrNull()
        ?: return TailnetStatus(TailnetPhase.Error, error = "unreadable state")
    val phase = when (s.state) {
        "Off" -> TailnetPhase.Off
        "Starting", "NoState" -> TailnetPhase.Starting
        "NeedsLogin" -> TailnetPhase.NeedsLogin
        "NeedsMachineAuth" -> TailnetPhase.NeedsApproval
        "Running" -> TailnetPhase.Running
        "Stopped" -> TailnetPhase.Stopped
        else -> TailnetPhase.Error
    }
    return TailnetStatus(
        phase = phase,
        authUrl = s.authUrl?.takeIf { it.startsWith("https://") },
        name = s.name,
        ip = s.ip,
        tailnet = s.tailnet,
        peers = s.peers,
        health = s.health,
        error = s.error,
    )
}

/** The node's ping report (tailnode.go Ping) as [TailnetPing]. */
fun tailnetParsePing(json: String): TailnetPing {
    val p = runCatching { HermesJson.decodeFromString(PingJson.serializer(), json) }.getOrNull() ?: return TailnetPing(false, error = "unreadable")
    return TailnetPing(p.ok, p.ms, p.path, p.error)
}

/** A name a tailnet takes: lower case letters, digits and dashes, at most 40, never blank. */
fun tailnetHostname(wanted: String, model: String): String {
    fun clean(s: String) = s.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
        .replace(Regex("-+"), "-").trim('-').take(40).trim('-')
    return clean(wanted).ifEmpty { clean("luna-$model").ifEmpty { "luna" } }
}

/**
 * Keeps the node running exactly while the user has it on ([Transports4Settings.tailnetNode]), under the name they
 * chose, and tells it when the phone's network changes; [onNetworkChange] drops tunnels made on the old network.
 */
class TailnetController(
    private val node: TailnetNode,
    private val settings: SettingsStore,
    private val changes: NetworkChanges,
    private val scope: CoroutineScope,
    private val model: String,
    private val onNetworkChange: () -> Unit = {},
) {
    fun start() {
        scope.launch {
            changes.changes().collect {
                runCatching(onNetworkChange)
                if (node.available && settings.settings.value?.transports4?.tailnetNode == true) node.networkChanged()
            }
        }
        if (!node.available) return
        scope.launch {
            settings.settings.filterNotNull().map { it.transports4 }.distinctUntilChanged().collect { s ->
                // A new name restarts it under that name (TailnetNode.start).
                if (s.tailnetNode) node.start(tailnetHostname(s.tailnetName, model)) else node.stop()
            }
        }
    }
}
