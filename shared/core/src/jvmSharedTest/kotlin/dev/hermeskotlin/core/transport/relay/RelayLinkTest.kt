package dev.hermeskotlin.core.transport.relay

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.transport.RelayRefusal
import dev.hermeskotlin.core.transport.TransportRelay
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The phone's end of the relay against an in-memory relay and host that speak the same protocol as the gateway-side
 * agent (server-patches port4-transports4): pairing with a one-time code, streams both ways, and what the relay sees.
 */
class RelayLinkTest {

    /** The host's side: a Noise XK responder that knows paired phones by key, and echoes each stream reversed. */
    private class Host(val key: ByteArray = RelayX25519.newPrivate(), var token: String? = "pair-code-1") {
        val paired = ConcurrentHashMap.newKeySet<String>()
        /** Every frame that crossed the relay, both ways, as the relay saw it. */
        val seenByRelay = CopyOnWriteArrayList<ByteArray>()
        var online = true

        fun channels(room: String) = RelayChannels { url ->
            assertTrue(url.endsWith("/v1/client/$room"), url)
            if (!online) throw RelayRefusedException(RelayRefusal.HostOffline)
            val toHost = LinkedBlockingQueue<ByteArray>()
            val toPhone = LinkedBlockingQueue<ByteArray>()
            // A host that fails (a message it can't read) hangs up, as the real agent does.
            Thread({ runCatching { serve(room, toHost, toPhone) }.onFailure { toPhone.put(ByteArray(0)) } }, "test-host").apply { isDaemon = true }.start()
            object : RelayChannel {
                @Volatile var closed = false
                override fun send(frame: ByteArray) {
                    if (closed) throw IOException("closed")
                    seenByRelay += frame
                    toHost.put(frame)
                }

                override fun receive(timeoutMs: Long): ByteArray? {
                    val f = toPhone.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: throw IOException("timeout")
                    if (f.isEmpty()) return null
                    seenByRelay += f
                    return f
                }

                override fun close() {
                    closed = true
                    toHost.put(ByteArray(0))
                }
            }
        }

        private fun serve(room: String, from: LinkedBlockingQueue<ByteArray>, to: LinkedBlockingQueue<ByteArray>) {
            val noise = RelayNoiseXk.responder(relayPrologue(room), key)
            noise.readMessage(from.take())
            to.put(noise.writeMessage())
            val hello = HermesJson.decodeFromString(RelayHello.serializer(), String(noise.readMessage(from.take()), Charsets.UTF_8))
            val (send, receive) = noise.split()
            val phone = Base64.getEncoder().encodeToString(noise.remoteStatic!!)
            val ok = phone in paired || (hello.token != null && hello.token == token)
            if (ok && phone !in paired) {
                paired += phone
                token = null
            }
            val answer = if (ok) """{"ok":true}""" else """{"ok":false,"error":"not paired"}"""
            to.put(send.encrypt(ByteArray(0), RelayRecord.encode(RelayRecord.HELLO, 0, answer.toByteArray())))
            if (!ok) {
                to.put(ByteArray(0))
                return
            }
            val buffers = HashMap<Int, java.io.ByteArrayOutputStream>()
            while (true) {
                val f = from.take()
                if (f.isEmpty()) return
                val r = receive.decrypt(ByteArray(0), f)
                val id = RelayRecord.stream(r)
                when (r[0]) {
                    RelayRecord.OPEN -> buffers[id] = java.io.ByteArrayOutputStream()
                    RelayRecord.DATA -> buffers[id]?.write(r, 5, r.size - 5)
                    RelayRecord.CLOSE -> buffers.remove(id)
                    // The phone finished writing: answer with what it sent, reversed, then close the stream.
                    RelayRecord.FIN -> {
                        val data = buffers.remove(id)?.toByteArray()?.reversedArray() ?: continue
                        to.put(send.encrypt(ByteArray(0), RelayRecord.encode(RelayRecord.DATA, id, data)))
                        to.put(send.encrypt(ByteArray(0), RelayRecord.encode(RelayRecord.CLOSE, id)))
                    }
                    RelayRecord.PING -> to.put(send.encrypt(ByteArray(0), RelayRecord.encode(RelayRecord.PONG, 0)))
                }
            }
        }

        fun pairing(room: String, token: String? = this.token) = TransportRelay(
            relay = "wss://relay.fixture.example",
            room = room,
            hostKey = Base64.getUrlEncoder().withoutPadding().encodeToString(RelayX25519.publicKey(key)),
            token = token,
        )
    }

    private fun roundTrip(link: RelayLink, text: String): String {
        val stream = link.openStream()
        stream.output.write(text.toByteArray())
        stream.output.flush()
        // Half-closing ends the stream on the host, which answers then.
        stream.closeOutput()
        return stream.input.readBytes().toString(Charsets.UTF_8)
    }

