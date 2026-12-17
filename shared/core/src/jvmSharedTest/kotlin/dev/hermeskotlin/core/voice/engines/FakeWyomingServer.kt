package dev.hermeskotlin.core.voice.engines

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * A Wyoming server inside the test, on a loopback port: each connection runs [script] on a thread of its own, which
 * reads what the app sends and answers as Whisper or Piper would. Nothing leaves the machine.
 */
internal class FakeWyomingServer(private val script: (WyomingSession) -> Unit) : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val address = WyomingAddress("127.0.0.1", server.localPort)
    val connections = AtomicInteger()

    /** Every event the app sent, over all connections, in order. */
    val received = CopyOnWriteArrayList<WyomingEvent>()

    init {
        thread(isDaemon = true, name = "fake-wyoming") {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                connections.incrementAndGet()
                thread(isDaemon = true, name = "fake-wyoming-session") {
                    socket.use { runCatching { script(WyomingSession(it, received)) } }
                }
            }
        }
    }

    override fun close() = server.close()

    companion object {
        /** Whisper: reads the take to its `audio-stop`, sending [partials] as the first chunks come, then [text]. */
        fun whisper(text: String, partials: List<WyomingEvent> = emptyList()) = FakeWyomingServer { session ->
            var chunks = 0
            while (true) {
                val event = session.next()
                if (event.type == "audio-chunk") {
                    if (chunks < partials.size) session.send(partials[chunks])
                    chunks++
                }
                if (event.type == "audio-stop") break
            }
            session.send(WyomingEvent("transcript", buildJsonObject { put("text", text) }))
        }

        /** Piper: answers a `synthesize` with [chunks] of audio at [rate]. */
        fun piper(rate: Int = 22_050, chunks: List<ByteArray> = listOf(ByteArray(400) { 1 }, ByteArray(200) { 2 })) = FakeWyomingServer { session ->
            while (true) {
                val event = session.next()
                if (event.type != "synthesize") continue
                val format = WyomingSpeech.format(rate, 1)
                session.send(WyomingEvent("audio-start", format))
                for (chunk in chunks) session.send(WyomingEvent("audio-chunk", format, chunk))
                session.send(WyomingEvent("audio-stop"))
            }
        }

        /** A port nothing listens on: connecting is refused at once. */
        fun closedAddress(): WyomingAddress = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { WyomingAddress("127.0.0.1", it.localPort) }
    }
}

internal class WyomingSession(socket: Socket, private val received: MutableList<WyomingEvent>) {
    private val input = BufferedInputStream(socket.getInputStream())
    private val output = socket.getOutputStream()

    fun next(): WyomingEvent = readWyomingEvent(input).also { received += it }

    fun send(event: WyomingEvent) = writeWyomingEvent(output, event)
}
