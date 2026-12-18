package dev.hermeskotlin.core.push4

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal actual fun push4AesGcmOpen(key: ByteArray, box: ByteArray, aad: ByteArray): ByteArray? = try {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, box, 0, 12))
    cipher.updateAAD(aad)
    cipher.doFinal(box, 12, box.size - 12)
} catch (e: Exception) {
    null
}
