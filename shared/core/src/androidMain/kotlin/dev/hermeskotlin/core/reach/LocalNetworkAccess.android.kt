package dev.hermeskotlin.core.reach

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import dev.hermeskotlin.core.gateway.HomeSubnet
import dev.hermeskotlin.core.gateway.MtlsAppContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Android's local network protection, as [LocalNetworkAccess] describes it. The context is read when asked (the
 * application context the platform module publishes at start-up); without one nothing is held back.
 */
class AndroidLocalNetworkAccess(private val context: () -> Context? = { MtlsAppContext.context }) : LocalNetworkAccess {

    override val enforced: Boolean
        get() = Build.VERSION.SDK_INT >= ANDROID_17 && (context()?.applicationInfo?.targetSdkVersion ?: 0) >= ANDROID_17

    override fun granted(): Boolean {
        if (!enforced) return true
        val ctx = context() ?: return true
        return ctx.checkSelfPermission(ACCESS_LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun isLocal(host: String): Boolean = withContext(Dispatchers.IO) {
        val bare = host.trim('[', ']').trimEnd('.')
        if (reachIsMdnsName(bare)) return@withContext true
        // A literal parses without a lookup; a name is looked up (MagicDNS answers a ts.net name with its 100.x).
        val addresses = runCatching { InetAddress.getAllByName(bare).toList() }.getOrDefault(emptyList())
        if (addresses.any { reachIsLocalAddress(it.address) }) return@withContext true
        val v6 = addresses.filterIsInstance<Inet6Address>()
        v6.isNotEmpty() && onLinkV6().let { links -> v6.any { reachOnLink(it.address, links) } }
    }

    /** The IPv6 prefixes of the Wi-Fi and Ethernet networks the device is on: Android counts them as local too. */
    @Suppress("DEPRECATION") // allNetworks: the one way to see the Wi-Fi beneath a VPN on every supported version.
    private fun onLinkV6(): List<HomeSubnet.Link> = runCatching {
        val manager = context()?.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        manager.allNetworks.toList().flatMap { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@flatMap emptyList()
            val lan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!lan || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@flatMap emptyList()
            manager.getLinkProperties(network)?.linkAddresses.orEmpty()
                .filter { it.address is Inet6Address }
                .map { HomeSubnet.Link(it.address.address, it.prefixLength) }
        }
    }.getOrDefault(emptyList())

    private companion object {
        /** Android 17's API level; a number, so this builds against any compile SDK. */
        const val ANDROID_17 = 37
    }
}

internal actual fun reachPlatformLocalNetworkAccess(): LocalNetworkAccess = AndroidLocalNetworkAccess()
