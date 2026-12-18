package dev.hermeskotlin.ui.transport

import androidx.compose.runtime.CompositionLocalProvider
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.terminal.TerminalGateway
import dev.hermeskotlin.core.transport.TailnetNode
import dev.hermeskotlin.core.transport.TailnetPeer
import dev.hermeskotlin.core.transport.TailnetPhase
import dev.hermeskotlin.core.transport.TailnetPing
import dev.hermeskotlin.core.transport.TailnetStatus
import dev.hermeskotlin.core.transport.TransportCheck
import dev.hermeskotlin.core.transport.TransportChoice
import dev.hermeskotlin.core.transport.TransportGateStatus
import dev.hermeskotlin.core.transport.TransportKind
import dev.hermeskotlin.core.transport.TransportRelay
import dev.hermeskotlin.core.transport.TransportSsh
import dev.hermeskotlin.core.transport.Transports4Api
import dev.hermeskotlin.core.transport.Transports4Settings
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.test.Test
import kotlin.test.assertTrue

/** The ways-in pages drawn from invented data, in Night and Dawn, for review (build/magpie-snapshots/t4-*.png). */
class Transports4SnapshotTest {

    private class FakeNode(phase: TailnetPhase) : TailnetNode {
        override val available = true
        override val status: StateFlow<TailnetStatus> = MutableStateFlow(
            TailnetStatus(
                phase = phase,
                name = "luna-phone.tail0000.ts.net",
                ip = "100.101.102.103",
                tailnet = "fixture.example",
                peers = listOf(
                    TailnetPeer("hermes-box", "hermes-box.tail0000.ts.net", "100.100.1.2", "linux", online = true, direct = "192.0.2.10:41641"),
                    TailnetPeer("laptop", "laptop.tail0000.ts.net", "100.100.1.3", "macOS", online = true, relay = "fra"),
                    TailnetPeer("old-tablet", "old-tablet.tail0000.ts.net", "100.100.1.4", "android", online = false),
                ),
            ),
        )
        override suspend fun start(name: String) = Unit
        override suspend fun stop() = Unit
        override suspend fun signIn() = Unit
        override suspend fun signOut() = Unit
        override suspend fun ping(host: String) = TailnetPing(true, 12.0, "192.0.2.10:41641")
        override suspend fun forget() = Unit
        override suspend fun refresh() = Unit
        override suspend fun networkChanged() = Unit
        override suspend fun unstick() = Unit
    }

    private class FakeApi(node: TailnetNode = FakeNode(TailnetPhase.Running), key: String? = KEY) : Transports4Api {
        override val sshPublicKey: StateFlow<String?> = MutableStateFlow(key)
        override suspend fun loadSshKey() = sshPublicKey.value
        override suspend fun generateSshKey() = KEY
        override suspend fun importSshKey(text: String, passphrase: String?) = KEY
        override suspend fun forgetSshKey() = Unit
        override suspend fun lookAtSshHostKey(ssh: TransportSsh): String? = HOST_KEY
        override suspend fun checkSsh(ssh: TransportSsh) = TransportCheck.Ok
        override suspend fun checkSshTunnel(ssh: TransportSsh, target: Pair<String, Int>) = TransportCheck.Ok
        override fun sshFingerprint(keyLine: String) = "SHA256:q5b0Hc7Yv3tJx8m2kZp1Rw9sLd4FfGhAeNiOuTyVcXo"
        override fun sshTerminalGateway(ssh: () -> TransportSsh?) =
            TerminalGateway({ _, _ -> ApiResult.Success("x") }, { _, _, _ -> error("not in snapshots") })
        override fun parseRelayLink(link: String): TransportRelay? = null
        override fun relayFingerprint(hostKey: String) = "3fa2 91c0 7d4e b815"
        override suspend fun relayDeviceFingerprint() = "a0c4 55e1 0b9f 2d73"
        override suspend fun checkRelay(gateway: String, relay: TransportRelay) = TransportCheck.Ok
        override val status: StateFlow<Map<String, TransportGateStatus>> =
            MutableStateFlow(mapOf(GATEWAY to TransportGateStatus(TransportKind.Ssh, true, null, 0)))
        override val tailnet: TailnetNode = node
    }

    private fun gateway(name: String, dark: Boolean, choice: TransportChoice) = magpieSnapshot(name, 412, 1900, dark) {
        TransportGatewayView("Home gateway", GATEWAY, choice, FakeApi()) {}
    }

    @Test
    fun drawsTheWaysInPages() {
        val ssh = TransportChoice(
            TransportKind.Ssh,
            ssh = TransportSsh("ssh.fixture.example", 22, "hermes", "127.0.0.1:9119", HOST_KEY),
        )
        val relay = TransportChoice(
            TransportKind.Relay,
            relay = TransportRelay("wss://relay.fixture.example", "abcd1234", "AAAA", name = "Home PC"),
        )
        val files = buildList {
            for (dark in listOf(true, false)) {
                val mode = if (dark) "night" else "dawn"
                add(gateway("t4-gateway-ssh-$mode", dark, ssh))
                add(gateway("t4-gateway-relay-$mode", dark, relay))
                add(gateway("t4-gateway-direct-$mode", dark, TransportChoice()))
                val deps = Transports4Deps(FakeApi(), null, null, null)
                val app = AppSettings(transports4 = Transports4Settings(tailnetNode = true, tailnetName = "luna-phone"))
                add(
                    magpieSnapshot("t4-tailnet-$mode", 412, 1500, dark) {
                        CompositionLocalProvider(LocalAppSettings provides app) { TailnetNodePage(deps) }
                    },
                )
                add(
                    magpieSnapshot("t4-tailnet-cover-$mode", 340, 350, dark) {
                        CompositionLocalProvider(LocalAppSettings provides app) { TailnetNodePage(deps) }
                    },
                )
            }
        }
        files.forEach { assertTrue(it.length() > 0, it.name) }
    }

    private companion object {
        const val GATEWAY = "https://gw.fixture.example:9119"
        const val KEY = "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBFixtureFixtureFixture luna"
        const val HOST_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFixtureHostKeyFixtureHostKey"
    }
}
