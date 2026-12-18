package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.reach.ReachStore
import dev.hermeskotlin.core.terminal.TerminalGateway
import dev.hermeskotlin.core.transport.relay.RelayConnector
import dev.hermeskotlin.core.transport.relay.RelayIdentity
import dev.hermeskotlin.core.transport.relay.RelayRefusedException
import dev.hermeskotlin.core.transport.relay.relayDecodeKey
import dev.hermeskotlin.core.transport.relay.relayFingerprint
import dev.hermeskotlin.core.transport.relay.relayParsePairing
import dev.hermeskotlin.core.transport.ssh.SshAuthException
import dev.hermeskotlin.core.transport.ssh.SshConnector
import dev.hermeskotlin.core.transport.ssh.SshHostKeyChangedException
import dev.hermeskotlin.core.transport.ssh.SshHostKeyUnknownException
import dev.hermeskotlin.core.transport.ssh.SshIdentity
import dev.hermeskotlin.core.transport.ssh.SshTunnel
import dev.hermeskotlin.core.transport.ssh.sshTerminalGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.module.Module
import org.koin.core.scope.Scope
import org.koin.dsl.module
import dev.hermeskotlin.core.transport.ssh.sshFingerprint as fingerprintOf

/** [Transports4Api] over the JVM's SSH (JSch), the relay link and the platform's tailnet node. */
class Transports4Jvm(
    private val identity: SshIdentity,
    private val connector: SshConnector,
    private val relayIdentity: RelayIdentity,
    private val relay: RelayConnector,
    private val gates: TransportGates,
    override val tailnet: TailnetNode,
) : Transports4Api {

    override val sshPublicKey: StateFlow<String?> get() = identity.publicKey
    override val status: StateFlow<Map<String, TransportGateStatus>> get() = gates.status

    override suspend fun loadSshKey(): String? = identity.load()
    override suspend fun generateSshKey(): String = identity.generate()
    override suspend fun importSshKey(text: String, passphrase: String?): String = identity.import(text, passphrase)
    override suspend fun forgetSshKey() = identity.forget()

    override suspend fun lookAtSshHostKey(ssh: TransportSsh): String? = connector.lookAtHostKey(ssh)

    override suspend fun checkSsh(ssh: TransportSsh): TransportCheck = sshCheck {
        connector.connect(ssh).disconnect()
    }

    override suspend fun checkSshTunnel(ssh: TransportSsh, target: Pair<String, Int>): TransportCheck = sshCheck {
        withContext(Dispatchers.IO) {
            SshTunnel(connector, ssh).use { tunnel -> tunnel.openStream(target.first, target.second).close() }
        }
    }

    private suspend fun sshCheck(block: suspend () -> Unit): TransportCheck = try {
        block()
        TransportCheck.Ok
    } catch (e: CancellationException) {
        throw e
    } catch (e: SshHostKeyUnknownException) {
        TransportCheck.HostKeyUnknown(e.seen)
    } catch (e: SshHostKeyChangedException) {
        TransportCheck.HostKeyChanged(e.pinned, e.seen)
    } catch (e: SshAuthException) {
        TransportCheck.KeyRefused(e.noKey)
    } catch (e: Exception) {
        TransportCheck.Failed(transportProblemText(e.cause?.takeIf { e.message.isNullOrBlank() } ?: e))
    }

    override fun sshFingerprint(keyLine: String): String = fingerprintOf(keyLine)

    override fun sshTerminalGateway(ssh: () -> TransportSsh?): TerminalGateway = sshTerminalGateway(connector, ssh)

    override fun parseRelayLink(link: String): TransportRelay? = relayParsePairing(link)

    override fun relayFingerprint(hostKey: String): String = relayDecodeKey(hostKey)?.let(::relayFingerprint) ?: "?"

    override suspend fun relayDeviceFingerprint(): String = relayFingerprint(relayIdentity.publicKey())

    override suspend fun checkRelay(gateway: String, relay: TransportRelay): TransportCheck = withContext(Dispatchers.IO) {
        try {
            this@Transports4Jvm.relay.link(gateway, relay).use { it.connect() }
            TransportCheck.Ok
        } catch (e: CancellationException) {
            throw e
        } catch (e: RelayRefusedException) {
            TransportCheck.RelayRefused(e.reason, e.message?.takeIf { it != e.reason.name })
        } catch (e: Exception) {
            TransportCheck.Failed(transportProblemText(e))
        }
    }
}

/**
 * The definitions both platforms share: the SSH key and connector, the relay identity and connector, the open
 * transports (made at start, so the gateway client finds them), the API for the settings pages, and the tailnet
 * node's controller. [tailnet] makes the platform's node, [model] names this device.
 */
internal fun transports4Definitions(model: String, tailnet: Scope.() -> TailnetNode): Module = module {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    single { SshIdentity(get()) }
    single { SshConnector(get()) }
    single { RelayIdentity(get()) }
    single {
        val reach = get<ReachStore>()
        RelayConnector(
            identity = get(),
            device = { "Luna on $model" },
            // The pairing code is spent once the host took this phone: it's no use again, so it isn't kept.
            spent = { gateway ->
                scope.launch {
                    reach.update(gateway) { s -> s.copy(transport = s.transport.copy(relay = s.transport.relay?.copy(token = null))) }
                }
            },
        )
    }
    single(createdAtStart = true) { TransportGates(get(), get()) }
    single<TailnetNode> { tailnet() }
    single<Transports4Api> { Transports4Jvm(get(), get(), get(), get(), get(), get()) }
    single(createdAtStart = true) {
        val gates = get<TransportGates>()
        TailnetController(get(), get(), get(), scope, model, onNetworkChange = gates::closeAll).also { it.start() }
    }
}
