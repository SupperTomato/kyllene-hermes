package dev.hermeskotlin.core.transport.ssh

import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.rpc.TransportClosedException
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.terminal.TerminalFrame
import dev.hermeskotlin.core.terminal.TerminalGateway
import dev.hermeskotlin.core.transport.SshKeyException
import dev.hermeskotlin.core.transport.SshKeyProblem
import dev.hermeskotlin.core.transport.TransportChoice
import dev.hermeskotlin.core.transport.TransportDns
import dev.hermeskotlin.core.transport.TransportGates
import dev.hermeskotlin.core.transport.TransportKind
import dev.hermeskotlin.core.transport.TransportRuntime
import dev.hermeskotlin.core.transport.TransportSocketFactory
import dev.hermeskotlin.core.transport.TransportSsh
import dev.hermeskotlin.core.transport.relay.RelayConnector
import dev.hermeskotlin.core.transport.relay.RelayIdentity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The SSH transport and terminal against a real SSH server in this process (Apache MINA SSHD): this device's key,
 * trusting the host key on first use, a changed host key, the tunnel to a gateway behind the host, and a shell.
 */
class SshTransportTest {

    private val servers = mutableListOf<SshServer>()

    @AfterTest
    fun stop() {
        servers.forEach { runCatching { it.stop(true) } }
        TransportRuntime.gates = null
    }

    /** An SSH server that takes only [authorized] (a public key line), with its own host key, a shell that echoes, and forwarding. */
    private fun server(authorized: () -> String?, hostKeyDir: java.nio.file.Path = Files.createTempDirectory("luna-ssh")): SshServer {
        val sshd = SshServer.setUpDefaultServer()
        sshd.host = "127.0.0.1"
        sshd.port = 0
        sshd.keyPairProvider = SimpleGeneratorHostKeyProvider(hostKeyDir.resolve("host.ser")).apply {
            algorithm = KeyUtils.EC_ALGORITHM
            keySize = 256
        }
        sshd.setPublickeyAuthenticator { user, key, _ ->
            val want = authorized() ?: return@setPublickeyAuthenticator false
            user == "fixture" && PublicKeyEntry.toString(key).split(' ').take(2) == want.split(' ').take(2)
        }
        sshd.forwardingFilter = AcceptAllForwardingFilter.INSTANCE
        sshd.setShellFactory { EchoShell() }
        sshd.start()
        servers += sshd
        return sshd
    }

    /** A shell that writes back each line typed, upper case, and ends on `exit`; it reports its size on `size`. */
    private class EchoShell : Command {
        private lateinit var input: InputStream
        private lateinit var output: OutputStream
        private lateinit var exit: ExitCallback
        private lateinit var env: Environment
        override fun setInputStream(`in`: InputStream) { input = `in` }
        override fun setOutputStream(out: OutputStream) { output = out }
        override fun setErrorStream(err: OutputStream) = Unit
        override fun setExitCallback(callback: ExitCallback) { exit = callback }
        override fun start(channel: ChannelSession, env: Environment) {
            this.env = env
            thread(isDaemon = true) {
                output.write("ready\r\n".toByteArray()); output.flush()
                val reader = input.bufferedReader()
                while (true) {
                    val line = reader.readLine()?.trim() ?: break
                    if (line == "exit") break
                    val reply = if (line == "size") "${env.env[Environment.ENV_COLUMNS]}x${env.env[Environment.ENV_LINES]}" else line.uppercase()
                    output.write("$reply\r\n".toByteArray()); output.flush()
                }
                exit.onExit(0)
            }
        }
        override fun destroy(channel: ChannelSession) = Unit
    }

    private fun settings(sshd: SshServer, hostKey: String? = null, target: String? = null) =
        TransportSsh(host = "127.0.0.1", port = sshd.port, user = "fixture", target = target, hostKey = hostKey)

    @Test
    fun makesAKeyAndTrustsTheHostKeyOnFirstUseOnly() = runBlocking {
        val identity = SshIdentity(InMemoryKeyValueStore())
        val connector = SshConnector(identity)
        val public = identity.generate()
        assertTrue(public.startsWith("ecdsa-sha2-nistp256 "), public)
        val sshd = server({ public })

        // Not trusted yet: stopped at the key exchange, with the key shown to compare.
        val unknown = assertFailsWith<SshHostKeyUnknownException> { connector.connect(settings(sshd)) }
        val seen = connector.lookAtHostKey(settings(sshd))
        assertNotNull(seen)
        assertTrue(sshSameKey(unknown.seen, seen))
        assertTrue(sshFingerprint(seen).startsWith("SHA256:"))

        // Trusted: connects.
        connector.connect(settings(sshd, hostKey = seen)).disconnect()
    }

    @Test
    fun aChangedHostKeyBlocksTheConnection() = runBlocking {
        val identity = SshIdentity(InMemoryKeyValueStore())
        val connector = SshConnector(identity)
        val public = identity.generate()
        val first = server({ public })
        val trusted = connector.lookAtHostKey(settings(first))!!
        // Another host (a reinstalled one, or someone in between) answers at an address with the old key trusted.
        val second = server({ public })
        val e = assertFailsWith<SshHostKeyChangedException> { connector.connect(settings(second, hostKey = trusted)) }
        assertTrue(sshSameKey(trusted, e.pinned))
        assertTrue(!sshSameKey(trusted, e.seen))
    }

