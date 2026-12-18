package dev.hermeskotlin.core.transport

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** One connection carried by a transport: what the far end sends, what goes to it, and its end. */
interface TransportStream : Closeable {
    val input: InputStream
    val output: OutputStream

    /** No more bytes go out (the far end reads its end of input); reading goes on. Closes when it can't half-close. */
    fun closeOutput() = close()
}

/**
 * A [TransportDoor] for transports Kotlin carries itself (SSH, the relay): one loopback listener of this device; each
 * socket that enters binds to a loopback port first and announces it with its target, so the listener knows where an
 * accepted connection goes, and turns away any connection it wasn't told of (another app on the device can't use
 * the tunnel). Each accepted connection gets a stream from [open] and its bytes are copied both ways.
 */
class TransportLoopback(
    private val name: String,
    private val open: (host: String, port: Int) -> TransportStream,
    private val onFailure: (Throwable) -> Unit = {},
) : TransportDoor, Closeable {

    private val loopback: InetAddress = InetAddress.getLoopbackAddress()
    private val server = ServerSocket(0, 64, loopback)
    private class Expected(val host: String, val port: Int, val atMillis: Long)
    private val expected = ConcurrentHashMap<Int, Expected>()
    private val threads = AtomicInteger()
    private val pool: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "transport-$name-${threads.incrementAndGet()}").apply { isDaemon = true }
    }
    private val open_ = ConcurrentHashMap.newKeySet<Closeable>()
    @Volatile private var closed = false

    /** The listener's port, for tests. */
    val port: Int get() = server.localPort

    init {
        pool.execute { acceptLoop() }
    }

    override fun enter(socket: TransportSocket, host: String, port: Int, timeoutMs: Int) {
        if (closed) throw IOException("The $name transport was closed")
        socket.bind(InetSocketAddress(loopback, 0))
        val source = socket.localPort
        expected[source] = Expected(host, port, System.currentTimeMillis())
        try {
            socket.connectDirect(InetSocketAddress(loopback, server.localPort), timeoutMs)
        } catch (e: IOException) {
            expected.remove(source)
            throw e
        }
    }

    private fun acceptLoop() {
        while (!closed) {
            val accepted = try {
                server.accept()
            } catch (_: IOException) {
                return
            }
            val wanted = expected.remove(accepted.port)
            if (wanted == null || System.currentTimeMillis() - wanted.atMillis > ADMIT_MS || !accepted.inetAddress.isLoopbackAddress) {
                runCatching { accepted.close() }
                continue
            }
            pool.execute { carry(accepted, wanted.host, wanted.port) }
        }
    }

    private fun carry(local: Socket, host: String, port: Int) {
        val stream = try {
            open(host, port)
        } catch (e: Throwable) {
            onFailure(e)
            runCatching { local.close() }
            return
        }
        open_ += local
        open_ += stream
        val done = AtomicInteger()
        fun finish() {
            if (done.incrementAndGet() == 2) {
                runCatching { local.close() }
                runCatching { stream.close() }
                open_ -= local
                open_ -= stream
            }
        }
        pool.execute {
            try {
                transportCopy(local.getInputStream(), stream.output)
            } finally {
                runCatching { stream.closeOutput() }
                finish()
            }
        }
        try {
            transportCopy(stream.input, local.getOutputStream())
        } finally {
            runCatching { local.shutdownOutput() }
            finish()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
        open_.toList().forEach { runCatching { it.close() } }
        pool.shutdownNow()
    }

    private companion object {
        const val ADMIT_MS = 20_000L
    }
}

/** Copies until [from] ends, flushing after each read so a request or a keystroke never waits in a buffer. */
internal fun transportCopy(from: InputStream, to: OutputStream) {
    val buffer = ByteArray(16 * 1024)
    try {
        while (true) {
            val n = from.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            to.write(buffer, 0, n)
            to.flush()
        }
    } catch (_: IOException) {
        // Either end went; the other is closed by the caller.
    }
}
