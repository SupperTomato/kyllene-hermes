package dev.hermeskotlin.core.voice.engines

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

actual fun systemWyomingConnector(): WyomingConnector = SocketWyomingConnector

/** Plain TCP, as Wyoming servers listen on the home network. */
internal object SocketWyomingConnector : WyomingConnector {
    override suspend fun connect(address: WyomingAddress, timeoutMs: Long): WyomingConnection = runInterruptible(Dispatchers.IO) {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(address.host, address.port), timeoutMs.toInt())
            socket.tcpNoDelay = true
            socket.soTimeout = READ_TIMEOUT_MS
            SocketWyomingConnection(socket)
        } catch (e: Throwable) {
            runCatching { socket.close() }
            throw e
        }
    }

    /** The longest a server may say nothing at all while it works. */
    private const val READ_TIMEOUT_MS = 60_000
}

/** A [WyomingConnection] over [socket]. */
internal class SocketWyomingConnection(private val socket: Socket) : WyomingConnection {
    private val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
    private val output = socket.getOutputStream()
    private val writing = Any()

    override suspend fun send(event: WyomingEvent) {
        val bytes = encodeWyomingEvent(event)
        runInterruptible(Dispatchers.IO) {
            synchronized(writing) {
                output.write(bytes)
                output.flush()
            }
        }
    }

    /** A blocked socket read ignores interrupts: cancelling closes the socket, which ends the read at once. */
    override suspend fun receive(): WyomingEvent = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { close() }
        Dispatchers.IO.asExecutor().execute {
            try {
                continuation.resume(readWyomingEvent(input))
            } catch (e: Throwable) {
                continuation.resumeWithException(e)
            }
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }
}

/** Reads one event from [input]; throws [EOFException] once the server has closed the connection. */
internal fun readWyomingEvent(input: InputStream): WyomingEvent {
    var line: String
    do {
        line = readLine(input) ?: throw EOFException("The speech server closed the connection.")
    } while (line.isBlank())
    val header = parseWyomingHeader(line)
    val data = if (header.dataLength > 0) readExactly(input, header.dataLength) else null
    val payload = if (header.payloadLength > 0) readExactly(input, header.payloadLength) else null
    return wyomingEventOf(header, data, payload)
}

/** Writes [event] to [output], for a test's server. */
internal fun writeWyomingEvent(output: OutputStream, event: WyomingEvent) {
    output.write(encodeWyomingEvent(event))
    output.flush()
}

private fun readLine(input: InputStream): String? {
    val bytes = ByteArrayOutputStream()
    while (true) {
        val b = input.read()
        if (b < 0) return if (bytes.size() == 0) null else bytes.toString(Charsets.UTF_8.name())
        if (b == '\n'.code) return bytes.toString(Charsets.UTF_8.name())
        if (bytes.size() > MAX_HEADER) throw EOFException("A speech server header too long to be one.")
        bytes.write(b)
    }
}

private fun readExactly(input: InputStream, count: Int): ByteArray {
    if (count > MAX_BODY) throw EOFException("A speech server event too big to be one.")
    val out = ByteArray(count)
    var at = 0
    while (at < count) {
        val n = input.read(out, at, count - at)
        if (n < 0) throw EOFException("The speech server closed the connection.")
        at += n
    }
    return out
}

private const val MAX_HEADER = 64 * 1024
private const val MAX_BODY = 32 * 1024 * 1024
