package dev.hermeskotlin.core.transport.ssh

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UserInfo
import dev.hermeskotlin.core.transport.TransportRuntime
import dev.hermeskotlin.core.transport.TransportSocket
import dev.hermeskotlin.core.transport.TransportSsh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** The host showed a key no one trusted yet: [seen] is it, for the user to compare and trust. */
class SshHostKeyUnknownException(val seen: String) : IOException("This SSH host's key isn't trusted yet")

/**
 * The host showed another key than the one trusted for it: the connection stopped before anything was sent. It may
 * be a reinstalled host or someone in between; only the user can tell, and only they can trust [seen].
 */
class SshHostKeyChangedException(val pinned: String, val seen: String) :
    IOException("The SSH host's key changed: it isn't the one trusted for it")

/** The host turned this device's key away (not in its authorized_keys), or there is no key on this device. */
class SshAuthException(val noKey: Boolean, cause: Throwable? = null) :
    IOException(if (noKey) "There's no SSH key on this device" else "The SSH host didn't take this device's key", cause)

/**
 * Opens SSH sessions with this device's key, to hosts whose key the user trusted. One way in: the key (no
 * passwords are kept). The host's key is checked against [TransportSsh.hostKey] alone: none trusted yet or a
 * different one, the connection stops at the key exchange, before this device's key is offered.
 */
class SshConnector(private val identity: SshIdentity) {

    /** A connected session to [ssh]'s host, or [SshHostKeyUnknownException], [SshHostKeyChangedException], [SshAuthException], an IOException. */
    suspend fun connect(ssh: TransportSsh, timeoutMs: Int = CONNECT_TIMEOUT_MS): Session = withContext(Dispatchers.IO) {
        val jsch = JSch()
        if (!identity.addTo(jsch)) throw SshAuthException(noKey = true)
        val repo = PinnedHostKeys(ssh.hostKey)
        val session = session(jsch, ssh, repo)
        try {
            session.connect(timeoutMs)
            session
        } catch (e: JSchException) {
            session.disconnect()
            throw translate(e, repo, ssh.hostKey)
        }
    }

    /** The key [ssh]'s host shows, read at the key exchange (nothing is sent after it); null when it can't be reached. */
    suspend fun lookAtHostKey(ssh: TransportSsh, timeoutMs: Int = CONNECT_TIMEOUT_MS): String? = withContext(Dispatchers.IO) {
        val repo = PinnedHostKeys(pinned = null)
        val session = session(JSch(), ssh.copy(hostKey = null), repo)
        try {
            session.connect(timeoutMs)
        } catch (_: JSchException) {
            // Expected: an unknown key stops it right after the exchange.
        } finally {
            session.disconnect()
        }
        repo.seen
    }

    private fun session(jsch: JSch, ssh: TransportSsh, repo: PinnedHostKeys): Session {
        jsch.hostKeyRepository = repo
        val session = jsch.getSession(ssh.user, ssh.host, ssh.port)
        session.setConfig("StrictHostKeyChecking", "yes")
        session.setConfig("PreferredAuthentications", "publickey")
        session.setConfig("HashKnownHosts", "no")
        // With a trusted key, only its type is asked for, so a host with several keys can't show another one.
        ssh.hostKey?.let { pinned -> pinned.substringBefore(' ').takeIf { it.isNotBlank() }?.let { session.setConfig("server_host_key", it) } }
        session.serverAliveInterval = KEEPALIVE_MS
        session.serverAliveCountMax = 3
        session.userInfo = NoPrompts
        session.setSocketFactory(TailnetAwareSockets)
        return session
    }

    private fun translate(e: JSchException, repo: PinnedHostKeys, pinned: String?): IOException {
        val seen = repo.seen
        val message = e.message.orEmpty()
        return when {
            seen != null && pinned != null && repo.result == HostKeyRepository.CHANGED -> SshHostKeyChangedException(pinned, seen)
            seen != null && repo.result == HostKeyRepository.NOT_INCLUDED -> SshHostKeyUnknownException(seen)
            message.contains("Auth fail", ignoreCase = true) || message.contains("Auth cancel", ignoreCase = true) -> SshAuthException(noKey = false, e)
            // The host has no key of the trusted type any more: as good as a changed key.
            pinned != null && message.contains("Algorithm negotiation fail", ignoreCase = true) && message.contains("server_host_key") ->
                SshHostKeyChangedException(pinned, seen ?: "")
            else -> IOException(e.cause?.message ?: message.ifBlank { "SSH connection failed" }, e)
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val KEEPALIVE_MS = 30_000
    }
}

/** Takes the one trusted key and nothing else; remembers what the host showed. */
private class PinnedHostKeys(private val pinned: String?) : HostKeyRepository {
    @Volatile var seen: String? = null
    @Volatile var result: Int = -1

    override fun check(host: String?, key: ByteArray): Int {
        val line = sshHostKeyLine(key)
        seen = line
        result = when {
            pinned == null -> HostKeyRepository.NOT_INCLUDED
            sameKey(pinned, line) -> HostKeyRepository.OK
            else -> HostKeyRepository.CHANGED
        }
        return result
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
    override fun remove(host: String?, type: String?) = Unit
    override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    override fun getKnownHostsRepositoryID(): String = "luna"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
}

/** Two key lines name the same key: type and base64 equal, whatever follows. */
fun sshSameKey(a: String, b: String): Boolean = sameKey(a, b)

private fun sameKey(a: String, b: String): Boolean {
    val x = a.trim().split(Regex("\\s+"))
    val y = b.trim().split(Regex("\\s+"))
    return x.size >= 2 && y.size >= 2 && x[0] == y[0] && x[1] == y[1]
}

/** Never answers a prompt: no passwords, no "trust this key?" (the user does that in the app, before connecting). */
private object NoPrompts : UserInfo {
    override fun getPassphrase(): String? = null
    override fun getPassword(): String? = null
    override fun promptPassword(message: String?): Boolean = false
    override fun promptPassphrase(message: String?): Boolean = false
    override fun promptYesNo(message: String?): Boolean = false
    override fun showMessage(message: String?) = Unit
}

/** SSH hosts on a tailnet go through the built-in tailnet node while it runs; everything else straight. */
private object TailnetAwareSockets : SocketFactory {
    override fun createSocket(host: String, port: Int): Socket {
        val socket = TransportSocket()
        val plan = TransportRuntime.tailnetPlan(host)
        if (plan != null) plan.door.enter(socket, host, port, 15_000) else socket.connectDirect(InetSocketAddress(host, port), 15_000)
        return socket
    }

    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
}
