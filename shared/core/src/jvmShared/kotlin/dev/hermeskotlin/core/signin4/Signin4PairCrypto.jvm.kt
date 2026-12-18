package dev.hermeskotlin.core.signin4

import dev.hermeskotlin.core.transport.relay.RelayX25519
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * X25519 (the relay's [RelayX25519], RFC 7748), HKDF-SHA256 (RFC 5869) and AES-256-GCM. The key comes from the shared
 * secret, salted with the session id and bound to both public keys, and seals exactly one message, so a fixed nonce is
 * safe; the same values are the associated data, so a box can't be replayed into another session or for another key.
 */
actual object Signin4PairCrypto {

    actual fun newPrivate(): ByteArray = RelayX25519.newPrivate()

    actual fun publicKey(private: ByteArray): ByteArray = RelayX25519.publicKey(private)

    actual fun seal(phonePrivate: ByteArray, phoneKey: ByteArray, desktopKey: ByteArray, session: ByteArray, plain: ByteArray): ByteArray {
        val key = key(RelayX25519.dh(phonePrivate, desktopKey), desktopKey, phoneKey, session)
        return gcm(Cipher.ENCRYPT_MODE, key, aad(desktopKey, phoneKey, session), plain)
    }

    actual fun open(desktopPrivate: ByteArray, desktopKey: ByteArray, phoneKey: ByteArray, session: ByteArray, box: ByteArray): ByteArray {
        val key = key(RelayX25519.dh(desktopPrivate, phoneKey), desktopKey, phoneKey, session)
        return gcm(Cipher.DECRYPT_MODE, key, aad(desktopKey, phoneKey, session), box)
    }

    actual fun code(desktopKey: ByteArray, phoneKey: ByteArray, session: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(CODE_LABEL + session + desktopKey + phoneKey)
        val n = ((digest[0].toLong() and 0xff) shl 24 or ((digest[1].toLong() and 0xff) shl 16) or
            ((digest[2].toLong() and 0xff) shl 8) or (digest[3].toLong() and 0xff)) % 1_000_000
        val digits = n.toString().padStart(6, '0')
        return digits.substring(0, 3) + " " + digits.substring(3)
    }

    private fun key(shared: ByteArray, desktopKey: ByteArray, phoneKey: ByteArray, session: ByteArray): ByteArray {
        val prk = hmac(session, shared)
        // One block of HKDF-Expand is the 32 bytes AES-256 needs.
        return hmac(prk, KEY_LABEL + desktopKey + phoneKey + byteArrayOf(1))
    }

    internal fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    private fun aad(desktopKey: ByteArray, phoneKey: ByteArray, session: ByteArray) = AAD_LABEL + session + desktopKey + phoneKey

    private fun gcm(mode: Int, key: ByteArray, aad: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, ByteArray(12)))
        cipher.updateAAD(aad)
        return cipher.doFinal(data)
    }

    private val KEY_LABEL = "luna-pair-v1 key".encodeToByteArray()
    private val AAD_LABEL = "luna-pair-v1 box".encodeToByteArray()
    private val CODE_LABEL = "luna-pair-v1 code".encodeToByteArray()
}
