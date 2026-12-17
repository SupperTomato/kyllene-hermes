package dev.hermeskotlin.core.gateway

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** A Hermes dashboard found on the local network: its address, version and whether it asks for a sign-in. */
data class LanGateway(val url: String, val version: String?, val authRequired: Boolean)

/** The device's own IPv4 subnets (its Wi-Fi's, say), for [LanGatewaySearch]; empty where the platform can't tell. */
expect fun lanGatewayLinks(): List<HomeSubnet.Link>

/**
 * Finds Hermes dashboards on the network this device is on, for the connect screen's "Search this network": every
 * other address of its private /24 subnets is asked `GET /api/status` on [port] (at most [parallel] at a time). The
 * whole search ends after [timeoutMillis] with what answered so far. (A stock gateway doesn't announce itself over
 * mDNS, so asking the subnet finds it where browsing wouldn't.) Nothing is sent outside private ranges (a Tailscale
 * or VPN subnet isn't searched).
 */
class LanGatewaySearch(
    private val client: HttpClient,
    private val links: () -> List<HomeSubnet.Link> = ::lanGatewayLinks,
    /** Android 17's local-network permission: every address searched is local, so nothing is asked without it. */
    private val localNetwork: dev.hermeskotlin.core.reach.LocalNetworkAccess = dev.hermeskotlin.core.reach.LocalNetworkAccess.Open,
) {
    /** Whether a search would be held back by Android 17 until the user allows the local network. */
    val blocked: Boolean get() = localNetwork.enforced && !localNetwork.granted()

    suspend fun search(port: Int = DEFAULT_PORT, timeoutMillis: Long = SEARCH_MILLIS, parallel: Int = PARALLEL): List<LanGateway> {
        if (blocked) return emptyList()
        val found = mutableListOf<LanGateway>()
        val lock = Mutex()
        val gate = Semaphore(parallel)
        withTimeoutOrNull(timeoutMillis) {
            coroutineScope {
                lanSearchHosts(links()).map { host ->
                    async { gate.withPermit { probe(GatewayUrl.parse("http://$host:$port")) }?.let { lock.withLock { found += it } } }
                }.awaitAll()
            }
        }
        return lock.withLock { found.distinctBy { it.url }.sortedBy { it.url } }
    }

    private suspend fun probe(url: GatewayUrl): LanGateway? = try {
        val response = client.get(url.resolve("api/status")) {
            accept(ContentType.Application.Json)
            timeout {
                connectTimeoutMillis = PROBE_CONNECT_MILLIS
                requestTimeoutMillis = PROBE_MILLIS
            }
        }
        val json = response.contentType()?.match(ContentType.Application.Json) == true
        if (!response.status.isSuccess() || !json) null
        else response.body<GatewayStatus>().takeIf { it.version != null }?.let { LanGateway(url.value, it.version, it.authRequired) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        /** The port `hermes dashboard` listens on unless told otherwise. */
        const val DEFAULT_PORT = 9119
        const val SEARCH_MILLIS = 8_000L
        const val PARALLEL = 32
        private const val PROBE_CONNECT_MILLIS = 1_200L
        private const val PROBE_MILLIS = 2_500L
    }
}

/**
 * The addresses to ask: for each private IPv4 subnet in [links], the other 253 addresses of the /24 around the
 * device's own (a wider subnet is searched only around the device, so the search stays small). Public, loopback,
 * link-local and CGNAT (Tailscale) addresses are left out.
 */
fun lanSearchHosts(links: List<HomeSubnet.Link>): List<String> {
    val hosts = LinkedHashSet<String>()
    for (link in links) {
        val a = link.address
        if (a.size != 4 || link.prefixLength < 16 || !isPrivateIpv4(a)) continue
        val own = a[3].toInt() and 0xFF
        val base = "${a[0].toInt() and 0xFF}.${a[1].toInt() and 0xFF}.${a[2].toInt() and 0xFF}"
        for (last in 1..254) if (last != own) hosts += "$base.$last"
    }
    return hosts.toList()
}

/** 10/8, 172.16/12 and 192.168/16. */
fun isPrivateIpv4(address: ByteArray): Boolean {
    if (address.size != 4) return false
    val a = address[0].toInt() and 0xFF
    val b = address[1].toInt() and 0xFF
    return a == 10 || a == 172 && b in 16..31 || a == 192 && b == 168
}
