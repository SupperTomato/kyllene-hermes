package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.terminal.TerminalGateway
import kotlinx.coroutines.flow.StateFlow
import org.koin.core.module.Module

/** The last thing a gateway's transport did: carried a connection, or failed to, and why. */
data class TransportGateStatus(
    val kind: TransportKind,
    val ok: Boolean,
    val problem: String?,
    val atMillis: Long,
)

/** Why a pasted SSH key wasn't taken. */
enum class SshKeyProblem { NotAKey, Passphrase, Unsupported }

/** A key that couldn't be taken: [reason] says why in plain words (wrong passphrase, a kind this device can't use). */
class SshKeyException(val reason: SshKeyProblem, cause: Throwable? = null) : Exception(reason.name, cause)

/** Why the relay or the gateway host turned the phone away. */
enum class RelayRefusal {
    /** The gateway host isn't connected to the relay. */
    HostOffline,

    /** The host doesn't know this phone and no pairing code was given, or the code was used or ran out. */
    NotPaired,

    /** The host's key isn't the one paired with (the handshake failed). */
    WrongHost,

    /** The relay couldn't be reached. */
    Unreachable,
}

/** What a test of a transport found. */
sealed interface TransportCheck {
    data object Ok : TransportCheck

    /** The SSH host showed a key no one trusted yet. */
    data class HostKeyUnknown(val seen: String) : TransportCheck

    /** The SSH host showed another key than the trusted one: stopped before anything was sent. */
    data class HostKeyChanged(val pinned: String, val seen: String) : TransportCheck

    /** There's no SSH key on this device ([noKey]), or the host didn't take it. */
    data class KeyRefused(val noKey: Boolean) : TransportCheck

    data class RelayRefused(val reason: RelayRefusal, val detail: String?) : TransportCheck

    data class Failed(val message: String) : TransportCheck
}

/**
 * Ways in, for the settings pages: this device's SSH key, checking an SSH host, pairing with a relay, the SSH
 * terminal, and the tailnet node. Implemented on the JVM side (transport/Transports4Jvm.kt).
 */
interface Transports4Api {
    /** This device's SSH public key line, or null while it has none. */
    val sshPublicKey: StateFlow<String?>

    suspend fun loadSshKey(): String?
    suspend fun generateSshKey(): String

    /** Throws [SshKeyException]. */
    suspend fun importSshKey(text: String, passphrase: String?): String
    suspend fun forgetSshKey()

    /** The key [ssh]'s host shows, or null when it can't be reached. */
    suspend fun lookAtSshHostKey(ssh: TransportSsh): String?

    /** Connects to [ssh]'s host with this device's key and its trusted host key, and disconnects. */
    suspend fun checkSsh(ssh: TransportSsh): TransportCheck

    /** Also checks the gateway is reachable from the SSH host ([target] host and port). */
    suspend fun checkSshTunnel(ssh: TransportSsh, target: Pair<String, Int>): TransportCheck

    fun sshFingerprint(keyLine: String): String

    /** A terminal gateway whose host shell is a login shell over SSH to [ssh]'s host. */
    fun sshTerminalGateway(ssh: () -> TransportSsh?): TerminalGateway

    /** A pairing link (`luna-relay://pair?...`) as relay settings; null when it isn't one. */
    fun parseRelayLink(link: String): TransportRelay?

    /** The relay host key's fingerprint, as the host's agent shows it. */
    fun relayFingerprint(hostKey: String): String

    /** This phone's relay key fingerprint, as the host lists paired phones. */
    suspend fun relayDeviceFingerprint(): String

    /** Connects to [relay] for [gateway] and shakes hands; the pairing code is spent on success. */
    suspend fun checkRelay(gateway: String, relay: TransportRelay): TransportCheck

    /** How each gateway's transport last went, by its saved address. */
    val status: StateFlow<Map<String, TransportGateStatus>>

    /** This device's tailnet node ([NoTailnetNode] where there's none). */
    val tailnet: TailnetNode
}

/** The JVM side's Koin definitions for ways in (Transports4Jvm.kt). */
expect val transports4CoreModule: Module
