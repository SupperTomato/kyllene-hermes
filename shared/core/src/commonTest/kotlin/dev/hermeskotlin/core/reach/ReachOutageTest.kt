package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.GatewayFailure.Unreachable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReachOutageTest {

    private val timeout = Unreachable(Unreachable.Kind.ConnectTimeout)

    @Test
    fun tailnetAddressesAreToldApart() {
        assertTrue(reachIsTailnet(GatewayUrl.parse("https://hermes.tail1234.ts.net")))
        assertTrue(reachIsTailnet(GatewayUrl.parse("http://100.101.1.2:9119")))
        assertTrue(reachIsTailnet(GatewayUrl.parse("http://[fd7a:115c:a1e0::1]:9119")))
        assertFalse(reachIsTailnet(GatewayUrl.parse("http://192.168.1.5:9119")))
        assertFalse(reachIsTailnet(GatewayUrl.parse("http://100.200.1.2:9119")))
    }

    @Test
    fun theTailscaleCardStartsAtTheFirstUnmetStep() {
        assertEquals(ReachTailscaleStep.Install, reachTailscaleStep(installed = false, vpnUp = false, gatewayAnswers = false))
        assertEquals(ReachTailscaleStep.TurnOn, reachTailscaleStep(installed = true, vpnUp = false, gatewayAnswers = false))
        assertEquals(ReachTailscaleStep.SameTailnet, reachTailscaleStep(installed = true, vpnUp = true, gatewayAnswers = false))
        assertEquals(ReachTailscaleStep.Ready, reachTailscaleStep(installed = true, vpnUp = true, gatewayAnswers = true))
    }

    private fun nudges(
        failure: GatewayFailure = timeout,
        attempt: Int = 2,
        tailnet: Boolean = true,
        autoConnect: Boolean = true,
        installed: Boolean = true,
        vpnUp: Boolean = false,
        autoWake: Boolean = false,
        canWake: Boolean = false,
        done: Set<ReachNudge> = emptySet(),
    ) = reachOutageNudges(failure, attempt, tailnet, autoConnect, installed, vpnUp, autoWake, canWake, done)

    @Test
    fun tailscaleIsAskedToConnectOnlyWhenSwitchedOnAndUseful() {
        assertEquals(setOf(ReachNudge.ConnectTailscale), nudges())
        assertEquals(emptySet(), nudges(autoConnect = false))
        assertEquals(emptySet(), nudges(vpnUp = true))
        assertEquals(emptySet(), nudges(installed = false))
        assertEquals(emptySet(), nudges(tailnet = false))
        // One miss is a blip; no network at all is the phone's, not the tunnel's.
        assertEquals(emptySet(), nudges(attempt = 1))
        assertEquals(emptySet(), nudges(failure = Unreachable(Unreachable.Kind.Offline)))
        assertEquals(emptySet(), nudges(failure = GatewayFailure.SessionExpired))
        // Once per outage.
        assertEquals(emptySet(), nudges(done = setOf(ReachNudge.ConnectTailscale)))
    }

    @Test
    fun theComputerIsWokenOnlyWithAutomaticWakeOn() {
        assertEquals(emptySet(), nudges(tailnet = false, canWake = true))
        assertEquals(setOf(ReachNudge.Wake), nudges(tailnet = false, autoWake = true, canWake = true))
        assertEquals(emptySet(), nudges(tailnet = false, autoWake = true, canWake = false))
        assertEquals(emptySet(), nudges(tailnet = false, autoWake = true, canWake = true, done = setOf(ReachNudge.Wake)))
        assertEquals(setOf(ReachNudge.Wake), nudges(tailnet = false, autoWake = true, canWake = true, failure = GatewayFailure.NoResponse))
    }
}
