package dev.hermeskotlin.core.transport.relay

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.transport.RelayRefusal
import dev.hermeskotlin.core.transport.TransportRelay
import dev.hermeskotlin.core.transport.TransportStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** One WebSocket to the relay, frame by frame. */
interface RelayChannel : Closeable {
    fun send(frame: ByteArray)

    /** The next frame; null once the channel closed. Throws when nothing came within [timeoutMs]. */
    fun receive(timeoutMs: Long): ByteArray?
}

/** Opens [RelayChannel]s to a relay address. */
fun interface RelayChannels {
    fun open(url: String): RelayChannel
}

/** The relay said why it turned the phone away, or the host did. */
class RelayRefusedException(val reason: RelayRefusal, message: String? = null) : IOException(message ?: reason.name)

/**
 * This device's relay identity: an X25519 key made on first use and kept only in the encrypted store (no backup,
 * no export). The gateway host knows the phone by its public half.
 */
class RelayIdentity(private val store: KeyValueStore) {
    private val mutex = Mutex()

    suspend fun privateKey(): ByteArray = mutex.withLock {
        store.get(KEY)?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull()?.takeIf { k -> k.size == 32 } }
            ?: RelayX25519.newPrivate().also { store.put(KEY, Base64.getEncoder().encodeToString(it)) }
    }

    suspend fun publicKey(): ByteArray = RelayX25519.publicKey(privateKey())

    /** A new identity: every host this phone was paired with must pair it again. */
    suspend fun reset() = mutex.withLock { store.remove(KEY) }

    private companion object {
        const val KEY = "transports4.relay.identity"
    }
}

/** The fingerprint both the phone and the host show for a relay host key, to compare: 4 groups of 4 hex digits. */
fun relayFingerprint(key: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(key).take(8).joinToString("") { "%02x".format(it) }.chunked(4).joinToString(" ")

/** A pairing link the host's agent printed (and drew as a QR code), as [TransportRelay]; null when it isn't one. */
fun relayParsePairing(link: String): TransportRelay? {
    val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
    if (uri.scheme != "luna-relay") return null
    val params = (uri.rawQuery ?: uri.rawSchemeSpecificPart.substringAfter('?', "")).split('&')
        .mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to URLDecoder.decode(it[1], "UTF-8") } }
        .toMap()
    val relay = params["relay"]?.trim()?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") } ?: return null
    runCatching { URI(relay).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
    val room = params["room"]?.takeIf { ROOM.matches(it) } ?: return null
    val key = params["key"]?.let(::relayDecodeKey) ?: return null
    val token = params["token"]?.takeIf { TOKEN.matches(it) }
    return TransportRelay(
        relay = relay,
        room = room,
        hostKey = Base64.getUrlEncoder().withoutPadding().encodeToString(key),
        name = params["name"]?.trim()?.take(60)?.takeIf { it.isNotEmpty() },
        token = token,
    )
}

/** A host key from a link or the settings (base64, URL-safe or not); null unless 32 bytes. */
fun relayDecodeKey(text: String): ByteArray? {
    val t = text.trim()
    val bytes = runCatching { Base64.getUrlDecoder().decode(t.trimEnd('=')) }.getOrNull()
        ?: runCatching { Base64.getDecoder().decode(t) }.getOrNull()
    return bytes?.takeIf { it.size == 32 }
}

private val ROOM = Regex("[a-z0-9]{8,64}")
private val TOKEN = Regex("[A-Za-z0-9_-]{8,64}")

/** What goes inside the encrypted channel: one record per Noise message. */
internal object RelayRecord {
    const val OPEN: Byte = 1
    const val DATA: Byte = 2
    const val CLOSE: Byte = 3
    const val PING: Byte = 4
    const val PONG: Byte = 5
    const val HELLO: Byte = 6

    /** The sender writes no more on this stream (a half-close); it still reads. */
    const val FIN: Byte = 7

