package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayUrl

/**
 * The Tailscale app on this device, as far as another app can see and drive it: whether it's installed, whether a
 * VPN is up, and asking it to connect (Tailscale's own exported `com.tailscale.ipn.CONNECT_VPN`) or to open.
 * Nothing on the desktop, where Tailscale runs as a system service.
 */
interface ReachTailscale {
    /** Whether this platform can see or drive the Tailscale app at all. */
    val available: Boolean

    fun installed(): Boolean

    /** Whether a VPN is up. Only a hint (another VPN counts too): the gateway answering is the real test. */
    fun vpnUp(): Boolean

    /**
     * Asks Tailscale to connect. [fromTap]: the user asked, so its connect screen may open (which also wakes a stopped
     * app); otherwise only the broadcast goes. False when it couldn't be sent.
     */
    fun connect(fromTap: Boolean): Boolean

    /** Opens the Tailscale app; false when it isn't there. */
    fun open(): Boolean

    companion object {
        val None: ReachTailscale = object : ReachTailscale {
            override val available = false
            override fun installed() = false
            override fun vpnUp() = false
            override fun connect(fromTap: Boolean) = false
            override fun open() = false
        }
    }
}

internal expect fun reachPlatformTailscale(): ReachTailscale

/** Tailscale's Android package. */
const val TAILSCALE_PACKAGE = "com.tailscale.ipn"

/** Whether [url] is reached over Tailscale: a MagicDNS name (`*.ts.net`) or a tailnet address (100.64/10, fd7a:115c:a1e0::/48). */
fun reachIsTailnet(url: GatewayUrl): Boolean {
    val host = url.host.lowercase().trim('[', ']').trimEnd('.')
    if (host.endsWith(".ts.net")) return true
    if (host.startsWith("fd7a:115c:a1e0:")) return true
    val octets = host.split('.')
    return octets.size == 4 && octets[0] == "100" && (octets[1].toIntOrNull() ?: -1) in 64..127 && octets.all { it.toIntOrNull() != null }
}

/** The steps the Tailscale card walks through, from what the phone sees, first unmet first. */
enum class ReachTailscaleStep { Install, TurnOn, SameTailnet, Ready }

/**
 * Where the user stands with Tailscale for a gateway that doesn't answer: the app missing, the VPN off, or both fine,
 * which leaves the tailnet itself (signed in to another one, or the gateway's machine offline in it).
 */
fun reachTailscaleStep(installed: Boolean, vpnUp: Boolean, gatewayAnswers: Boolean): ReachTailscaleStep = when {
    gatewayAnswers -> ReachTailscaleStep.Ready
    !installed -> ReachTailscaleStep.Install
    !vpnUp -> ReachTailscaleStep.TurnOn
    else -> ReachTailscaleStep.SameTailnet
}
