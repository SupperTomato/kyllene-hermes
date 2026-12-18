package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.reach.ReachGatewaySettings
import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How the gateway client's sockets find their way: direct as before, or through a gateway's transport. */
class TransportRoutingTest {

    @AfterTest
    fun reset() {
        TransportRuntime.gates = null
        TransportRuntime.tailnet = null
        TransportDirectProbe.forget()
    }

    @Test
    fun tailnetHostsAreOnlyTailnetAddressesAndNames() {
        assertTrue(transportIsTailnetHost("hermes.tail1234.ts.net"))
        assertTrue(transportIsTailnetHost("HERMES.tail1234.ts.net."))
        assertTrue(transportIsTailnetHost("100.64.0.1"))
        assertTrue(transportIsTailnetHost("100.127.255.254"))
        assertTrue(transportIsTailnetHost("[fd7a:115c:a1e0::1]"))
        assertFalse(transportIsTailnetHost("100.63.0.1"))
        assertFalse(transportIsTailnetHost("100.128.0.1"))
        assertFalse(transportIsTailnetHost("192.168.1.10"))
        assertFalse(transportIsTailnetHost("ts.net.fixture.example"))
        assertFalse(transportIsTailnetHost("100.64.0.999"))
    }

    @Test
    fun parsesSshTargets() {
        assertEquals("127.0.0.1" to 9119, transportParseTarget("127.0.0.1:9119"))
        assertEquals("::1" to 9119, transportParseTarget("[::1]:9119"))
        assertEquals("gw.fixture.example" to 443, transportParseTarget(" gw.fixture.example:443 "))
        assertNull(transportParseTarget("127.0.0.1"))
        assertNull(transportParseTarget("127.0.0.1:0"))
        assertNull(transportParseTarget("::1:9119"))
        assertNull(transportParseTarget("host/path:80"))
    }

    @Test
    fun onlyARoutedGatewayAtItsOwnAddressMatches() {
        val ssh = TransportChoice(TransportKind.Ssh, ssh = TransportSsh("ssh.fixture.example", user = "me", hostKey = "ssh-ed25519 AAAA"))
        val all = mapOf(
            "https://gw.fixture.example:9443" to ReachGatewaySettings(transport = ssh),
            "http://other.fixture.example:9119" to ReachGatewaySettings(),
            // Chosen but not yet trusted: not routed.
            "http://pending.fixture.example:9119" to ReachGatewaySettings(transport = ssh.copy(ssh = ssh.ssh!!.copy(hostKey = null))),
        )
        assertEquals("https://gw.fixture.example:9443", transportGatewayFor(all, "GW.fixture.example", 9443)?.first)
        assertEquals("https://gw.fixture.example:9443", transportGatewayFor(all, "gw.fixture.example", null)?.first)
        assertNull(transportGatewayFor(all, "gw.fixture.example", 443))
        assertNull(transportGatewayFor(all, "other.fixture.example", 9119))
        assertNull(transportGatewayFor(all, "pending.fixture.example", 9119))
    }

    @Test
    fun aRelayIsRoutedOnlyOncePaired() {
        val relay = TransportRelay("wss://relay.fixture.example", "abcd1234", "key", token = "code1234")
        assertFalse(TransportChoice(TransportKind.Relay, relay = relay).routed)
        assertTrue(TransportChoice(TransportKind.Relay, relay = relay.copy(token = null)).routed)
        assertFalse(TransportChoice(TransportKind.Direct, relay = relay.copy(token = null)).routed)
    }

