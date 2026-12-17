package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.CheckNote
import dev.hermeskotlin.core.gateway.GatewayProbe
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.HomeSubnet
import dev.hermeskotlin.core.gateway.LanGatewaySearch
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.StageResult
import dev.hermeskotlin.core.gateway.toStageResult
import dev.hermeskotlin.core.network.GatewayFailure
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.FakeTransport
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A device that enforces Android 17's rule, with the permission [granted] or not, and [local] hosts. */
private class FakeAccess(var granted: Boolean, private val local: Set<String>, override val enforced: Boolean = true) : LocalNetworkAccess {
    var lookups = 0
    override fun granted() = !enforced || granted
    override suspend fun isLocal(host: String): Boolean {
        lookups++
        return host in local
    }
}

private fun ip(text: String): ByteArray = HomeSubnet.ipv4(text)!!

private fun v6(vararg groups: Int): ByteArray = ByteArray(16).also { bytes ->
    groups.forEachIndexed { i, g ->
        bytes[i * 2] = (g shr 8).toByte()
        bytes[i * 2 + 1] = g.toByte()
    }
}

class ReachLocalNetworkTest {

    @Test
    fun androidsLocalRangesAreLocalAndTheInternetIsNot() {
        // AOSP IPV4_LOCAL_PREFIXES, multicast and broadcast.
        for (local in listOf("10.1.2.3", "172.16.0.1", "172.31.255.254", "192.168.1.10", "169.254.3.4", "100.64.0.1", "100.101.102.103", "100.127.255.255", "224.0.0.251", "255.255.255.255")) {
            assertTrue(reachIsLocalAddress(ip(local)), local)
        }
        for (public in listOf("8.8.8.8", "172.32.0.1", "100.63.255.255", "100.128.0.1", "192.169.0.1", "1.1.1.1")) {
            assertFalse(reachIsLocalAddress(ip(public)), public)
        }
    }

    @Test
    fun ipv6LinkLocalUniqueLocalAndMulticastAreLocal() {
        assertTrue(reachIsLocalAddress(v6(0xfe80, 0, 0, 0, 1)))
        // Tailscale's IPv6 range is unique-local.
        assertTrue(reachIsLocalAddress(v6(0xfd7a, 0x115c, 0xa1e0, 0, 0, 0, 0, 1)))
        assertTrue(reachIsLocalAddress(v6(0xff02, 0, 0, 0, 0, 0, 0, 0xfb)))
        assertFalse(reachIsLocalAddress(v6(0x2001, 0x4860, 0, 0, 0, 0, 0, 0x8888)))
        // An IPv4-mapped address is the IPv4 one.
        assertTrue(reachIsLocalAddress(v6(0, 0, 0, 0, 0, 0xffff, 0xc0a8, 0x0101)))
    }

    @Test
    fun anOnLinkGlobalIpv6PrefixIsLocal() {
        val links = listOf(HomeSubnet.Link(v6(0x2001, 0xdb8, 1, 2, 0, 0, 0, 5), 64))
        assertTrue(reachOnLink(v6(0x2001, 0xdb8, 1, 2, 0, 0, 0, 0x99), links))
        assertFalse(reachOnLink(v6(0x2001, 0xdb8, 9, 9, 0, 0, 0, 1), links))
    }

    @Test
    fun mdnsNamesNeedThePermission() {
        assertTrue(reachIsMdnsName("hermes.local"))
        assertTrue(reachIsMdnsName("Hermes.LOCAL."))
        assertFalse(reachIsMdnsName("hermes.example.ts.net"))
    }

