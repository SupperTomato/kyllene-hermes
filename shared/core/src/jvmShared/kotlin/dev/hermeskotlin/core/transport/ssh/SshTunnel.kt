package dev.hermeskotlin.core.transport.ssh

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import dev.hermeskotlin.core.rpc.TransportClosedException
import dev.hermeskotlin.core.terminal.TerminalFrame
import dev.hermeskotlin.core.terminal.TerminalGateway
import dev.hermeskotlin.core.terminal.TerminalSocket
import dev.hermeskotlin.core.transport.TransportSsh
import dev.hermeskotlin.core.transport.TransportStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The SSH tunnel to one gateway: one session to its SSH host, opened when the first connection needs it and again
 * after it drops, and per connection a `direct-tcpip` channel to the gateway as that host sees it (`ssh -W`).
 */
class SshTunnel(private val connector: SshConnector, private val settings: TransportSsh) : Closeable {
    private var session: Session? = null
    @Volatile private var closed = false

    @Synchronized
    private fun session(): Session {
        if (closed) throw IOException("The SSH tunnel was closed")
        session?.takeIf { it.isConnected }?.let { return it }
        session?.disconnect()
        return runBlocking { connector.connect(settings) }.also { session = it }
    }

    /** A connection to [host]:[port] from the SSH host. */
    fun openStream(host: String, port: Int): TransportStream {
        val channel = session().openChannel("direct-tcpip") as ChannelDirectTCPIP
        channel.setHost(host)
        channel.setPort(port)
        channel.setOrgIPAddress("127.0.0.1")
        channel.setOrgPort(0)
        val input = channel.inputStream
        val output = channel.outputStream
        try {
            channel.connect(CHANNEL_TIMEOUT_MS)
        } catch (e: Exception) {
            channel.disconnect()
            throw IOException("The SSH host couldn't reach $host:$port", e)
        }
        return object : TransportStream {
            override val input: InputStream = input
            override val output: OutputStream = output
            override fun close() = channel.disconnect()
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        session?.disconnect()
        session = null
    }

    private companion object {
        const val CHANNEL_TIMEOUT_MS = 10_000
    }
}

/**
 * A login shell on the SSH host as a terminal socket, so the gateway terminal's tabs, emulator and view serve it
 * unchanged: the shell's output comes in as binary frames, typing goes out as text, and the terminal's resize
 * message resizes the shell's pseudo-terminal. The shell ending closes it with the code the terminal reads as
 * "exited"; a dropped connection, with none (the terminal dials again: a new shell).
 */
class SshShellSocket private constructor(private val session: Session, private val channel: ChannelShell) : TerminalSocket {
    private val input: InputStream = channel.inputStream
    private val output: OutputStream = channel.outputStream

    override val incoming: Flow<TerminalFrame> = flow {
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = try {
                input.read(buffer)
            } catch (e: IOException) {
                throw TransportClosedException(null, e.message)
            }
            if (n < 0) break
            if (n > 0) emit(TerminalFrame.Binary(buffer.copyOf(n)))
        }
        if (!session.isConnected && channel.exitStatus < 0) throw TransportClosedException(null, "SSH connection dropped")
        throw TransportClosedException(EXITED, "exited ${channel.exitStatus}")
    }.flowOn(Dispatchers.IO)

    override suspend fun send(text: String) = withContext(Dispatchers.IO) {
        val size = sshResizeOf(text)
        if (size != null) {
            channel.setPtySize(size.first, size.second, 0, 0)
        } else {
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

    override suspend fun close(code: Short, reason: String) = withContext(Dispatchers.IO) {
        channel.disconnect()
        session.disconnect()
    }

    companion object {
        /** The close code the terminal reads as "the program ended" (TerminalSession.closeOutcome). */
        const val EXITED: Short = 4410

        /** Opens a shell on [ssh]'s host in a [cols]×[rows] xterm. */
        suspend fun open(connector: SshConnector, ssh: TransportSsh, cols: Int, rows: Int): SshShellSocket {
            val session = connector.connect(ssh)
            return withContext(Dispatchers.IO) {
                try {
                    val channel = session.openChannel("shell") as ChannelShell
                    channel.setPtyType("xterm-256color", cols, rows, 0, 0)
                    channel.setEnv("COLORTERM", "truecolor")
                    val socket = SshShellSocket(session, channel)
                    channel.connect(15_000)
                    socket
                } catch (e: Exception) {
                    session.disconnect()
                    throw IOException("The SSH host didn't open a shell", e)
                }
            }
        }
    }
}

/** The cols and rows in the terminal's resize message ([TerminalGateway.resizeFrame]), or null for typed text. */
fun sshResizeOf(text: String): Pair<Int, Int>? {
    val m = RESIZE.matchEntire(text) ?: return null
    val cols = m.groupValues[1].toIntOrNull() ?: return null
    val rows = m.groupValues[2].toIntOrNull() ?: return null
    return cols to rows
}

private val RESIZE = Regex("\u001b\\[RESIZE:(\\d{1,4});(\\d{1,4})]")

/** A terminal gateway whose "host shell" is a login shell over SSH: [TerminalSession] runs on it unchanged. */
fun sshTerminalGateway(connector: SshConnector, ssh: () -> TransportSsh?): TerminalGateway = TerminalGateway(
    mintTicket = { _, _ -> dev.hermeskotlin.core.network.ApiResult.Success("ssh") },
    dial = { _, how, _ ->
        // Closing a tab asks the gateway to end its shell; over SSH the shell ended with its connection already.
        if (how.closeShell) {
            SshClosedSocket
        } else {
            val settings = ssh() ?: throw IOException("No SSH host is set up for this gateway")
            SshShellSocket.open(connector, settings, how.cols, how.rows)
        }
    },
)

/** A socket that is closed from the start. */
private object SshClosedSocket : TerminalSocket {
    override val incoming: Flow<TerminalFrame> = flow { throw TransportClosedException(1000, "closed") }
    override suspend fun send(text: String) = Unit
    override suspend fun close(code: Short, reason: String) = Unit
}
