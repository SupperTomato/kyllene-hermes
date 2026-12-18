package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.reach.ReachRuntime
import dev.hermeskotlin.core.transport.relay.RelayConnector
import dev.hermeskotlin.core.transport.ssh.SshConnector
import dev.hermeskotlin.core.transport.ssh.SshTunnel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.Closeable

/**
 * The open transports, one per gateway that has one: built when its first connection asks, rebuilt when its
 * settings change, closed when it goes back to direct. [status] says how each last went, for its settings page and
 * the connection check.
 */
class TransportGates(
    private val ssh: SshConnector,
    private val relay: RelayConnector,
) : TransportGateLookup {
    private class Open(val choice: TransportChoice, val door: TransportDoor, val closer: Closeable)

    private val open = HashMap<String, Open>()
    private val _status = MutableStateFlow<Map<String, TransportGateStatus>>(emptyMap())
    val status: StateFlow<Map<String, TransportGateStatus>> = _status.asStateFlow()

    init {
        TransportRuntime.gates = this
        // A changed transport (or anything else of the gateway's) closes the old one; the next connection builds anew.
        ReachRuntime.onChanged { gateway -> forget(gateway) }
    }

    /** The door for [gateway]'s [choice], built the first time; null when it can't carry anything. */
    @Synchronized
    override fun door(gateway: String, choice: TransportChoice): TransportDoor? {
        open[gateway]?.let { if (it.choice == choice) return it.door }
        open.remove(gateway)?.let { runCatching { it.closer.close() } }
        val built = build(gateway, choice) ?: return null
        open[gateway] = built
        return built.door
    }

    private fun build(gateway: String, choice: TransportChoice): Open? {
        fun report(ok: Boolean, problem: Throwable? = null) = _status.update {
            it + (gateway to TransportGateStatus(choice.kind, ok, problem?.let(::transportProblemText), System.currentTimeMillis()))
        }
        return when (choice.kind) {
            TransportKind.Direct -> null
            TransportKind.Ssh -> {
                val settings = choice.ssh ?: return null
                val tunnel = SshTunnel(ssh, settings)
                val door = TransportLoopback("ssh", open = { host, port ->
                    val target = settings.target?.let(::transportParseTarget) ?: (host to port)
                    tunnel.openStream(target.first, target.second).also { report(true) }
                }, onFailure = { report(false, it) })
                // The tunnel's own connection goes to the SSH server's port, never through this gateway's way in.
                Open(choice, door) {
                    door.close()
                    tunnel.close()
                }
            }
            TransportKind.Relay -> {
                val pairing = choice.relay ?: return null
                val link = relay.link(gateway, pairing)
                val door = TransportLoopback("relay", open = { _, _ ->
                    link.openStream().also { report(true) }
                }, onFailure = { report(false, it) })
                Open(choice, door) {
                    door.close()
                    link.close()
                }
            }
        }
    }

    /** Closes [gateway]'s transport, if open. */
    @Synchronized
    fun forget(gateway: String) {
        open.remove(gateway)?.let { runCatching { it.closer.close() } }
    }

    /** Closes every transport (the network changed: tunnels made on the old one are dead). */
    @Synchronized
    fun closeAll() {
        open.values.forEach { runCatching { it.closer.close() } }
        open.clear()
        TransportDirectProbe.forget()
    }
}

/** The words a failure is shown with: its own message, or its kind when it has none. */
fun transportProblemText(problem: Throwable): String =
    problem.message?.takeIf { it.isNotBlank() } ?: problem::class.simpleName ?: "error"