    /** The most data one record carries (a Noise message is at most 65,535 bytes). */
    const val MAX_DATA = 60_000

    fun encode(type: Byte, stream: Int, data: ByteArray = ByteArray(0), offset: Int = 0, length: Int = data.size): ByteArray {
        val out = ByteArray(5 + length)
        out[0] = type
        out[1] = (stream ushr 24).toByte()
        out[2] = (stream ushr 16).toByte()
        out[3] = (stream ushr 8).toByte()
        out[4] = stream.toByte()
        System.arraycopy(data, offset, out, 5, length)
        return out
    }

    fun stream(record: ByteArray): Int =
        ((record[1].toInt() and 0xff) shl 24) or ((record[2].toInt() and 0xff) shl 16) or ((record[3].toInt() and 0xff) shl 8) or (record[4].toInt() and 0xff)
}

/** The hello the phone sends in the handshake's last message. */
@Serializable
internal data class RelayHello(val v: Int = 1, val device: String, val token: String? = null)

/**
 * The phone's end of the relay for one gateway: a WebSocket to the relay's room for the host, a Noise XK handshake
 * with the host's key from pairing, then any number of streams (one per connection the app opens), multiplexed as
 * encrypted records. The relay carries only ciphertext: it can't read or change a byte without the host or the phone
 * noticing. Connects when the first stream needs it and again after a drop.
 */
