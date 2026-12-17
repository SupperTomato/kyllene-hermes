package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.gateway.CheckNote
import dev.hermeskotlin.core.gateway.CheckStage
import dev.hermeskotlin.core.gateway.ConnectionReport
import dev.hermeskotlin.core.gateway.GatewayStatus
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.StageResult
import dev.hermeskotlin.core.push.PushPluginReply
import dev.hermeskotlin.core.rpc.FakeTransport
import dev.hermeskotlin.core.rpc.JsonRpcClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReachPagesLogicTest {

    private fun of(list: List<ReachCapability>, feature: ReachFeature) = list.single { it.feature == feature }

    @Test
    fun capabilitiesComeFromTheGatewaysOwnAnswers() {
        val ready = buildJsonObject {
            put("heartbeat", true)
            put("change_events", true)
        }
        val status = GatewayStatus(version = "0.30.0", gatewayRunning = true, authRequired = true, authProviders = listOf("basic"))
        val list = reachCapabilities(status, ready, plugins = listOf("magpie-stats"), push = PushPluginReply(ok = true, version = "0.3.5"), pushChecked = true)
        assertEquals(ReachCapabilityState.Available, of(list, ReachFeature.LiveChat).state)
        assertEquals(ReachCapabilityState.Available, of(list, ReachFeature.Keepalive).state)
        assertEquals(ReachReason.NotOffered, of(list, ReachFeature.SharedStop).reason)
        assertEquals(ReachCapabilityState.Available, of(list, ReachFeature.PasswordSignIn).state)
        assertEquals(ReachReason.NotSignInMethod, of(list, ReachFeature.BrowserSignIn).reason)
        assertEquals(ReachCapabilityState.Available, of(list, ReachFeature.PhoneTools).state)
        // 0.3.5 is older than the Inbox's 0.4.0.
        assertEquals(ReachReason.PluginTooOld, of(list, ReachFeature.Inbox).reason)
        assertEquals(ReachCapabilityState.Available, of(list, ReachFeature.Magpie).state)
        assertEquals(ReachReason.PluginMissing, of(list, ReachFeature.Suggestions).reason)
    }

    @Test
    fun anOldHermesAndAMissingConnectionSaySo() {
        val list = reachCapabilities(GatewayStatus(version = "0.10.0"), ready = null, plugins = null, push = null, pushChecked = false)
        assertEquals(ReachReason.OlderThanTested, of(list, ReachFeature.HermesVersion).reason)
        assertEquals(ReachCapabilityState.Unavailable, of(list, ReachFeature.LiveChat).state)
        assertEquals(ReachCapabilityState.Unknown, of(list, ReachFeature.Keepalive).state)
        assertEquals(ReachReason.AgentStopped, of(list, ReachFeature.AgentRunning).reason)
        assertEquals(ReachCapabilityState.Unknown, of(list, ReachFeature.Magpie).state)
        // An open dashboard has no sign-in methods to list.
        assertFalse(list.any { it.feature == ReachFeature.PasswordSignIn })
    }

    @Test
    fun theDoctorChecksWhatMattersHereAndItsReportNamesNoAddress() {
        val client = JsonRpcClient(FakeTransport())
        val gateway = GatewayUrl.parse("https://hermes.tail1234.ts.net")
        val rows = reachDoctor(
            ReachDoctorInputs(
                connection = ConnectionState.Connected(client, buildJsonObject {}, gateway),
                roundTripMillis = 42,
                localNetworkAllowed = false,
                tailnet = true,
                tailscaleInstalled = true,
                vpnUp = true,
                notificationsAllowed = true,
                batteryUnrestricted = false,
            ),
        )
        assertEquals(ReachDoctorMark.Ok, rows.single { it.check == ReachDoctorCheck.Gateway }.mark)
        assertEquals("42 ms", rows.single { it.check == ReachDoctorCheck.Gateway }.detail)
        assertEquals(ReachDoctorMark.Problem, rows.single { it.check == ReachDoctorCheck.LocalNetwork }.mark)
        assertEquals(ReachDoctorMark.Problem, rows.single { it.check == ReachDoctorCheck.Battery }.mark)
        assertFalse(rows.any { it.check == ReachDoctorCheck.Microphone })
        val report = reachDoctorReport(rows, "1.2.3", "android")
        assertTrue("Gateway: OK (42 ms)" in report)
        assertFalse("ts.net" in report)
        assertFalse("hermes" in report.lowercase())
    }

    @Test
    fun anExpiredSignInIsTheSignInRow() {
        val rows = reachDoctor(ReachDoctorInputs(connection = ConnectionState.SessionExpired))
        assertEquals(ReachDoctorMark.Problem, rows.single { it.check == ReachDoctorCheck.SignIn }.mark)
        assertEquals(ReachDoctorMark.Problem, rows.single { it.check == ReachDoctorCheck.Gateway }.mark)
    }

    @Test
    fun batteryAdviceNamesTheMakersOwnRules() {
        assertEquals(ReachBatteryAdvice.Samsung, reachBatteryAdvice("samsung", "samsung"))
        assertEquals(ReachBatteryAdvice.Xiaomi, reachBatteryAdvice("Xiaomi", "POCO"))
        assertEquals(ReachBatteryAdvice.Plain, reachBatteryAdvice("Google", "google"))
    }

    private fun report(stage: CheckStage, problem: CheckNote.Kind): ConnectionReport =
        ConnectionReport(mapOf(stage to StageResult.Failed(CheckNote(problem), CheckNote(CheckNote.Kind.FixReachable))))

    @Test
    fun theRepairWizardOpensAtTheFailingStep() {
        assertEquals(ReachRepairStep.Network, reachRepairStep(report(CheckStage.Server, CheckNote.Kind.Unreachable)))
        assertEquals(ReachRepairStep.Network, reachRepairStep(report(CheckStage.Server, CheckNote.Kind.LocalNetworkBlocked)))
        assertEquals(ReachRepairStep.Certificate, reachRepairStep(report(CheckStage.Server, CheckNote.Kind.CertChanged)))
        assertEquals(ReachRepairStep.Access, reachRepairStep(report(CheckStage.Server, CheckNote.Kind.AccessBlocked)))
        assertEquals(ReachRepairStep.Address, reachRepairStep(report(CheckStage.Server, CheckNote.Kind.NotHermes)))
        assertEquals(ReachRepairStep.SignIn, reachRepairStep(report(CheckStage.SignIn, CheckNote.Kind.SignInExpired)))
        assertEquals(ReachRepairStep.SignIn, reachRepairStep(report(CheckStage.Live, CheckNote.Kind.TicketExpired)))
        assertEquals(ReachRepairStep.Done, reachRepairStep(ConnectionReport(mapOf(CheckStage.Server to StageResult.Passed(CheckNote(CheckNote.Kind.ServerAnswers))))))
    }

    @Test
    fun aNewHomeAddressIsSavedOnlyWhenItWorksAndPutBackOtherwise() = runTest {
        val client = JsonRpcClient(FakeTransport())
        val gateway = GatewayUrl.parse("https://hermes.example.com")
        val state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
        var saved: String? = "http://192.168.1.5:9119"
        var reconnects = 0
        var comesUp = true
        val reachable: suspend (GatewayUrl) -> ProbeResult = { ProbeResult.Reachable(it, GatewayStatus(version = "0.30.0")) }
        fun repair(probe: suspend (GatewayUrl) -> ProbeResult) = ReachHomeAddressRepair(
            probe = probe,
            setLocalUrl = { saved = it },
            reconnect = {
                reconnects++
                state.value = ConnectionState.Connecting(1)
                if (comesUp) launch { state.value = ConnectionState.Connected(client, buildJsonObject {}, gateway) }
            },
            state = state,
            timeoutMillis = 1_000,
        )

        assertEquals(ReachRepairOutcome.Saved, repair(reachable).apply(saved, "http://192.168.1.9:9119"))
        assertEquals("http://192.168.1.9:9119", saved)

        comesUp = false
        assertEquals(ReachRepairOutcome.RolledBack, repair(reachable).apply(saved, "http://192.168.1.10:9119"))
        assertEquals("http://192.168.1.9:9119", saved)
        assertEquals(3, reconnects)

        val silent: suspend (GatewayUrl) -> ProbeResult = { ProbeResult.Unreachable(it, "timed out") }
        assertEquals(ReachRepairOutcome.NotAnswering, repair(silent).apply(saved, "http://192.168.1.11:9119"))
        assertEquals("http://192.168.1.9:9119", saved)
        assertEquals(3, reconnects)
    }
}
