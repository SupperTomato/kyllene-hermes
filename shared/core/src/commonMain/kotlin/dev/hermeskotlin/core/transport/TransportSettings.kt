package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.gateway.accessHostKey
import kotlinx.serialization.Serializable

/**
 * How one gateway's traffic travels when it isn't straight to its address: through an SSH tunnel to a host that can
 * reach it, or through an end-to-end encrypted relay. Kept with the gateway's other reach settings
 * ([dev.hermeskotlin.core.reach.ReachGatewaySettings.transport]); nothing here is a secret (the SSH key and the
 * relay identity are kept apart, [SshIdentity] and [RelayIdentity]). How the user signs in is separate: a transport
 * only carries the bytes.
 */
@Serializable
enum class TransportKind { Direct, Ssh, Relay }

/** When a transport is used: for every connection, or only when the gateway's own address doesn't answer. */
@Serializable
enum class TransportUse { Always, WhenDirectFails }

/**
 * An SSH host that reaches the gateway. [target] is the gateway as that host sees it (`127.0.0.1:9119` for a gateway
 * that listens only on its own machine); null uses the gateway address's host and port. [hostKey] is the host key the
 * user trusted (`<type> <base64>`, as in known_hosts): any other key stops the connection.
 */
@Serializable
data class TransportSsh(
    val host: String,
    val port: Int = 22,
    val user: String,
    val target: String? = null,
    val hostKey: String? = null,
)

/**
 * A relay this phone is paired through: the relay's address, the gateway host's room on it and its public key (the
 * phone only talks to that key). [token] is the one-time pairing code until the host has accepted this phone.
 */
@Serializable
data class TransportRelay(
    val relay: String,
    val room: String,
    val hostKey: String,
    val name: String? = null,
    val token: String? = null,
)

/** One gateway's transport: [kind] in use and its settings ([ssh] is also the SSH terminal's, used or not). */
@Serializable
data class TransportChoice(
    val kind: TransportKind = TransportKind.Direct,
    val use: TransportUse = TransportUse.Always,
    val ssh: TransportSsh? = null,
    val relay: TransportRelay? = null,
) {
    /** True when connections to the gateway go some other way than straight to it. */
    val routed: Boolean
        get() = when (kind) {
            TransportKind.Direct -> false
            TransportKind.Ssh -> ssh?.hostKey != null
            // Only once paired: the pairing itself goes through the settings page's check, never a live connection.
            TransportKind.Relay -> relay != null && relay.token == null
        }
}

/** This device's tailnet node, Android only: all off until the user turns it on and signs in. */
@Serializable
data class Transports4Settings(
    /** Run Luna's own tailnet node, so tailnet hosts are reached without the tailnet app or a VPN. */
    val tailnetNode: Boolean = false,
    /** The node's name on the tailnet; blank names it after the phone. */
    val tailnetName: String = "",
)

/** Whether [host] is on a tailnet: a MagicDNS name (`*.ts.net`) or an address in 100.64.0.0/10 or fd7a:115c:a1e0::/48. */
fun transportIsTailnetHost(host: String): Boolean {
    val h = accessHostKey(host)
    if (h.endsWith(".ts.net")) return true
    if (h.startsWith("fd7a:115c:a1e0:")) return true
    val octets = h.split('.')
    if (octets.size != 4 || octets.any { it.toIntOrNull()?.let { n -> n in 0..255 } != true }) return false
    return octets[0] == "100" && octets[1].toInt() in 64..127
}

/** `host:port` parsed for an SSH [TransportSsh.target]; null when it isn't one. Brackets are allowed for IPv6. */
fun transportParseTarget(text: String): Pair<String, Int>? {
    val t = text.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() || it == '/' }) return null
    val (host, port) = if (t.startsWith("[")) {
        val end = t.indexOf(']')
        if (end < 0 || end + 1 >= t.length || t[end + 1] != ':') return null
        t.substring(1, end) to t.substring(end + 2)
    } else {
        val colon = t.lastIndexOf(':')
        if (colon <= 0 || t.indexOf(':') != colon) return null
        t.substring(0, colon) to t.substring(colon + 1)
    }
    val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    return host to p
}
