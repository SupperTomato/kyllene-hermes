package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.reach.ReachProxySelector
import dev.hermeskotlin.core.reach.ReachRuntime
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineCapability
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * The gateway client's engine: every request goes to [direct], the engine built exactly as before (OkHttp's own
 * socket factory and DNS), unless its gateway has a way in that is ready ([transportRoutes]): only those go to the
 * routed engine ([buildRouted]: the same client with [transportRouting]), made the first time one is needed and made
 * again after a gateway's way in changes or the tailnet node starts or stops.
 */
@OptIn(InternalAPI::class)
class TransportSwitchEngine(
    val direct: HttpClientEngine,
    private val buildRouted: () -> HttpClientEngine,
    private val routes: suspend (host: String, port: Int) -> Boolean = ::transportRoutes,
) : HttpClientEngineBase("luna-gateway") {

    // The direct engine's own, so code that reads the gateway client's OkHttp (gatewayOkHttp) gets the direct one.
    override val config: HttpClientEngineConfig get() = direct.config
    override val supportedCapabilities: Set<HttpClientEngineCapability<*>> get() = direct.supportedCapabilities

    private val lock = Any()
    @Volatile private var routed: HttpClientEngine? = null

    /** How many routed engines were built, for tests. */
    @Volatile var routedBuilds: Int = 0
        private set

    init {
        ReachRuntime.onChanged { dropRouted() }
        TransportRuntime.onChanged { dropRouted() }
    }

    /** The engine a request to [host]:[port] goes to. */
    suspend fun engineFor(host: String, port: Int): HttpClientEngine = if (routes(host, port)) routedEngine() else direct

    override suspend fun execute(data: HttpRequestData): HttpResponseData = engineFor(data.url.host, data.url.port).execute(data)

    private fun routedEngine(): HttpClientEngine = routed ?: synchronized(lock) {
        routed ?: buildRouted().also {
            routed = it
            routedBuilds++
        }
    }

    /** Closes the routed engine; the next routed request builds it again with the settings of then. */
    fun dropRouted() {
        val old = synchronized(lock) { routed.also { routed = null } }
        old?.let { runCatching { it.close() } }
    }

    override fun close() {
        super.close()
        dropRouted()
        direct.close()
    }
}

/**
 * Whether requests to [host]:[port] go through a way in: the gateway saved at that address has SSH or the relay
 * chosen and ready, or the host is on a tailnet while the built-in node runs. Everything else is direct, also when
 * the settings can't be read.
 */
suspend fun transportRoutes(host: String, port: Int): Boolean = try {
    if (transportIsTailnetHost(host) && TransportRuntime.tailnet?.door() != null) {
        true
    } else {
        val store = ReachRuntime.store
        val all = store?.let { it.all.value ?: run { it.forOrigin(host, port); it.all.value } }
        all != null && transportGatewayFor(all, host, port) != null
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    false
}

/**
 * The routed client's own parts: sockets and lookups that ask the router, and no proxy for a gateway reached
 * through a way in that is used always. Only on the routed engine ([TransportSwitchEngine]).
 */
fun OkHttpClient.Builder.transportRouting(): OkHttpClient.Builder = this
    .socketFactory(TransportSocketFactory())
    .dns(TransportDns())
    .proxySelector(TransportProxySelector(ReachProxySelector()))

/** [fallback] (the gateway's own proxy settings), except for a gateway a way in carries always. */
class TransportProxySelector(private val fallback: ProxySelector) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> {
        val host = uri.host
        val port = if (uri.port > 0) uri.port else if (uri.scheme == "https" || uri.scheme == "wss") 443 else 80
        if (host != null && TransportRuntime.plan(host, port)?.always == true) return listOf(Proxy.NO_PROXY)
        return fallback.select(uri)
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = fallback.connectFailed(uri, sa, ioe)
}
