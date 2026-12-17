package dev.hermeskotlin.ui.reach

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.GatewayFailure.Unreachable
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReachHelpTest {

    private fun reconnecting(failure: GatewayFailure, attempt: Int = 3) = ConnectionState.Reconnecting(attempt, 0, "x", failure)

    @Test
    fun aHeldBackLocalNetworkAsksForItAtOnce() {
        val help = reachHelpFor(ConnectionState.Failed("x", GatewayFailure.LocalNetworkBlocked), tailnet = true, canWake = true, tailscaleAvailable = true)
        assertEquals(listOf(ReachHelpKind.AllowLocalNetwork), help)
    }

    @Test
    fun aChangedOrUntrustedCertificateLeadsToReviewingIt() {
        assertEquals(listOf(ReachHelpKind.CertificateChanged), reachHelpFor(reconnecting(GatewayFailure.CertificateChanged), false, false, false))
        assertEquals(
            listOf(ReachHelpKind.CertificateUntrusted),
            reachHelpFor(reconnecting(GatewayFailure.Tls(GatewayFailure.Tls.Kind.Untrusted)), false, false, false),
        )
    }

    @Test
    fun anOutageOffersTailscaleOnTheTailnetAndWakingWhereSetUp() {
        val timeout = Unreachable(Unreachable.Kind.ConnectTimeout)
        assertEquals(listOf(ReachHelpKind.Tailscale, ReachHelpKind.Wake), reachHelpFor(reconnecting(timeout), tailnet = true, canWake = true, tailscaleAvailable = true))
        assertEquals(listOf(ReachHelpKind.Wake), reachHelpFor(reconnecting(timeout), tailnet = true, canWake = true, tailscaleAvailable = false))
        assertEquals(emptyList(), reachHelpFor(reconnecting(timeout), tailnet = false, canWake = false, tailscaleAvailable = true))
        // One miss is a blip; no network at all is the phone's own problem.
        assertEquals(emptyList(), reachHelpFor(reconnecting(timeout, attempt = 1), tailnet = true, canWake = true, tailscaleAvailable = true))
        assertEquals(emptyList(), reachHelpFor(reconnecting(Unreachable(Unreachable.Kind.Offline)), tailnet = true, canWake = true, tailscaleAvailable = true))
        assertEquals(emptyList(), reachHelpFor(ConnectionState.Idle, tailnet = true, canWake = true, tailscaleAvailable = true))
    }

    @Test
    fun withoutAnEnforcingPlatformNothingIsAsked() = runTest {
        // No Koin here (as on the desktop and in previews): nothing is held back, so nothing is asked.
        assertFalse(ReachLocalNetworkPrompt.needed("192.168.1.5"))
        assertTrue(ReachLocalNetworkPrompt.ensure("192.168.1.5"))
        assertEquals(null, ReachLocalNetworkPrompt.asking.value)
    }
}
