package dev.hermeskotlin.core.transport.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.transport.SshKeyException
import dev.hermeskotlin.core.transport.SshKeyProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * This device's SSH key, one for every SSH host: made here (ECDSA P-256, which every OpenSSH server takes and both
 * Android and the desktop can use) or imported from an OpenSSH or PEM private key. It lives only in the encrypted
 * store, so it's in no backup or export; [publicKey] is what goes into the host's `authorized_keys`.
 */
class SshIdentity(private val store: KeyValueStore) {

    @Serializable
    private data class Saved(val key: String, val passphrase: String? = null, val public: String)

    private val mutex = Mutex()
    private val _publicKey = MutableStateFlow<String?>(null)
    @Volatile private var loaded = false

    /** The public key line (`<type> <base64> luna`), or null while there's no key. */
    val publicKey: StateFlow<String?> = _publicKey.asStateFlow()

    suspend fun load(): String? = mutex.withLock { read()?.public }

    /** Makes a new key, replacing any. Returns its public key line. */
    suspend fun generate(comment: String = DEFAULT_COMMENT): String = withContext(Dispatchers.IO) {
        val jsch = JSch()
        val pair = KeyPair.genKeyPair(jsch, KeyPair.ECDSA, 256)
        val key = ByteArrayOutputStream().also { pair.writePrivateKey(it) }.toString(Charsets.UTF_8.name())
        val public = publicLine(pair, comment)
        pair.dispose()
        save(Saved(key, null, public))
        public
    }

    /** Takes a private key the user pasted ([passphrase] when it has one), replacing any. Returns its public key line. */
    suspend fun import(text: String, passphrase: String?, comment: String = DEFAULT_COMMENT): String = withContext(Dispatchers.IO) {
        val bytes = text.trim().plus("\n").toByteArray(Charsets.UTF_8)
        val pair = try {
            KeyPair.load(JSch(), bytes, null)
        } catch (e: Exception) {
            throw SshKeyException(SshKeyProblem.NotAKey, e)
        }
        try {
            if (pair.keyType == KeyPair.UNKNOWN) throw SshKeyException(SshKeyProblem.NotAKey)
            if (pair.isEncrypted && (passphrase.isNullOrEmpty() || !pair.decrypt(passphrase))) {
                throw SshKeyException(SshKeyProblem.Passphrase)
            }
            // Loading it as a session would must work here, or it can't be used.
            runCatching { JSch().addIdentity("check", bytes, null, passphrase?.toByteArray()) }
                .onFailure { throw SshKeyException(SshKeyProblem.Unsupported, it) }
            val public = publicLine(pair, comment)
            save(Saved(text.trim() + "\n", passphrase?.takeIf { pair.isEncrypted }, public))
            public
        } finally {
            pair.dispose()
        }
    }

    /** Removes the key from this device. */
    suspend fun forget() = mutex.withLock {
        store.remove(KEY)
        _publicKey.value = null
        loaded = true
    }

    /** Adds the key to [jsch] for a session; false when there's none. */
    internal suspend fun addTo(jsch: JSch): Boolean {
        val saved = mutex.withLock { read() } ?: return false
        jsch.addIdentity("luna", saved.key.toByteArray(Charsets.UTF_8), null, saved.passphrase?.toByteArray(Charsets.UTF_8))
        return true
    }

    private suspend fun save(saved: Saved) = mutex.withLock {
        store.put(KEY, HermesJson.encodeToString(Saved.serializer(), saved))
        _publicKey.value = saved.public
        loaded = true
    }

    private suspend fun read(): Saved? {
        val saved = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(Saved.serializer(), it) }.getOrNull() }
        if (!loaded) {
            _publicKey.value = saved?.public
            loaded = true
        }
        return saved
    }

    private fun publicLine(pair: KeyPair, comment: String): String {
        val blob = pair.publicKeyBlob ?: throw SshKeyException(SshKeyProblem.Unsupported)
        return "${sshKeyType(blob)} ${Base64.getEncoder().encodeToString(blob)} $comment"
    }

    companion object {
        private const val KEY = "transports4.ssh.identity"
        const val DEFAULT_COMMENT = "luna"
    }
}

/** The key type named at the start of an SSH public key blob (`ssh-ed25519`, `ecdsa-sha2-nistp256`…). */
fun sshKeyType(blob: ByteArray): String {
    if (blob.size < 4) return "unknown"
    val n = ((blob[0].toInt() and 0xff) shl 24) or ((blob[1].toInt() and 0xff) shl 16) or ((blob[2].toInt() and 0xff) shl 8) or (blob[3].toInt() and 0xff)
    if (n <= 0 || n > blob.size - 4) return "unknown"
    return String(blob, 4, n, Charsets.US_ASCII)
}

/** A host key as known_hosts writes it: `<type> <base64>`. */
fun sshHostKeyLine(blob: ByteArray): String = "${sshKeyType(blob)} ${Base64.getEncoder().encodeToString(blob)}"

/** OpenSSH's fingerprint of a key line (`SHA256:<base64, no padding>`), as `ssh-keygen -lf` prints it. */
fun sshFingerprint(keyLine: String): String {
    val blob = runCatching { Base64.getDecoder().decode(keyLine.trim().split(Regex("\\s+")).getOrNull(1).orEmpty()) }.getOrNull()
        ?: return keyLine
    val digest = MessageDigest.getInstance("SHA-256").digest(blob)
    return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
}