class RelayLink(
    private val pairing: TransportRelay,
    private val identity: suspend () -> ByteArray,
    private val channels: RelayChannels,
    private val device: String,
    /** Called once the host accepted this phone with the pairing code, which is then spent. */
    private val onPaired: () -> Unit = {},
    private val timeoutMs: Long = 20_000,
) : Closeable {

    private class Stream(val id: Int) {
        val incoming = LinkedBlockingQueue<ByteArray>()
        @Volatile var ended = false
    }

    private inner class Session(val channel: RelayChannel, val send: RelayCipher, val receive: RelayCipher) {
        val streams = ConcurrentHashMap<Int, Stream>()
        val nextId = AtomicInteger(1)
        @Volatile var alive = true
        @Volatile var lastHeard = System.currentTimeMillis()
        private val sendLock = Any()

        fun sendRecord(record: ByteArray) = synchronized(sendLock) {
            if (!alive) throw IOException("The relay connection closed")
            channel.send(send.encrypt(ByteArray(0), record))
        }

        fun end() {
            if (!alive) return
            alive = false
            runCatching { channel.close() }
            for (s in streams.values) {
                s.ended = true
                s.incoming.offer(END)
            }
            streams.clear()
        }
    }

    private var session: Session? = null
    @Volatile private var closed = false

    /** Connects now (or reuses the open session): the pairing check, the first time. */
    @Synchronized
    fun connect() {
        current()
    }

    @Synchronized
    private fun current(): Session {
        if (closed) throw IOException("The relay link was closed")
        session?.takeIf { it.alive }?.let { return it }
        return handshake().also { session = it }
    }

    private fun handshake(): Session {
        val hostKey = relayDecodeKey(pairing.hostKey) ?: throw RelayRefusedException(RelayRefusal.WrongHost, "Bad host key")
        val url = pairing.relay.trimEnd('/') + "/v1/client/" + pairing.room
        val channel = try {
            channels.open(url)
        } catch (e: RelayRefusedException) {
            throw e
        } catch (e: IOException) {
            throw RelayRefusedException(RelayRefusal.Unreachable, e.message)
        }
        try {
            val noise = RelayNoiseXk.initiator(relayPrologue(pairing.room), runBlocking { identity() }, hostKey)
            channel.send(noise.writeMessage())
            // A host that can't read the first message (another key than the paired one) hangs up.
            val second = answer(channel) ?: throw RelayRefusedException(RelayRefusal.WrongHost)
            try {
                noise.readMessage(second)
            } catch (e: Exception) {
                throw RelayRefusedException(RelayRefusal.WrongHost, e.message)
            }
            val hello = HermesJson.encodeToString(RelayHello.serializer(), RelayHello(device = device, token = pairing.token))
            channel.send(noise.writeMessage(hello.toByteArray(Charsets.UTF_8)))
            val (send, receive) = noise.split()
            val answer = answer(channel) ?: throw RelayRefusedException(RelayRefusal.NotPaired)
            val record = receive.decrypt(ByteArray(0), answer)
            if (record.isEmpty() || record[0] != RelayRecord.HELLO) throw RelayRefusedException(RelayRefusal.NotPaired)
            val json = runCatching { HermesJson.parseToJsonElement(String(record, 5, record.size - 5, Charsets.UTF_8)) as? JsonObject }.getOrNull()
            if ((json?.get("ok") as? JsonPrimitive)?.booleanOrNull != true) {
                throw RelayRefusedException(RelayRefusal.NotPaired, (json?.get("error") as? JsonPrimitive)?.contentOrNull)
            }
            if (pairing.token != null) onPaired()
            val s = Session(channel, send, receive)
            Thread({ readLoop(s) }, "relay-read").apply { isDaemon = true }.start()
            Thread({ keepAlive(s) }, "relay-ping").apply { isDaemon = true }.start()
            return s
        } catch (e: Exception) {
            runCatching { channel.close() }
            throw e as? IOException ?: IOException(e.message, e)
        }
    }

    /** The next frame of the handshake; a relay or host that says nothing in time counts as out of reach. */
    private fun answer(channel: RelayChannel): ByteArray? = try {
        channel.receive(timeoutMs)
    } catch (e: RelayRefusedException) {
        throw e
    } catch (e: IOException) {
        throw RelayRefusedException(RelayRefusal.Unreachable, e.message)
    }

    private fun readLoop(s: Session) {
        try {
            while (s.alive) {
                val frame = try {
                    s.channel.receive(KEEPALIVE_MS * 3)
                } catch (_: IOException) {
                    break
                } ?: break
                s.lastHeard = System.currentTimeMillis()
                val record = s.receive.decrypt(ByteArray(0), frame)
                if (record.size < 5) continue
                val id = RelayRecord.stream(record)
                when (record[0]) {
                    RelayRecord.DATA -> s.streams[id]?.incoming?.offer(record.copyOfRange(5, record.size))
                    RelayRecord.FIN -> s.streams[id]?.incoming?.offer(END)
                    RelayRecord.CLOSE -> s.streams.remove(id)?.let {
                        it.ended = true
                        it.incoming.offer(END)
                    }
                    RelayRecord.PING -> runCatching { s.sendRecord(RelayRecord.encode(RelayRecord.PONG, 0)) }
                    else -> Unit
                }
            }
        } catch (_: Exception) {
            // A record that doesn't decrypt ends the session: never read past it.
        } finally {
            s.end()
        }
    }

    private fun keepAlive(s: Session) {
        while (s.alive) {
            Thread.sleep(KEEPALIVE_MS)
            if (System.currentTimeMillis() - s.lastHeard > KEEPALIVE_MS * 3) {
                s.end()
                return
            }
            runCatching { s.sendRecord(RelayRecord.encode(RelayRecord.PING, 0)) }
        }
    }

    /** A new stream to the gateway, through the host. */
    fun openStream(): TransportStream {
        val s = current()
        val id = s.nextId.getAndAdd(2)
        val stream = Stream(id)
        s.streams[id] = stream
        s.sendRecord(RelayRecord.encode(RelayRecord.OPEN, id))
        return object : TransportStream {
            private var closedOut = false
            private var finished = false
            override val input: InputStream = RelayInput(stream)
            override val output: OutputStream = object : OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (stream.ended || finished) throw IOException("The relay stream closed")
                    var at = off
                    while (at < off + len) {
                        val n = minOf(RelayRecord.MAX_DATA, off + len - at)
                        s.sendRecord(RelayRecord.encode(RelayRecord.DATA, id, b, at, n))
                        at += n
                    }
                }
            }

            override fun closeOutput() {
                if (finished || closedOut) return
                finished = true
                if (s.streams.containsKey(id)) runCatching { s.sendRecord(RelayRecord.encode(RelayRecord.FIN, id)) }
            }

            override fun close() {
                if (closedOut) return
                closedOut = true
                if (s.streams.remove(id) != null) runCatching { s.sendRecord(RelayRecord.encode(RelayRecord.CLOSE, id)) }
                stream.ended = true
                stream.incoming.offer(END)
            }
        }
    }

    private class RelayInput(private val stream: Stream) : InputStream() {
        private var current: ByteArray? = null
        private var at = 0

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (current == null || at >= current!!.size) {
                val next = stream.incoming.take()
                if (next === END) {
                    stream.incoming.offer(END)
                    return -1
                }
                current = next
                at = 0
            }
            val chunk = current!!
            val n = minOf(len, chunk.size - at)
            System.arraycopy(chunk, at, b, off, n)
            at += n
            return n
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        session?.end()
        session = null
    }

    private companion object {
        val END = ByteArray(0)
        const val KEEPALIVE_MS = 25_000L
    }
}

