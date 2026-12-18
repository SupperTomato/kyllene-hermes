package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.accessHostKey
import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.reach.ReachRuntime
import io.ktor.http.Url
import okhttp3.Dns
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.ConcurrentHashMap
import javax.net.SocketFactory

/**
 * A way to [host]:[port] other than straight there: [enter] connects a fresh socket to a loopback port of this
 * device that carries its bytes there (an SSH tunnel, the relay, the tailnet node). The socket stays a real TCP
 * socket, so TLS, WebSockets and everything OkHttp does over it work unchanged, and the gateway sees the same Host
 * and certificate checks as before.
 */
interface TransportDoor {
    fun enter(socket: TransportSocket, host: String, port: Int, timeoutMs: Int)
}

/** What the router decided for a host: through [door], always or only when the direct way doesn't answer. */
class TransportPlan(val door: TransportDoor, val always: Boolean, val gateway: String?)

/** The open transports, by gateway: the door for its [TransportChoice], built when first asked; null when it has none. */
fun interface TransportGateLookup {
    fun door(gateway: String, choice: TransportChoice): TransportDoor?
}

/** The tailnet node's side of routing, once it runs: its [door] while it can carry traffic, else null. */
fun interface TransportTailnetDoor {
    fun door(): TransportDoor?
}

/**
 * Where the gateway client's sockets learn their way: per gateway, its [TransportChoice] (in the reach store), and
 * for tailnet hosts the built-in node while it runs. Everything else goes direct, exactly as before.
 */
object TransportRuntime {
    @Volatile var tailnet: TransportTailnetDoor? = null
    @Volatile var gates: TransportGateLookup? = null

    @Volatile private var listeners: List<() -> Unit> = emptyList()

    /** Calls [listener] when the tailnet node starts or stops carrying traffic (gateways' own changes: ReachRuntime). */
    fun onChanged(listener: () -> Unit) {
        listeners = listeners + listener
    }

    fun changed() = listeners.forEach { runCatching { it() } }

    /**
     * The plan for [host] ([port], when known: DNS lookups don't know it). A gateway's own transport comes first;
     * then the tailnet node for tailnet hosts. Null for direct. Never throws.
     */
    fun plan(host: String, port: Int?): TransportPlan? = runCatching {
        gatewayPlan(host, port) ?: tailnetPlan(host)
    }.getOrNull()

    /** The tailnet node's plan for [host] alone (an SSH host on the tailnet), never a gateway's own transport. */
    fun tailnetPlan(host: String): TransportPlan? {
        if (!transportIsTailnetHost(host)) return null
        val door = tailnet?.door() ?: return null
        return TransportPlan(door, always = true, gateway = null)
    }

    private fun gatewayPlan(host: String, port: Int?): TransportPlan? {
        val gates = gates ?: return null
        val store = ReachRuntime.store ?: return null
        // The loaded copy; before the first load, one read of the store (as the TLS code does).
        val all = store.all.value ?: run {
            store.forOriginBlocking(host, port ?: 0)
            store.all.value
        } ?: return null
        val match = transportGatewayFor(all, host, port) ?: return null
        val door = gates.door(match.first, match.second) ?: return null
        return TransportPlan(door, always = match.second.use == TransportUse.Always, gateway = match.first)
    }
}

/**
 * The gateway (its saved address and transport) whose own address is [host] (and [port], when given) and which
 * goes through a transport. A gateway's home-network address is never routed: on the home network it's direct.
 */
fun transportGatewayFor(all: Map<String, ReachGatewaySettings>, host: String, port: Int?): Pair<String, TransportChoice>? {
    val key = accessHostKey(host)
    for ((address, settings) in all) {
        val choice = settings.transport
        if (!choice.routed) continue
        val url = runCatching { Url(GatewayUrl.parse(address).value) }.getOrNull() ?: continue
        if (accessHostKey(url.host) != key) continue
        if (port != null && url.port != port) continue
        return address to choice
    }
    return null
}

/** An address that marks "carried by a transport": never connected to, since [TransportSocket] takes it first. */
internal fun transportPlaceholder(host: String): InetAddress = InetAddress.getByAddress(host, byteArrayOf(0, 0, 0, 0))

