package dev.hermeskotlin.core.gateway

/**
 * Whether this device is on the gateway's own network right now — a phone on the home Wi-Fi, say.
 *
 * The SSID is deliberately not consulted: reading it needs location services on, and a renamed or MAC-randomised
 * network would then look like somewhere else while the phone is in fact at home.
 */
fun interface LocalNetwork {

    fun onLocalNetwork(): Boolean

    /**
     * Whether [host], an IP address, is on a network this device is directly on (its Wi-Fi's subnet, say). Null when
     * it can't tell: [host] is a name (never looked up here), or the platform doesn't know its subnets. A home address
     * given as a LAN IP is then skipped on someone else's Wi-Fi rather than tried until it times out.
     */
    fun reachesDirectly(host: String): Boolean? = null

    companion object {
        /** For a platform that can't tell: never at home, so a gateway is always reached at its public address. */
        val Never = LocalNetwork { false }
    }
}

/**
 * Which of a gateway's addresses to open the socket at: its [SavedGateway.localUrl] while this device is on the
 * gateway's own network, its public [SavedGateway.url] everywhere else.
 *
 * The public address stays the gateway's identity — its session, its chats, its profiles — so the local address is
 * a transport choice rather than a second gateway. When it stops answering, [LocalAddressFallback] says when to go
 * back to the public one.
 */
class GatewayEndpoints(private val network: LocalNetwork) {

    fun resolve(gateway: SavedGateway): GatewayUrl {
        if (!network.onLocalNetwork()) return gateway.gatewayUrl
        val local = gateway.localGatewayUrl ?: return gateway.gatewayUrl
        val host = runCatching { local.host }.getOrNull() ?: return local
        return if (network.reachesDirectly(host) == false) gateway.gatewayUrl else local
    }
}
