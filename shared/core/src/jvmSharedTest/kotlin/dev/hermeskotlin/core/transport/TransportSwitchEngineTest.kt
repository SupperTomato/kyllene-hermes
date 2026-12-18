package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.reach.reachExtras
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import javax.net.SocketFactory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * The gateway engine sends a gateway to the routed client only when its way in is set up; every other gateway's
 * client is the one built as before, with OkHttp's own socket factory and DNS.
 */
class TransportSwitchEngineTest {

    @AfterTest
    fun reset() {
        TransportRuntime.tailnet = null
        TransportRuntime.gates = null
    }

    private val ssh = TransportChoice(TransportKind.Ssh, ssh = TransportSsh("ssh.fixture.example", user = "me", hostKey = "ssh-ed25519 AAAA"))

    @Test
    fun theGatewaysOwnClientKeepsOkHttpsSocketFactoryAndDns() {
        // What every gateway engine adds to its client (reach/ReachTrust.kt): nothing of the router.
        val client = OkHttpClient.Builder().reachExtras().build()
        assertSame(SocketFactory.getDefault(), client.socketFactory)
        assertSame(Dns.SYSTEM, client.dns)
        // Only the routed copy asks the router.
        val routed = client.newBuilder().transportRouting().build()
        assertIs<TransportSocketFactory>(routed.socketFactory)
        assertIs<TransportDns>(routed.dns)
    }

    private fun engines(): Triple<MockEngine, () -> MockEngine, MutableList<MockEngine>> {
        val direct = MockEngine { respond("direct") }
        val built = mutableListOf<MockEngine>()
        return Triple(direct, { MockEngine { respond("routed") }.also { built += it } }, built)
    }

    @Test
    fun aGatewayWithNoWayInGoesToTheDirectClient() = runBlocking {
        val store = ReachStore(InMemoryKeyValueStore())
        store.update("http://other.fixture.example:9119") { it.copy(transport = ssh) }
        val (direct, routed, built) = engines()
        val switch = TransportSwitchEngine(direct, routed)
        assertSame(direct, switch.engineFor("gw.fixture.example", 9119))
        assertSame(direct, switch.engineFor("100.100.1.2", 9119), "a tailnet host while no node runs")
        HttpClient(switch).use { client ->
            assertEquals("direct", client.get("http://gw.fixture.example:9119/api/status").bodyAsText())
        }
        assertEquals(0, built.size, "the routed client isn't even made")
    }

    @Test
    fun aGatewayWithAWayInGoesToTheRoutedClientOnlyOnceReady() = runBlocking {
        val store = ReachStore(InMemoryKeyValueStore())
        val gateway = "http://gw.fixture.example:9119"
        val (direct, routed, built) = engines()
        val switch = TransportSwitchEngine(direct, routed)
        // Chosen, but the host key isn't trusted yet: still direct.
        store.update(gateway) { it.copy(transport = ssh.copy(ssh = ssh.ssh!!.copy(hostKey = null))) }
        assertSame(direct, switch.engineFor("gw.fixture.example", 9119))
        store.update(gateway) { it.copy(transport = ssh) }
        HttpClient(switch).use { client ->
            assertEquals("routed", client.get("$gateway/api/status").bodyAsText())
            assertEquals("direct", client.get("http://other.fixture.example:9119/").bodyAsText())
        }
        assertEquals(1, built.size)
        assertSame(built.single(), switch.engineFor("gw.fixture.example", 9119))
        // Back to direct: the routed client is closed, and the gateway is direct again.
        store.update(gateway) { it.copy(transport = TransportChoice()) }
        assertSame(direct, switch.engineFor("gw.fixture.example", 9119))
    }

    @Test
    fun aChangedWayInOrTheNodeStartingRebuildsTheRoutedClient() = runBlocking {
        val store = ReachStore(InMemoryKeyValueStore())
        val gateway = "http://gw.fixture.example:9119"
        store.update(gateway) { it.copy(transport = ssh) }
        val (direct, routed, built) = engines()
        val switch = TransportSwitchEngine(direct, routed)
        val first = switch.engineFor("gw.fixture.example", 9119)
        store.update(gateway) { it.copy(transport = ssh.copy(use = TransportUse.WhenDirectFails)) }
        val second = switch.engineFor("gw.fixture.example", 9119)
        assertEquals(2, built.size)
        assert(first !== second)

        // The tailnet node: a tailnet host is routed only while it runs.
        val door = object : TransportDoor {
            override fun enter(socket: TransportSocket, host: String, port: Int, timeoutMs: Int) = Unit
        }
        var running = false
        TransportRuntime.tailnet = TransportTailnetDoor { door.takeIf { running } }
        assertSame(direct, switch.engineFor("hermes.tail0000.ts.net", 443))
        running = true
        TransportRuntime.changed()
        val onTailnet = switch.engineFor("hermes.tail0000.ts.net", 443)
        assertSame(built.last(), onTailnet)
        assertEquals(3, built.size, "turning the node on made the routed client again")
        assertSame(direct, switch.engineFor("192.0.2.10", 9119), "everything else stays direct")
    }
}
