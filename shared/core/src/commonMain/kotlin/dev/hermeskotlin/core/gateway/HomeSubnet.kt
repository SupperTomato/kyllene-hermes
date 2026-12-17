package dev.hermeskotlin.core.gateway

/**
 * Whether an IP address lies in one of the subnets a device is directly on, for the gateway's home address: a LAN IP
 * on another Wi-Fi (a café's 10.0.0.x while home is 192.168.1.x) is skipped instead of tried until it times out.
 */
object HomeSubnet {

    /** A subnet the device is on: its own address there and the prefix length. */
    class Link(val address: ByteArray, val prefixLength: Int)

    /** [host]'s bytes when it is an IPv4 literal (`192.168.1.5`); null for a name or anything else. */
    fun ipv4(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for ((i, part) in parts.withIndex()) {
            if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) return null
            val value = part.toInt()
            if (value > 255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    /** True when [ip] is inside any of [links] (same family, same leading prefix bits). */
    fun contains(links: List<Link>, ip: ByteArray): Boolean = links.any { link ->
        link.address.size == ip.size && samePrefix(link.address, ip, link.prefixLength.coerceIn(0, ip.size * 8))
    }

    private fun samePrefix(a: ByteArray, b: ByteArray, bits: Int): Boolean {
        val whole = bits / 8
        for (i in 0 until whole) if (a[i] != b[i]) return false
        val rest = bits % 8
        if (rest == 0) return true
        val mask = (0xFF shl (8 - rest)) and 0xFF
        return (a[whole].toInt() and mask) == (b[whole].toInt() and mask)
    }
}
