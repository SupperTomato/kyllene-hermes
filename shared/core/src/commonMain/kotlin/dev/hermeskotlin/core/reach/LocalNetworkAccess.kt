package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.HomeSubnet

/**
 * Android 17's local network protection: an app that targets API 37 or higher may only reach addresses on the local
 * network once the user has allowed `ACCESS_LOCAL_NETWORK` (the "Nearby devices" group). Without it a TCP connect
 * there just times out, and UDP fails with EPERM, so the gateway would look switched off.
 *
 * - When it applies: on Android 17 or later, and only for an app whose `targetSdkVersion` is 37 or higher. An app
 *   targeting 36 or lower is granted it implicitly with `INTERNET`, and must neither declare nor request it then:
 *   declaring it below 37 drops that implicit grant (developer.android.com/privacy-and-security/local-network-permission,
 *   "Split permission model" and Path B).
 * - What is local: 169.254/16, 100.64/10 (CGNAT, so Tailscale), 10/8, 172.16/12, 192.168/16, IPv6 link-local and
 *   directly connected prefixes, multicast (224/4, ff00::/8) and 255.255.255.255
 *   (developer.android.com/privacy-and-security/local-network-definition; AOSP NetworkStackConstants
 *   IPV4_LOCAL_PREFIXES and MULTICAST_AND_BROADCAST_PREFIXES). `.local` names need it too. The device's DNS server
 *   on port 53 is exempt, and so is plain internet traffic.
 *
 * This says whether a host needs it and whether the app has it, so a connection can be refused at once with the
 * reason (and the user asked) instead of timing out.
 */
interface LocalNetworkAccess {

    /** Whether this device asks apps for local-network access at all: Android 17+, with an app targeting 37+. */
    val enforced: Boolean

    /** Whether the user allowed it (always true where it isn't [enforced]). */
    fun granted(): Boolean

    /**
     * Whether [host] is reached over the local network as Android defines it. A name is looked up first, so call
     * this off the main thread; a name that doesn't resolve counts as not local.
     */
    suspend fun isLocal(host: String): Boolean

    companion object {
        /** A platform without local network protection (the desktop, tests): nothing is ever held back. */
        val Open: LocalNetworkAccess = object : LocalNetworkAccess {
            override val enforced = false
            override fun granted() = true
            override suspend fun isLocal(host: String) = false
        }
    }
}

/** This platform's [LocalNetworkAccess]: Android's, or [LocalNetworkAccess.Open]. */
internal expect fun reachPlatformLocalNetworkAccess(): LocalNetworkAccess

/** Whether reaching [host] needs the permission this app doesn't have: refuse it now, and ask. */
suspend fun LocalNetworkAccess.blocks(host: String): Boolean = enforced && !granted() && isLocal(host)

/** The Android permission's name; a string, so it builds against any compile SDK. */
const val ACCESS_LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/**
 * Whether [address] (4 or 16 bytes) is one Android always counts as local, without knowing the device's links:
 * the IPv4 ranges of AOSP's `IPV4_LOCAL_PREFIXES`, multicast and broadcast, and IPv6 link-local (fe80::/10),
 * unique-local (fc00::/7, Tailscale's IPv6 too) and multicast. An IPv6 global address is local only when it's on a
 * prefix the device is directly on, which [reachOnLink] checks.
 */
fun reachIsLocalAddress(address: ByteArray): Boolean = when (address.size) {
    4 -> {
        val a = address[0].toInt() and 0xFF
        val b = address[1].toInt() and 0xFF
        a == 10 ||
            a == 172 && b in 16..31 ||
            a == 192 && b == 168 ||
            a == 169 && b == 254 ||
            a == 100 && b in 64..127 ||
            a in 224..239 ||
            address.all { it == 0xFF.toByte() }
    }
    16 -> {
        val a = address[0].toInt() and 0xFF
        val b = address[1].toInt() and 0xFF
        // An IPv4-mapped address (::ffff:a.b.c.d) is the IPv4 one.
        if (address.take(10).all { it == 0.toByte() } && address[10] == 0xFF.toByte() && address[11] == 0xFF.toByte()) {
            reachIsLocalAddress(address.copyOfRange(12, 16))
        } else {
            a == 0xFE && (b and 0xC0) == 0x80 || (a and 0xFE) == 0xFC || a == 0xFF
        }
    }
    else -> false
}

/** Whether [address] lies on one of the prefixes the device is directly on ([links]): IPv6 on-link counts as local. */
fun reachOnLink(address: ByteArray, links: List<HomeSubnet.Link>): Boolean =
    links.any { it.prefixLength > 0 } && HomeSubnet.contains(links.filter { it.prefixLength > 0 }, address)

/** A multicast-DNS name (`printer.local`), which needs the permission to be looked up at all. */
fun reachIsMdnsName(host: String): Boolean = host.lowercase().trimEnd('.').endsWith(".local")