    @Test
    fun pairsWithTheCodeThenCarriesStreams() {
        val host = Host()
        val phone = RelayX25519.newPrivate()
        var spent = 0
        val link = RelayLink(host.pairing("room0001"), { phone }, host.channels("room0001"), "Luna test", onPaired = { spent++ })
        link.use {
            assertEquals("olleh", roundTrip(it, "hello"))
            assertEquals("cba", roundTrip(it, "abc"))
        }
        assertEquals(1, spent)
        assertNull(host.token, "the code is spent")
        // Paired now: a new link without a code is let in.
        RelayLink(host.pairing("room0001", token = null), { phone }, host.channels("room0001"), "Luna test").use {
            assertEquals("21", roundTrip(it, "12"))
        }
    }

    @Test
    fun aBigStreamIsSplitIntoRecords() {
        val host = Host()
        val big = ByteArray(200_000) { (it % 251).toByte() }
        RelayLink(host.pairing("room0001"), { RelayX25519.newPrivate() }, host.channels("room0001"), "Luna test").use { link ->
            val stream = link.openStream()
            stream.output.write(big)
            stream.closeOutput()
            assertContentEquals(big.reversedArray(), stream.input.readBytes())
        }
    }

    @Test
    fun theRelaySeesNoContent() {
        val host = Host()
        val secret = "the gateway's sign-in cookie: fixture-secret-value"
        RelayLink(host.pairing("room0001"), { RelayX25519.newPrivate() }, host.channels("room0001"), "Luna test").use {
            assertEquals(secret.reversed(), roundTrip(it, secret))
        }
        val needle = "fixture-secret".toByteArray()
        assertFalse(host.seenByRelay.any { frame -> contains(frame, needle) || contains(frame, needle.reversedArray()) })
        assertFalse(host.seenByRelay.any { frame -> contains(frame, "pair-code-1".toByteArray()) }, "the pairing code is encrypted too")
    }

    @Test
    fun aPhoneWithoutACodeIsTurnedAway() {
        val host = Host()
        val link = RelayLink(host.pairing("room0001", token = null), { RelayX25519.newPrivate() }, host.channels("room0001"), "Luna test")
        val e = assertFailsWith<RelayRefusedException> { link.connect() }
        assertEquals(RelayRefusal.NotPaired, e.reason)
    }

    @Test
    fun aWrongCodeIsTurnedAway() {
        val host = Host()
        val link = RelayLink(host.pairing("room0001", token = "wrong-code"), { RelayX25519.newPrivate() }, host.channels("room0001"), "Luna test")
        assertEquals(RelayRefusal.NotPaired, assertFailsWith<RelayRefusedException> { link.connect() }.reason)
        assertNotNull(host.token, "a wrong code spends nothing")
    }

    @Test
    fun anotherHostKeyFailsTheHandshake() {
        val host = Host()
        val impostor = Host(token = host.token)
        // The phone holds the real host's key; the room is answered by another host.
        val link = RelayLink(host.pairing("room0001"), { RelayX25519.newPrivate() }, impostor.channels("room0001"), "Luna test", timeoutMs = 2_000)
        assertEquals(RelayRefusal.WrongHost, assertFailsWith<RelayRefusedException> { link.connect() }.reason)
    }

    @Test
    fun anOfflineHostIsSaidSo() {
        val host = Host().apply { online = false }
        val link = RelayLink(host.pairing("room0001"), { RelayX25519.newPrivate() }, host.channels("room0001"), "Luna test")
        assertEquals(RelayRefusal.HostOffline, assertFailsWith<RelayRefusedException> { link.connect() }.reason)
    }

    @Test
    fun parsesAPairingLink() {
        val key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
        val parsed = relayParsePairing("luna-relay://pair?relay=wss%3A%2F%2Frelay.fixture.example&room=abcd1234ef&key=$key&token=Code_1234&name=Home%20PC")
        assertNotNull(parsed)
        assertEquals("wss://relay.fixture.example", parsed.relay)
        assertEquals("abcd1234ef", parsed.room)
        assertEquals("Code_1234", parsed.token)
        assertEquals("Home PC", parsed.name)
        assertContentEquals(ByteArray(32) { it.toByte() }, relayDecodeKey(parsed.hostKey))
        assertEquals(19, relayFingerprint(ByteArray(32)).length)
    }

    @Test
    fun refusesABadPairingLink() {
        val key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32))
        assertNull(relayParsePairing("https://relay.fixture.example/?room=abcd1234&key=$key"))
        assertNull(relayParsePairing("luna-relay://pair?relay=http%3A%2F%2Frelay.fixture.example&room=abcd1234&key=$key"))
        assertNull(relayParsePairing("luna-relay://pair?relay=wss%3A%2F%2Frelay.fixture.example&room=AB&key=$key"))
        assertNull(relayParsePairing("luna-relay://pair?relay=wss%3A%2F%2Frelay.fixture.example&room=abcd1234&key=c2hvcnQ"))
        assertNull(relayParsePairing("not a link"))
    }

    private fun contains(hay: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }
}
