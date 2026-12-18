package dev.hermeskotlin.core.transport.relay

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * X25519 (RFC 7748) on BigInteger: the JDK's XDH isn't on every Android version Luna runs on. Only the relay's
 * handshakes use it, a few times a connection.
 */
object RelayX25519 {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val BASE = ByteArray(32).also { it[0] = 9 }
    private val random = SecureRandom()

    /** A new private key (32 random bytes; clamped when used). */
    fun newPrivate(): ByteArray = ByteArray(32).also(random::nextBytes)

    fun publicKey(private: ByteArray): ByteArray = scalarMult(private, BASE)

    /** The shared secret of [private] and [public]; refuses an all-zero result (a low-order point). */
    fun dh(private: ByteArray, public: ByteArray): ByteArray {
        val out = scalarMult(private, public)
        if (out.all { it == 0.toByte() }) throw GeneralSecurityException("X25519: low-order public key")
        return out
    }

    fun scalarMult(k: ByteArray, u: ByteArray): ByteArray {
        require(k.size == 32 && u.size == 32) { "X25519 keys are 32 bytes" }
        val scalar = k.copyOf()
        scalar[0] = (scalar[0].toInt() and 248).toByte()
        scalar[31] = ((scalar[31].toInt() and 127) or 64).toByte()
        val uBytes = u.copyOf()
        uBytes[31] = (uBytes[31].toInt() and 127).toByte()
        val x1 = littleEndian(uBytes).mod(P)
        val kn = littleEndian(scalar)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val bit = if (kn.testBit(t)) 1 else 0
            swap = swap xor bit
            if (swap == 1) {
                x2 = x3.also { x3 = x2 }
                z2 = z3.also { z3 = z2 }
            }
            swap = bit
            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            val sum = da.add(cb).mod(P)
            x3 = sum.multiply(sum).mod(P)
            val diff = da.subtract(cb).mod(P)
            z3 = x1.multiply(diff.multiply(diff).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }
        if (swap == 1) {
            x2 = x3.also { x3 = x2 }
            z2 = z3.also { z3 = z2 }
        }
        val result = x2.multiply(z2.modPow(P.subtract(BigInteger.valueOf(2)), P)).mod(P)
        return toLittleEndian(result)
    }

    private fun littleEndian(bytes: ByteArray): BigInteger = BigInteger(1, bytes.reversedArray())

    private fun toLittleEndian(n: BigInteger): ByteArray {
        val big = n.toByteArray()
        val out = ByteArray(32)
        for (i in big.indices) {
            val at = big.size - 1 - i
            if (i < 32) out[i] = big[at]
        }
        return out
    }
}

/** One direction's cipher after the handshake (Noise CipherState, AES-256-GCM with a 64-bit counter nonce). */
class RelayCipher internal constructor(private val key: ByteArray?) {
    private var nonce = 0L

    val hasKey: Boolean get() = key != null

    fun encrypt(ad: ByteArray, plain: ByteArray): ByteArray {
        val k = key ?: return plain
        return aesGcm(Cipher.ENCRYPT_MODE, k, nonce++, ad, plain)
    }

    fun decrypt(ad: ByteArray, sealed: ByteArray): ByteArray {
        val k = key ?: return sealed
        val out = aesGcm(Cipher.DECRYPT_MODE, k, nonce, ad, sealed)
        nonce++
        return out
    }

    internal companion object {
        fun aesGcm(mode: Int, key: ByteArray, n: Long, ad: ByteArray, data: ByteArray): ByteArray {
            if (n == -1L) throw GeneralSecurityException("Noise: nonce exhausted")
            val iv = ByteArray(12)
            for (i in 0 until 8) iv[4 + i] = (n ushr (56 - 8 * i)).toByte()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(ad)
            return cipher.doFinal(data)
        }
    }
}

/**
 * The Noise XK handshake (Noise_XK_25519_AESGCM_SHA256, noiseprotocol.org rev. 34): the phone (initiator) knows
 * the gateway host's static key from pairing; the host learns the phone's static key in the third message, encrypted.
 * Three messages, then [split] gives the two transport ciphers. The relay between them sees only these bytes.
 *
 *   <- s
 *   ...
 *   -> e, es
 *   <- e, ee
 *   -> s, se
 */
