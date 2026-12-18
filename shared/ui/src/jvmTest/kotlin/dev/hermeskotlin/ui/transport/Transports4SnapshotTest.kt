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
import kotlin.test.assertNotEquals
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
        override fun sshFingerprint(keyLine: String) = fakeSha256(keyLine)
        override fun sshTerminalGateway(ssh: () -> TransportSsh?) =
            TerminalGateway({ _, _ -> ApiResult.Success("x") }, { _, _, _ -> error("not in snapshots") })
        override fun parseRelayLink(link: String): TransportRelay? = null
        override fun relayFingerprint(hostKey: String) = fakeHex("host $hostKey")
        override suspend fun relayDeviceFingerprint() = fakeHex("this phone")
        override suspend fun checkRelay(gateway: String, relay: TransportRelay) = TransportCheck.Ok
        override val status: StateFlow<Map<String, TransportGateStatus>> =
            MutableStateFlow(mapOf(GATEWAY to TransportGateStatus(TransportKind.Ssh, true, null, 0)))
        override val tailnet: TailnetNode = node
    }

    private fun gateway(name: String, w: Int, h: Int, dark: Boolean, choice: TransportChoice, check: T4HostCheck? = null) = magpieSnapshot(name, w, h, dark) {
        TransportGatewayView("Home gateway", GATEWAY, choice, FakeApi(), update = {}, lastCheck = check)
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
        val checked = T4HostCheck(CHECKED_AT, HOST_KEY, T4HostOutcome.Trusted)
        val changed = T4HostCheck(CHECKED_AT, OTHER_HOST_KEY, T4HostOutcome.Changed)
        val files = buildList {
            for (dark in listOf(true, false)) {
                val mode = if (dark) "night" else "dawn"
                for ((size, w, h) in listOf(Triple("", 412, 1900), Triple("-cover", 340, 350))) {
                    add(gateway("t4-gateway-ssh$size-$mode", w, h, dark, ssh, checked))
                    add(gateway("t4-gateway-relay$size-$mode", w, h, dark, relay))
                    add(gateway("t4-gateway-direct$size-$mode", w, h, dark, TransportChoice()))
                    val deps = Transports4Deps(FakeApi(), null, null, null)
                    val app = AppSettings(transports4 = Transports4Settings(tailnetNode = true, tailnetName = "luna-phone"))
                    add(
                        magpieSnapshot("t4-tailnet$size-$mode", w, if (size.isEmpty()) 1500 else h, dark) {
                            CompositionLocalProvider(LocalAppSettings provides app) { TailnetNodePage(deps) }
                        },
                    )
                }
                add(gateway("t4-gateway-ssh-changed-$mode", 412, 1900, dark, ssh, changed))
            }
        }
        files.forEach { assertTrue(it.length() > 0, it.name) }
    }

    @Test
    fun theFixturesFingerprintsDiffer() {
        val api = FakeApi()
        assertNotEquals(api.sshFingerprint(KEY), api.sshFingerprint(HOST_KEY))
        assertNotEquals(api.sshFingerprint(HOST_KEY), api.sshFingerprint(OTHER_HOST_KEY))
        assertNotEquals(api.relayFingerprint("AAAA"), kotlinx.coroutines.runBlocking { api.relayDeviceFingerprint() })
    }

    private companion object {
        const val CHECKED_AT = 1_797_000_000_000L
        const val OTHER_HOST_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIAnotherHostKeyAnotherHostKeyAnotherHo"

        /** A fingerprint in OpenSSH's form, different for each key line. */
        fun fakeSha256(text: String): String =
            "SHA256:" + java.util.Base64.getEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

        /** A relay fingerprint (four groups of four hex digits), different for each text. */
        fun fakeHex(text: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }.chunked(4).joinToString(" ")
        const val GATEWAY = "https://gw.fixture.example:9119"
        const val KEY = "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBFixtureFixtureFixture luna"
        const val HOST_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFixtureHostKeyFixtureHostKey"
    }
}
