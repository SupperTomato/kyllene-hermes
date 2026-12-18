package dev.hermeskotlin.core.transport.relay

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The relay's cryptography against published test vectors: X25519 from RFC 7748 section 5.2 and 6.1, and
 * Noise_XK_25519_AESGCM_SHA256 from the Cacophony vector set (github.com/haskell-cryptography/cacophony,
 * vectors/cacophony.txt), which other Noise libraries test against too.
 */
class RelayNoiseTest {

    private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

    @Test
    fun x25519MatchesRfc7748() {
        val out = RelayX25519.scalarMult(
            hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
            hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"),
        )
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552", out.hex())
        val alicePriv = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bobPriv = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", RelayX25519.publicKey(alicePriv).hex())
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", RelayX25519.publicKey(bobPriv).hex())
        val shared = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"
        assertEquals(shared, RelayX25519.dh(alicePriv, RelayX25519.publicKey(bobPriv)).hex())
        assertEquals(shared, RelayX25519.dh(bobPriv, RelayX25519.publicKey(alicePriv)).hex())
    }

    @Test
    fun x25519RefusesALowOrderPoint() {
        assertFailsWith<java.security.GeneralSecurityException> { RelayX25519.dh(RelayX25519.newPrivate(), ByteArray(32)) }
    }

    @Test
    fun noiseXkMatchesTheCacophonyVector() {
        val prologue = hex("4a6f686e2047616c74")
        val initiator = RelayNoiseXk.initiator(prologue, hex("e61ef9919cde45dd5f82166404bd08e38bceb5dfdfded0a34c8df7ed542214d1"), hex("31e0303fd6418d2f8c0e78b91f22e8caed0fbe48656dcf4767e4834f701b8f62"), hex("893e28b9dc6ca8d611ab664754b8ceb7bac5117349a4439a6b0569da977c464a"))
        val responder = RelayNoiseXk.responder(hex("4a6f686e2047616c74"), hex("4a3acbfdb163dec651dfa3194dece676d437029c62a408b4c5ea9114246e4893"), hex("bbdb4cdbd309f1a1f2e1456967fe288cadd6f712d65dc7b7793d5e63da6b375b"))
        val messages = MESSAGES
        // The handshake: initiator, responder, initiator.
        for (i in 0..2) {
            val (payload, cipher) = messages[i]
            val (writer, reader) = if (i % 2 == 0) initiator to responder else responder to initiator
            val sent = writer.writeMessage(hex(payload))
            assertEquals(cipher, sent.hex(), "handshake message $i")
            assertContentEquals(hex(payload), reader.readMessage(sent))
        }
        assertTrue(initiator.finished && responder.finished)
        assertEquals("4f5a40e425d3adcdb2c715d988e4ef8763ed0f8aa0fe78e2d2879d71b2d38186", initiator.handshakeHash.hex())
        assertContentEquals(initiator.handshakeHash, responder.handshakeHash)
        assertContentEquals(RelayX25519.publicKey(hex("e61ef9919cde45dd5f82166404bd08e38bceb5dfdfded0a34c8df7ed542214d1")), responder.remoteStatic)
        // Transport messages, alternating from the responder.
        val (iSend, iReceive) = initiator.split()
        val (rSend, rReceive) = responder.split()
        for (i in 3 until messages.size) {
            val (payload, cipher) = messages[i]
            val (send, receive) = if (i % 2 == 1) rSend to iReceive else iSend to rReceive
            val sealed = send.encrypt(ByteArray(0), hex(payload))
            assertEquals(cipher, sealed.hex(), "transport message $i")
            assertContentEquals(hex(payload), receive.decrypt(ByteArray(0), sealed))
        }
    }

    @Test
    fun aTamperedMessageIsRefused() {
        val host = RelayX25519.newPrivate()
        val phone = RelayX25519.newPrivate()
        val i = RelayNoiseXk.initiator(relayPrologue("room0001"), phone, RelayX25519.publicKey(host))
        val r = RelayNoiseXk.responder(relayPrologue("room0001"), host)
        val first = i.writeMessage(byteArrayOf(1, 2, 3))
        first[first.size - 1] = (first[first.size - 1].toInt() xor 1).toByte()
        assertFailsWith<Exception> { r.readMessage(first) }
    }

    @Test
    fun aHandshakeWithTheWrongHostKeyFails() {
        val host = RelayX25519.newPrivate()
        val impostor = RelayX25519.newPrivate()
        val i = RelayNoiseXk.initiator(relayPrologue("room0001"), RelayX25519.newPrivate(), RelayX25519.publicKey(host))
        val r = RelayNoiseXk.responder(relayPrologue("room0001"), impostor)
        assertFailsWith<Exception> { r.readMessage(i.writeMessage()) }
    }

    @Test
    fun aHandshakeFromAnotherRoomFails() {
        val host = RelayX25519.newPrivate()
        val i = RelayNoiseXk.initiator(relayPrologue("room0001"), RelayX25519.newPrivate(), RelayX25519.publicKey(host))
        val r = RelayNoiseXk.responder(relayPrologue("room0002"), host)
        assertFailsWith<Exception> { r.readMessage(i.writeMessage()) }
    }

    private companion object {
        val MESSAGES = listOf(
        "4c756477696720766f6e204d69736573" to "ca35def5ae56cec33dc2036731ab14896bc4c75dbb07a61f879f8e3afa4c7944e11634ba393ac9f93896f767741fe7297c64b52a95b20bc07a8c5983eb100a5e",
        "4d757272617920526f746862617264" to "95ebc60d2b1fa672c1f46a8aa265ef51bfe38e7ccb39ec5be34069f144808843aabea6c8883a5a6de7804420322c70994289ffe724df10411be50430b113da",
        "462e20412e20486179656b" to "99e0eed98437100ab575e5aa157f20ae23f024a43c58628646991c47e81e64af9c46165872069c5794e99a6d116142986f3b803df2a6c12f39702f669d5d7818511d6b41218f19cea974ea",
        "4361726c204d656e676572" to "c0502067840ee81f03a76badcc8c4264847069452a9f7531d74f68",
        "4a65616e2d426170746973746520536179" to "e2ce8208bd0c04c6ad779ae52b429d8cb6128a245297857e2c593576c75098b071",
        "457567656e2042f6686d20766f6e2042617765726b" to "5b75e02c3584b6b202de94cc05d6063970c9da7e67283c258820381207706cd767b5b1152d",
        )
    }
}