class RelayNoiseXk private constructor(
    private val initiator: Boolean,
    private val sPriv: ByteArray,
    private var rs: ByteArray?,
    private val ePrivFixed: ByteArray?,
) {
    private var ck: ByteArray
    private var h: ByteArray
    private var k: ByteArray? = null
    private var n = 0L
    private var ePriv: ByteArray? = null
    private var re: ByteArray? = null
    private var step = 0

    /** The other side's static key: known from the start (initiator), learnt from message 3 (responder). */
    val remoteStatic: ByteArray? get() = rs

    /** The handshake hash, the same on both ends once done (channel binding). */
    val handshakeHash: ByteArray get() = h.copyOf()

    init {
        val name = PROTOCOL.toByteArray(Charsets.US_ASCII)
        h = if (name.size <= 32) name.copyOf(32) else sha256(name)
        ck = h.copyOf()
    }

    private fun start(prologue: ByteArray, responderStatic: ByteArray): RelayNoiseXk {
        mixHash(prologue)
        mixHash(responderStatic)
        return this
    }

    /** The next handshake message to send, carrying [payload]. */
    fun writeMessage(payload: ByteArray = ByteArray(0)): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        when {
            initiator && step == 0 -> {
                val e = ePrivFixed ?: RelayX25519.newPrivate()
                ePriv = e
                val pub = RelayX25519.publicKey(e)
                out.write(pub); mixHash(pub)
                mixKey(RelayX25519.dh(e, rs!!))
            }
            !initiator && step == 1 -> {
                val e = ePrivFixed ?: RelayX25519.newPrivate()
                ePriv = e
                val pub = RelayX25519.publicKey(e)
                out.write(pub); mixHash(pub)
                mixKey(RelayX25519.dh(e, re!!))
            }
            initiator && step == 2 -> {
                out.write(encryptAndHash(RelayX25519.publicKey(sPriv)))
                mixKey(RelayX25519.dh(sPriv, re!!))
            }
            else -> throw IllegalStateException("Noise: not this side's turn to write")
        }
        out.write(encryptAndHash(payload))
        step++
        return out.toByteArray()
    }

    /** Reads the other side's next handshake message; returns its payload. */
    fun readMessage(message: ByteArray): ByteArray {
        var at = 0
        fun take(count: Int): ByteArray {
            if (message.size - at < count) throw GeneralSecurityException("Noise: message too short")
            return message.copyOfRange(at, at + count).also { at += count }
        }
        when {
            !initiator && step == 0 -> {
                val e = take(32); re = e; mixHash(e)
                mixKey(RelayX25519.dh(sPriv, e))
            }
            initiator && step == 1 -> {
                val e = take(32); re = e; mixHash(e)
                mixKey(RelayX25519.dh(ePriv!!, e))
            }
            !initiator && step == 2 -> {
                val s = decryptAndHash(take(32 + 16))
                rs = s
                mixKey(RelayX25519.dh(ePriv!!, s))
            }
            else -> throw IllegalStateException("Noise: not this side's turn to read")
        }
        val payload = decryptAndHash(message.copyOfRange(at, message.size))
        step++
        return payload
    }

    val finished: Boolean get() = step >= 3

    /** The transport ciphers: (this side's sending, this side's receiving). */
    fun split(): Pair<RelayCipher, RelayCipher> {
        check(finished) { "Noise: handshake not finished" }
        val (k1, k2) = hkdf(ck, ByteArray(0))
        val c1 = RelayCipher(k1.copyOf(32))
        val c2 = RelayCipher(k2.copyOf(32))
        return if (initiator) c1 to c2 else c2 to c1
    }

    private fun mixHash(data: ByteArray) {
        h = sha256(h + data)
    }

    private fun mixKey(input: ByteArray) {
        val (a, b) = hkdf(ck, input)
        ck = a
        k = b.copyOf(32)
        n = 0
    }

    private fun encryptAndHash(plain: ByteArray): ByteArray {
        val key = k
        val out = if (key == null) plain else RelayCipher.aesGcm(Cipher.ENCRYPT_MODE, key, n++, h, plain)
        mixHash(out)
        return out
    }

    private fun decryptAndHash(sealed: ByteArray): ByteArray {
        val key = k
        val out = if (key == null) sealed else RelayCipher.aesGcm(Cipher.DECRYPT_MODE, key, n, h, sealed).also { n++ }
        mixHash(sealed)
        return out
    }

    companion object {
        const val PROTOCOL = "Noise_XK_25519_AESGCM_SHA256"

        /** The phone's side: [staticPrivate] is this device's key, [responderStatic] the paired host's. */
        fun initiator(prologue: ByteArray, staticPrivate: ByteArray, responderStatic: ByteArray, ephemeral: ByteArray? = null) =
            RelayNoiseXk(true, staticPrivate, responderStatic, ephemeral).start(prologue, responderStatic)

        /** The host's side (Luna's tests; the real host is the relay agent in the server patches). */
        fun responder(prologue: ByteArray, staticPrivate: ByteArray, ephemeral: ByteArray? = null) =
            RelayNoiseXk(false, staticPrivate, null, ephemeral).start(prologue, RelayX25519.publicKey(staticPrivate))

        private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

        private fun hkdf(chainingKey: ByteArray, input: ByteArray): Pair<ByteArray, ByteArray> {
            val temp = hmac(chainingKey, input)
            val out1 = hmac(temp, byteArrayOf(1))
            val out2 = hmac(temp, out1 + byteArrayOf(2))
            return out1 to out2
        }
    }
}
