package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.accessHostKey
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** A header sent to one gateway on every request and its live connection's upgrade, for a proxy in front of it. */
@Serializable
data class ReachHeader(val name: String, val value: String)

@Serializable
enum class ReachProxyType { Http, Socks5 }

/**
 * The proxy one gateway is reached through. [password] (HTTP proxies only) is a secret: kept in the encrypted store,
 * never logged or shown back.
 */
@Serializable
data class ReachProxy(
    val type: ReachProxyType,
    val host: String,
    val port: Int,
    val user: String? = null,
    val password: String? = null,
)

/**
 * How one gateway is reached, beyond its address: all off until the user turns them on for it.
 *
 * Certificates: [trustUserCas] accepts a certificate signed by a CA the user installed on this device (Android), and
 * [pins] holds the certificate key the user accepted for each of its origins (`host:port` → `sha256/<base64 SPKI>`),
 * which from then on is the only one taken there. Proxy front doors: [headers] go with every HTTPS request to it, and
 * [proxy] carries its traffic. Waking: [wakeMac] is its network card's address for a Wake-on-LAN packet, sent to
 * [wakeBroadcast] (the LAN's broadcast address) or asked of [wakeHelperUrl] (an always-on machine on the same LAN);
 * [autoWake] sends it by itself when the gateway stops answering, else only a tap does.
 */
@Serializable
data class ReachGatewaySettings(
    val trustUserCas: Boolean = false,
    val pins: Map<String, String> = emptyMap(),
    val headers: List<ReachHeader> = emptyList(),
    val proxy: ReachProxy? = null,
    val wakeMac: String? = null,
    val wakeBroadcast: String? = null,
    val wakePort: Int = REACH_WAKE_PORT,
    val wakeHelperUrl: String? = null,
    val autoWake: Boolean = false,
    /** Through an SSH tunnel or an encrypted relay instead of straight to it (transport/TransportSettings.kt). */
    val transport: dev.hermeskotlin.core.transport.TransportChoice = dev.hermeskotlin.core.transport.TransportChoice(),
) {
    val canWake: Boolean get() = wakeMac?.let(::reachParseMac) != null
}

/** The UDP port Wake-on-LAN packets go to unless told otherwise (9, discard). */
const val REACH_WAKE_PORT = 9

/** `host:port` as [ReachGatewaySettings.pins] keys it: the host lower case, without brackets or a trailing dot. */
fun reachOriginKey(host: String, port: Int): String = "${accessHostKey(host)}:$port"

/**
 * The per-gateway [ReachGatewaySettings], kept in the encrypted [KeyValueStore] by the gateway's address. The TLS,
 * proxy and header code asks it from network threads ([forOrigin]), so it keeps a loaded copy; before the first load
 * a lookup reads the store, so a pinned gateway is never reached unpinned.
 */
class ReachStore(private val store: KeyValueStore, private val gateways: GatewayRepository? = null) {

    private val mutex = Mutex()
    private val _all = MutableStateFlow<Map<String, ReachGatewaySettings>?>(null)

    /** Every gateway's settings by its address; null until first read. */
    val all: StateFlow<Map<String, ReachGatewaySettings>?> = _all.asStateFlow()

    init {
        ReachRuntime.store = this
    }

    suspend fun get(gateway: String): ReachGatewaySettings = load()[gateway] ?: ReachGatewaySettings()

    suspend fun update(gateway: String, transform: (ReachGatewaySettings) -> ReachGatewaySettings) = mutex.withLock {
        val current = loadLocked()
        val next = transform(current[gateway] ?: ReachGatewaySettings())
        val map = if (next == ReachGatewaySettings()) current - gateway else current + (gateway to next)
        if (map == current) return@withLock
        if (map.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(SERIALIZER, map))
        _all.value = map
        ReachRuntime.changed(gateway)
    }

    /** Forgets [gateway]'s settings, as removing it does. */
    suspend fun forget(gateway: String) = update(gateway) { ReachGatewaySettings() }

    /**
     * The settings for the gateway reached at [host]:[port] over [https] (or http): one whose own address is there, or
     * whose home-network address is. Null when none is (most requests: nothing to apply).
     */
    suspend fun forOrigin(host: String, port: Int, https: Boolean? = null): ReachGatewaySettings? =
        reachSettingsFor(load(), gateways?.list?.value?.gateways.orEmpty().map { it.url to it.localUrl }, host, port, https)

    /** [forOrigin] for code that can't suspend: from the loaded copy, or a first read of the store. */
    fun forOriginBlocking(host: String, port: Int, https: Boolean? = null): ReachGatewaySettings? {
        val loaded = _all.value ?: reachBlocking { load() }
        return reachSettingsFor(loaded, gateways?.list?.value?.gateways.orEmpty().map { it.url to it.localUrl }, host, port, https)
    }

    private suspend fun load(): Map<String, ReachGatewaySettings> = _all.value ?: mutex.withLock { loadLocked() }

    private suspend fun loadLocked(): Map<String, ReachGatewaySettings> = _all.value
        ?: (store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(SERIALIZER, it) }.getOrNull() } ?: emptyMap())
            .also { _all.value = it }

    private companion object {
        const val KEY = "reach_gateways.v1"
        val SERIALIZER = MapSerializer(String.serializer(), ReachGatewaySettings.serializer())
    }
}

/**
 * The settings in [all] for a request to [host]:[port]: the gateway saved at that address, or whose home-network
 * address ([homes]: each saved gateway's address and home address) is there. [https] narrows it to that scheme.
 */
fun reachSettingsFor(
    all: Map<String, ReachGatewaySettings>,
    homes: List<Pair<String, String?>>,
    host: String,
    port: Int,
    https: Boolean? = null,
): ReachGatewaySettings? {
    if (all.isEmpty()) return null
    val key = reachOriginKey(host, port)
    fun matches(address: String?): Boolean {
        val url = address?.let { runCatching { Url(GatewayUrl.parse(it).value) }.getOrNull() } ?: return false
        if (https != null && (url.protocol == URLProtocol.HTTPS) != https) return false
        return reachOriginKey(url.host, url.port) == key
    }
    all.entries.firstOrNull { matches(it.key) }?.let { return it.value }
    val home = homes.firstOrNull { (_, local) -> matches(local) }?.first ?: return null
    return all[home]
}

/** Where the network code finds the [ReachStore] the app made, and hears when a gateway's settings change. */
object ReachRuntime {
    @kotlin.concurrent.Volatile var store: ReachStore? = null

    @kotlin.concurrent.Volatile private var listeners: List<(String) -> Unit> = emptyList()

    /** Calls [listener] with the gateway whose settings changed, so pooled connections made the old way are dropped. */
    fun onChanged(listener: (gateway: String) -> Unit) {
        listeners = listeners + listener
    }

    internal fun changed(gateway: String) = listeners.forEach { runCatching { it(gateway) } }
}

/** Runs [block] to its end on this thread: network threads that must not go on without the stored settings. */
internal expect fun <T> reachBlocking(block: suspend () -> T): T