    @Test
    fun aKeyTheHostDoesntKnowIsRefused() = runBlocking {
        val identity = SshIdentity(InMemoryKeyValueStore())
        val connector = SshConnector(identity)
        identity.generate()
        val sshd = server({ "ecdsa-sha2-nistp256 AAAAnotthiskey" })
        val hostKey = connector.lookAtHostKey(settings(sshd))!!
        assertFalse(assertFailsWith<SshAuthException> { connector.connect(settings(sshd, hostKey)) }.noKey)
        // And no key at all says so.
        val none = SshConnector(SshIdentity(InMemoryKeyValueStore()))
        assertTrue(assertFailsWith<SshAuthException> { none.connect(settings(sshd, hostKey)) }.noKey)
    }

    @Test
    fun importsAKeyAndRefusesNonsense() = runBlocking {
        // A private key as a user would paste it.
        val pair = com.jcraft.jsch.KeyPair.genKeyPair(com.jcraft.jsch.JSch(), com.jcraft.jsch.KeyPair.ECDSA, 256)
        val text = java.io.ByteArrayOutputStream().also { pair.writePrivateKey(it) }.toString(Charsets.UTF_8.name())
        val identity = SshIdentity(InMemoryKeyValueStore())
        val public = identity.import(text, null)
        assertTrue(public.startsWith("ecdsa-sha2-nistp256 "))
        assertEquals(public, identity.publicKey.value)
        assertEquals(SshKeyProblem.NotAKey, assertFailsWith<SshKeyException> { identity.import("hello", null) }.reason)
        identity.forget()
        assertNull(identity.load())
    }

    @Test
    fun theTunnelReachesAGatewayOnlyTheHostCanSee() = runBlocking {
        // The gateway: an HTTP server on the SSH host's loopback.
        val gatewayPort = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).let { server ->
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        s.use {
                            val reader = it.getInputStream().bufferedReader()
                            val first = reader.readLine().orEmpty()
                            while (reader.readLine()?.isNotEmpty() == true) Unit
                            val body = "gateway saw: $first".toByteArray()
                            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                        }
                    }
                }
            }
            server.localPort
        }
        val identity = SshIdentity(InMemoryKeyValueStore())
        val connector = SshConnector(identity)
        val public = identity.generate()
        val sshd = server({ public })
        val hostKey = connector.lookAtHostKey(settings(sshd))!!
        val ssh = settings(sshd, hostKey, target = "127.0.0.1:$gatewayPort")

        val store = ReachStore(InMemoryKeyValueStore())
        val gateway = "http://hermes.fixture.example:9119"
        store.update(gateway) { it.copy(transport = TransportChoice(TransportKind.Ssh, ssh = ssh)) }
        val gates = TransportGates(connector, RelayConnector(RelayIdentity(InMemoryKeyValueStore())))
        val client = OkHttpClient.Builder().socketFactory(TransportSocketFactory()).dns(TransportDns()).build()
        val body = client.newCall(Request.Builder().url("$gateway/api/status").build()).execute().use { it.body.string() }
        assertEquals("gateway saw: GET /api/status HTTP/1.1", body)
        assertEquals(true, gates.status.value[gateway]?.ok)
        gates.closeAll()
    }

    @Test
    fun aShellRunsInTheTerminal() = runBlocking {
        val identity = SshIdentity(InMemoryKeyValueStore())
        val connector = SshConnector(identity)
        val public = identity.generate()
        val sshd = server({ public })
        val ssh = settings(sshd, connector.lookAtHostKey(settings(sshd)))
        val socket = SshShellSocket.open(connector, ssh, 100, 30)
        val seen = StringBuilder()
        val ended = AtomicReference<TransportClosedException?>()
        val reader = thread(isDaemon = true) {
            runBlocking {
                try {
                    socket.incoming.collect { if (it is TerminalFrame.Binary) synchronized(seen) { seen.append(String(it.bytes)) } }
                } catch (e: TransportClosedException) {
                    ended.set(e)
                }
            }
        }
        suspend fun waitFor(text: String) = withTimeout(10_000) {
            while (synchronized(seen) { text !in seen }) kotlinx.coroutines.delay(20)
        }
        waitFor("ready")
        socket.send("hello\r")
        waitFor("HELLO")
        socket.send(TerminalGateway.resizeFrame(120, 40))
        socket.send("size\r")
        waitFor("120x40")
        socket.send("exit\r")
        reader.join(10_000)
        assertEquals(SshShellSocket.EXITED, ended.get()?.code)
    }

    @Test
    fun readsTheTerminalsResizeMessage() {
        assertEquals(80 to 24, sshResizeOf(TerminalGateway.resizeFrame(80, 24)))
        assertNull(sshResizeOf("ls\r"))
        assertIs<Pair<Int, Int>>(sshResizeOf("\u001b[RESIZE:1;1]"))
    }

    private fun assertFalse(value: Boolean) = kotlin.test.assertFalse(value)
}