/** The prologue both ends mix in: the protocol's name and the room, so a handshake can't be moved to another room. */
fun relayPrologue(room: String): ByteArray = "luna-relay/1 $room".toByteArray(Charsets.UTF_8)

/** WebSockets over OkHttp, for the real relay: a client of its own, never the gateway's (no loops, no gateway headers). */
class OkHttpRelayChannels(private val client: OkHttpClient = OkHttpClient.Builder().pingInterval(30, TimeUnit.SECONDS).build()) : RelayChannels {
    override fun open(url: String): RelayChannel {
        val frames = LinkedBlockingQueue<Any>()
        val socket = client.newWebSocket(
            Request.Builder().url(url.replaceFirst("wss://", "https://").replaceFirst("ws://", "http://")).build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    frames.offer(bytes.toByteArray())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    frames.offer(Closed(code, reason))
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    frames.offer(Closed(code, reason))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    frames.offer(Closed(-1, t.message ?: "failed"))
                }
            },
        )
        return object : RelayChannel {
            @Volatile private var ended: Closed? = null

            override fun send(frame: ByteArray) {
                if (ended != null || !socket.send(frame.toByteString())) throw IOException("The relay connection closed")
            }

            override fun receive(timeoutMs: Long): ByteArray? {
                ended?.let { return null }
                val next = frames.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: throw IOException("The relay didn't answer in time")
                if (next is Closed) {
                    ended = next
                    frames.offer(next)
                    if (next.code == HOST_OFFLINE) throw RelayRefusedException(RelayRefusal.HostOffline, next.reason)
                    if (next.code == -1) throw RelayRefusedException(RelayRefusal.Unreachable, next.reason)
                    return null
                }
                return next as ByteArray
            }

            override fun close() {
                socket.close(1000, null)
            }
        }
    }

    private class Closed(val code: Int, val reason: String)

    private companion object {
        /** The relay's close code for a room with no host connected (relay_server.py). */
        const val HOST_OFFLINE = 4404
    }
}

/**
 * Makes each gateway's [RelayLink] with this device's identity, and spends a pairing code once the host took it
 * ([spent] clears it from the gateway's settings).
 */
class RelayConnector(
    private val identity: RelayIdentity,
    private val channels: RelayChannels = OkHttpRelayChannels(),
    private val device: () -> String = { "Luna" },
    private val spent: (gateway: String) -> Unit = {},
) {
    fun link(gateway: String, pairing: TransportRelay): RelayLink =
        RelayLink(pairing, { identity.privateKey() }, channels, device(), onPaired = { spent(gateway) })
}
