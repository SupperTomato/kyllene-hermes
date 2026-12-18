package dev.hermeskotlin.core.desktop4

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.transport.TransportSsh
import dev.hermeskotlin.core.transport.ssh.SshConnector
import dev.hermeskotlin.core.transport.ssh.SshIdentity
import kotlinx.coroutines.runBlocking
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The clipboard's SSH commands through a real exec channel (Apache MINA SSHD in this process; no clipboard behind it). */
class HostClipboardSshTest {
    private val servers = mutableListOf<SshServer>()
    private val commands = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() = servers.forEach { runCatching { it.stop(true) } }

    /** Answers each exec: [answer] gives the command's stdout, stderr and exit code. */
    private fun server(authorized: String, answer: (String) -> Triple<String, String, Int>): SshServer {
        val sshd = SshServer.setUpDefaultServer()
        sshd.host = "127.0.0.1"
        sshd.port = 0
        sshd.keyPairProvider = SimpleGeneratorHostKeyProvider(Files.createTempDirectory("luna-clip-ssh").resolve("host.ser")).apply {
            algorithm = KeyUtils.EC_ALGORITHM
            keySize = 256
        }
        sshd.setPublickeyAuthenticator { user, key, _ -> user == "fixture" && PublicKeyEntry.toString(key).split(' ').take(2) == authorized.split(' ').take(2) }
        sshd.setCommandFactory { _, command ->
            commands += command
            Answer(answer(command))
        }
        sshd.start()
        servers += sshd
        return sshd
    }

    private class Answer(private val reply: Triple<String, String, Int>) : Command {
        private lateinit var output: OutputStream
        private lateinit var error: OutputStream
        private lateinit var exit: ExitCallback
        override fun setInputStream(`in`: InputStream) = Unit
        override fun setOutputStream(out: OutputStream) { output = out }
        override fun setErrorStream(err: OutputStream) { error = err }
        override fun setExitCallback(callback: ExitCallback) { exit = callback }
        override fun start(channel: ChannelSession, env: Environment) {
            thread(isDaemon = true) {
                output.write(reply.first.toByteArray()); output.flush()
                error.write(reply.second.toByteArray()); error.flush()
                exit.onExit(reply.third)
            }
        }
        override fun destroy(channel: ChannelSession) = Unit
    }

    private suspend fun setUp(answer: (String) -> Triple<String, String, Int>): Pair<HostClipboard, GatewayUrl> {
        val identity = SshIdentity(InMemoryKeyValueStore())
        val connector = SshConnector(identity)
        val public = identity.generate()
        val sshd = server(public, answer)
        val untrusted = TransportSsh(host = "127.0.0.1", port = sshd.port, user = "fixture")
        val hostKey = connector.lookAtHostKey(untrusted)!!
        val ssh = untrusted.copy(hostKey = hostKey)
        return HostClipboard(plugin = null, ssh = HostClipboardSshJvm(connector)) { ssh } to GatewayUrl.parse("https://hermes.fixture.example")
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun sendingRunsWlCopyWithTheTextAsBase64(): Unit = runBlocking {
        val (clip, url) = setUp { Triple("", "", 0) }
        assertEquals(HostClipboardRoute.Ssh, clip.send("gw", url, "a link: https://fixture.example/x"))
        val command = commands.single()
        assertTrue("wl-copy -t text/plain" in command)
        assertTrue(Base64.encode("a link: https://fixture.example/x".encodeToByteArray()) in command)
        assertTrue("XDG_RUNTIME_DIR" in command && "WAYLAND_DISPLAY" in command)
    }

    @Test
    fun fetchingReadsWhatWlPastePrinted(): Unit = runBlocking {
        val (clip, url) = setUp { Triple("text from the pc\nsecond line", "", 0) }
        assertEquals("text from the pc\nsecond line", clip.fetch("gw", url).first)
        assertTrue("wl-paste -n | head -c ${HOST_CLIPBOARD_FETCH_MAX + 1}" in commands.single())
    }

    @Test
    fun theExitCodeComesBackOverTheChannel(): Unit = runBlocking {
        val (clip, url) = setUp { Triple("", "no compositor\n", 40) }
        val e = assertFailsWith<HostClipboardException> { clip.fetch("gw", url) }
        assertEquals(HostClipboardFailure.NoSession, e.kind)
        assertEquals("no compositor", e.detail)
    }

    @Test
    fun tooMuchFromThePcIsRefused(): Unit = runBlocking {
        val (clip, url) = setUp { Triple("y".repeat(HOST_CLIPBOARD_FETCH_MAX + 1), "", 0) }
        assertEquals(HostClipboardFailure.TooLarge, assertFailsWith<HostClipboardException> { clip.fetch("gw", url) }.kind)
    }
}