/**
 * The gateway client's DNS: a host with a transport that is used always gets a placeholder address (its name may
 * not even resolve here, like a gateway on its host's loopback); one used when the direct way fails gets its real
 * addresses, or the placeholder when it has none. Everything else is looked up as before.
 */
class TransportDns(private val system: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val plan = TransportRuntime.plan(hostname, null) ?: return system.lookup(hostname)
        if (plan.always) return listOf(transportPlaceholder(hostname))
        val real = runCatching { system.lookup(hostname) }.getOrNull()
        return if (real.isNullOrEmpty()) listOf(transportPlaceholder(hostname)) else real
    }
}

/**
 * A plain socket that asks the router before it connects: no plan, it connects as any socket; a plan sends it
 * through the plan's door (for "when the direct way fails", only once a quick check found the direct way closed).
 */
class TransportSocket : Socket() {
    /** Where this socket really leads when a door carries it (it's connected to a loopback port of the door). */
    @Volatile private var routedTo: InetSocketAddress? = null

    /**
     * The gateway's port, not the door's: TLS over this socket checks a gateway's pinned certificate by host and port
     * (reach/ReachTrust.kt), and the layered TLS socket reports this socket's port.
     */
    override fun getPort(): Int = routedTo?.port ?: super.getPort()

    override fun getRemoteSocketAddress(): SocketAddress? = routedTo ?: super.getRemoteSocketAddress()

    override fun connect(endpoint: SocketAddress, timeout: Int) {
        val target = endpoint as? InetSocketAddress ?: return super.connect(endpoint, timeout)
        val host = target.hostString
        val port = target.port
        val placeholder = target.address?.isAnyLocalAddress == true
        val plan = TransportRuntime.plan(host, port)
        if (plan == null) {
            // A placeholder from a lookup that matched another port of this host (or a way since taken away): the
            // real address, looked up now.
            if (placeholder) return super.connect(InetSocketAddress(InetAddress.getByName(host), port), timeout)
            return super.connect(endpoint, timeout)
        }
        val through = placeholder || plan.always || !TransportDirectProbe.reachable(host, port)
        if (!through) return super.connect(endpoint, timeout)
        plan.door.enter(this, host, port, timeout)
        routedTo = InetSocketAddress.createUnresolved(host, port)
    }

    /** Connects this socket as it is, past the router: for doors. */
    fun connectDirect(endpoint: SocketAddress, timeout: Int) = super.connect(endpoint, timeout)
}

/** Makes [TransportSocket]s, so every connection the gateway client opens asks the router first. */
class TransportSocketFactory : SocketFactory() {
    override fun createSocket(): Socket = TransportSocket()
    override fun createSocket(host: String, port: Int): Socket = TransportSocket().apply { connect(InetSocketAddress(host, port)) }
    override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        TransportSocket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port))
        }
    override fun createSocket(host: InetAddress, port: Int): Socket = TransportSocket().apply { connect(InetSocketAddress(host, port)) }
    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        TransportSocket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port))
        }
}

/**
 * Whether a gateway answers at its own address, for transports used only when it doesn't: one TCP connect of a few
 * seconds, remembered for a while so a page of requests doesn't wait on it each time.
 */
object TransportDirectProbe {
    private class Seen(val open: Boolean, val atMillis: Long)
    private val seen = ConcurrentHashMap<String, Seen>()

    @Volatile var timeoutMs: Int = 2_500
    @Volatile internal var clock: () -> Long = System::currentTimeMillis

    fun reachable(host: String, port: Int): Boolean {
        val key = "${accessHostKey(host)}:$port"
        val now = clock()
        seen[key]?.let { if (now - it.atMillis < if (it.open) OPEN_FOR_MS else CLOSED_FOR_MS) return it.open }
        val open = try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            true
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        seen[key] = Seen(open, now)
        return open
    }

    /** Forgets what was seen: the network changed. */
    fun forget() = seen.clear()

    private const val OPEN_FOR_MS = 60_000L
    private const val CLOSED_FOR_MS = 20_000L
}