    /** A plain HTTP server that answers every request with [body]. */
    private class Http(val body: String) : AutoCloseable {
        val server = ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())
        val hits = AtomicInteger()
        init {
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        s.use {
                            val reader = it.getInputStream().bufferedReader()
                            while (reader.readLine()?.isNotEmpty() == true) Unit
                            hits.incrementAndGet()
                            val bytes = body.toByteArray()
                            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
                        }
                    }
                }
            }
        }
        val port get() = server.localPort
        override fun close() = server.close()
    }

    /** A door that carries every connection to [to] on this machine, as a tunnel would. */
    private fun loopbackDoor(to: Int, entered: AtomicInteger) = TransportLoopback("test", open = { _, _ ->
        entered.incrementAndGet()
        val socket = Socket().apply { connect(InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), to)) }
        object : TransportStream {
            override val input: InputStream = socket.getInputStream()
            override val output: OutputStream = socket.getOutputStream()
            override fun closeOutput() = socket.shutdownOutput()
            override fun close() = socket.close()
        }
    })

    private fun client() = OkHttpClient.Builder()
        .socketFactory(TransportSocketFactory())
        .dns(TransportDns())
        .build()

    @Test
    fun aGatewayWithATransportIsReachedThroughIt() = runBlocking {
        Http("through the tunnel").use { far ->
            val store = ReachStore(InMemoryKeyValueStore())
            val gateway = "http://gw.fixture.example:9119"
            val choice = TransportChoice(TransportKind.Ssh, ssh = TransportSsh("ssh.fixture.example", user = "me", hostKey = "ssh-ed25519 AAAA"))
            store.update(gateway) { it.copy(transport = choice) }
            val entered = AtomicInteger()
            loopbackDoor(far.port, entered).use { door ->
                TransportRuntime.gates = TransportGateLookup { g, c -> door.takeIf { g == gateway && c == choice } }
                // The name doesn't even resolve here: the tunnel's far end reaches it.
                val body = client().newCall(Request.Builder().url("$gateway/api/status").build()).execute().use { it.body.string() }
                assertEquals("through the tunnel", body)
                assertEquals(1, entered.get())
            }
        }
    }

    @Test
    fun aRoutedSocketReportsTheGatewaysPortForItsCertificateCheck() = runBlocking {
        Http("x").use { far ->
            val store = ReachStore(InMemoryKeyValueStore())
            val gateway = "https://gw.fixture.example:9443"
            val choice = TransportChoice(TransportKind.Ssh, ssh = TransportSsh("ssh.fixture.example", user = "me", hostKey = "ssh-ed25519 AAAA"))
            store.update(gateway) { it.copy(transport = choice) }
            loopbackDoor(far.port, AtomicInteger()).use { door ->
                TransportRuntime.gates = TransportGateLookup { _, _ -> door }
                TransportSocket().use { socket ->
                    socket.connect(InetSocketAddress.createUnresolved("gw.fixture.example", 9443), 5_000)
                    assertEquals(9443, socket.port)
                    assertEquals("gw.fixture.example", (socket.remoteSocketAddress as InetSocketAddress).hostString)
                }
            }
        }
    }

    @Test
    fun otherHostsStayDirect() = runBlocking {
        Http("direct").use { near ->
            val store = ReachStore(InMemoryKeyValueStore())
            store.update("http://gw.fixture.example:9119") {
                it.copy(transport = TransportChoice(TransportKind.Ssh, ssh = TransportSsh("ssh.fixture.example", user = "me", hostKey = "ssh-ed25519 AAAA")))
            }
            val entered = AtomicInteger()
            loopbackDoor(near.port, entered).use { door ->
                TransportRuntime.gates = TransportGateLookup { _, _ -> door }
                val body = client().newCall(Request.Builder().url("http://127.0.0.1:${near.port}/").build()).execute().use { it.body.string() }
                assertEquals("direct", body)
                assertEquals(0, entered.get())
            }
        }
    }

    @Test
    fun whenDirectFailsGoesThroughOnlyWhenTheGatewayDoesntAnswer() = runBlocking {
        Http("far").use { far ->
            Http("near").use { near ->
                val closed = ServerSocket(0).let { val p = it.localPort; it.close(); p }
                val store = ReachStore(InMemoryKeyValueStore())
                val choice = TransportChoice(TransportKind.Ssh, use = TransportUse.WhenDirectFails, ssh = TransportSsh("ssh.fixture.example", user = "me", hostKey = "ssh-ed25519 AAAA"))
                store.update("http://127.0.0.1:${near.port}") { it.copy(transport = choice) }
                store.update("http://127.0.0.1:$closed") { it.copy(transport = choice) }
                val entered = AtomicInteger()
                loopbackDoor(far.port, entered).use { door ->
                    TransportRuntime.gates = TransportGateLookup { _, _ -> door }
                    val c = client()
                    assertEquals("near", c.newCall(Request.Builder().url("http://127.0.0.1:${near.port}/").build()).execute().use { it.body.string() })
                    assertEquals(0, entered.get())
                    assertEquals("far", c.newCall(Request.Builder().url("http://127.0.0.1:$closed/").build()).execute().use { it.body.string() })
                    assertEquals(1, entered.get())
                }
            }
        }
    }

    @Test
    fun theLoopbackDoorTurnsAwayConnectionsItWasNotToldOf() {
        Http("secret").use { far ->
            val entered = AtomicInteger()
            loopbackDoor(far.port, entered).use { door ->
                // Another app on the device connects to the door's port straight.
                Socket().use { stranger ->
                    stranger.connect(InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), door.port), 2_000)
                    stranger.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray())
                    stranger.soTimeout = 3_000
                    assertEquals(-1, runCatching { stranger.getInputStream().read() }.getOrDefault(-1))
                }
                assertEquals(0, entered.get())
                assertEquals(0, far.hits.get())
            }
        }
    }

    @Test
    fun tailnetHostsGoThroughTheNodeOnlyWhileItRuns() {
        val door = object : TransportDoor {
            override fun enter(socket: TransportSocket, host: String, port: Int, timeoutMs: Int) = Unit
        }
        assertNull(TransportRuntime.plan("hermes.tail1234.ts.net", 443))
        var running = true
        TransportRuntime.tailnet = TransportTailnetDoor { door.takeIf { running } }
        assertNotNull(TransportRuntime.plan("hermes.tail1234.ts.net", 443))
        assertNotNull(TransportRuntime.plan("100.100.1.2", 9119))
        assertNull(TransportRuntime.plan("192.168.1.10", 9119), "everything else goes direct")
        assertNull(TransportRuntime.plan("api.fixture.example", 443))
        running = false
        assertNull(TransportRuntime.plan("hermes.tail1234.ts.net", 443))
    }
}
