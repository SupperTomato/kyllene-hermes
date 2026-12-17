package dev.hermeskotlin.core.gateway

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet6Address
import java.net.InetAddress

/**
 * A phone is on the gateway's own network while it has Wi-Fi or Ethernet. With a VPN such as Tailscale on, the VPN
 * is the default network, so the networks under it are asked too: the home Wi-Fi is still there beneath it.
 */
class AndroidLocalNetwork(private val context: Context) : LocalNetwork {

    private val manager get() = context.getSystemService(ConnectivityManager::class.java)

    override fun onLocalNetwork(): Boolean = runCatching {
        val manager = manager ?: return false
        localLinks(manager).isNotEmpty()
    }.getOrDefault(false)

    override fun reachesDirectly(host: String): Boolean? = runCatching {
        val manager = manager ?: return null
        val ip = HomeSubnet.ipv4(host) ?: ipv6Literal(host) ?: return null
        val links = localLinks(manager).flatMap { props ->
            props.linkAddresses.map { HomeSubnet.Link(it.address.address, it.prefixLength) }
        }
        if (links.isEmpty()) null else HomeSubnet.contains(links, ip)
    }.getOrNull()

    /** The Wi-Fi and Ethernet networks the phone is on (not a VPN riding them), default network first. */
    @Suppress("DEPRECATION") // allNetworks: the one way to see the Wi-Fi beneath a VPN on every supported version.
    private fun localLinks(manager: ConnectivityManager): List<LinkProperties> {
        val networks: List<Network> = listOfNotNull(manager.activeNetwork) + manager.allNetworks.toList()
        return networks.distinct().mapNotNull { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@mapNotNull null
            val local = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!local || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            manager.getLinkProperties(network)
        }
    }

    // A bracketed or bare IPv6 literal; InetAddress parses literals without a lookup.
    private fun ipv6Literal(host: String): ByteArray? {
        val bare = host.removePrefix("[").removeSuffix("]")
        if (':' !in bare) return null
        return (runCatching { InetAddress.getByName(bare) }.getOrNull() as? Inet6Address)?.address
    }
}
