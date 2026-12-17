package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayUrl

/**
 * Where a connection to [session] may go while [access] holds the local network back: [at] when it's allowed, the
 * public [session] address when only [at] (a home-network address) is held back, and null when [session] itself is:
 * the sign-in's ticket is minted there, so nothing would get through.
 */
suspend fun reachLocalNetworkTarget(access: LocalNetworkAccess, at: GatewayUrl, session: GatewayUrl): GatewayUrl? {
    if (!access.enforced || access.granted()) return at
    if (access.isLocal(session.host)) return null
    if (at != session && access.isLocal(at.host)) return session
    return at
}