    @Test
    fun nothingIsHeldBackWhereItIsNotEnforcedOrAlreadyGranted() = runTest {
        val notEnforced = FakeAccess(granted = false, local = setOf("192.168.1.5"), enforced = false)
        assertFalse(notEnforced.blocks("192.168.1.5"))
        // Not even looked up: below Android 17 / targetSdk 37 nothing changes.
        assertEquals(0, notEnforced.lookups)
        assertFalse(FakeAccess(granted = true, local = setOf("192.168.1.5")).blocks("192.168.1.5"))
        assertTrue(FakeAccess(granted = false, local = setOf("192.168.1.5")).blocks("192.168.1.5"))
        assertFalse(FakeAccess(granted = false, local = setOf("192.168.1.5")).blocks("hermes.example.com"))
    }

    @Test
    fun aHeldBackHomeAddressFallsBackToThePublicOne() = runTest {
        val home = GatewayUrl.parse("http://192.168.1.5:9119")
        val public = GatewayUrl.parse("https://hermes.example.com")
        val access = FakeAccess(granted = false, local = setOf("192.168.1.5"))
        assertEquals(public, reachLocalNetworkTarget(access, home, public))
        access.granted = true
        assertEquals(home, reachLocalNetworkTarget(access, home, public))
    }

    @Test
    fun aHeldBackGatewayCantBeReachedAtAll() = runTest {
        val tailnet = GatewayUrl.parse("http://100.64.0.7:9119")
        assertNull(reachLocalNetworkTarget(FakeAccess(granted = false, local = setOf("100.64.0.7")), tailnet, tailnet))
    }

    @Test
    fun theProbeSaysSoAtOnceWithoutSendingAnything() = runTest {
        var requests = 0
        val engine = MockEngine { requests++; respond("{}") }
        val probe = GatewayProbe(createHttpClient(engine), FakeAccess(granted = false, local = setOf("192.168.1.5")))
        val result = probe.probe(GatewayUrl.parse("http://192.168.1.5:9119"))
        assertIs<ProbeResult.LocalNetworkBlocked>(result)
        assertEquals(0, requests)
        val stage = assertIs<StageResult.Failed>(result.toStageResult())
        assertEquals(CheckNote.Kind.LocalNetworkBlocked, stage.problem.kind)
        assertEquals(CheckNote.Kind.FixAllowLocalNetwork, stage.fix.kind)
    }

    @Test
    fun theNetworkSearchAsksNothingWithoutThePermission() = runTest {
        var requests = 0
        val engine = MockEngine { requests++; respond("{}") }
        val links = { listOf(HomeSubnet.Link(ip("192.168.1.20"), 24)) }
        val search = LanGatewaySearch(createHttpClient(engine), links, FakeAccess(granted = false, local = emptySet()))
        assertTrue(search.blocked)
        assertEquals(emptyList(), search.search(timeoutMillis = 1_000))
        assertEquals(0, requests)
    }

    @Test
    fun theLiveConnectionFailsAtOnceWithTheReason() = runTest {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        var mints = 0
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { mints++; respond("""{"ticket":"T","ttl_seconds":30}""", headers = json) }
        val access = FakeAccess(granted = false, local = setOf("192.168.1.5"))
        val connection = GatewayConnection(
            AuthApi(createHttpClient(engine, cookies), cookies),
            { _, _ -> FakeTransport() },
            backgroundScope,
            localNetwork = access,
        )
        connection.start(GatewayUrl.parse("http://192.168.1.5:9119"))
        val failed = connection.state.first { it is ConnectionState.Failed } as ConnectionState.Failed
        assertEquals(GatewayFailure.LocalNetworkBlocked, failed.failure)
        assertEquals(0, mints)

        // Allowed, a retry goes through.
        access.granted = true
        val transport = FakeTransport()
        val again = GatewayConnection(
            AuthApi(createHttpClient(engine, cookies), cookies),
            { _, _ -> transport },
            backgroundScope,
            localNetwork = access,
        )
        again.start(GatewayUrl.parse("http://192.168.1.5:9119"))
        transport.push(FakeTransport.READY)
        again.state.first { it is ConnectionState.Connected }
        again.stop()
    }
}
