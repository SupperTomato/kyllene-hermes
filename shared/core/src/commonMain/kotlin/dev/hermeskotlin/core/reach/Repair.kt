package dev.hermeskotlin.core.reach

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.gateway.CheckNote
import dev.hermeskotlin.core.gateway.CheckStage
import dev.hermeskotlin.core.gateway.ConnectionReport
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.ProbeResult
import dev.hermeskotlin.core.gateway.StageResult
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The repair wizard's steps; it opens at the one the failure points to. */
enum class ReachRepairStep { Network, Certificate, Access, SignIn, Address, Done }

/**
 * Where to start repairing, from the connection check's [report]: the network route (nothing answered, or Android 17
 * held the local network back), the certificate, a proxy or Cloudflare Access in the way, the sign-in, or the
 * address itself (something answered that isn't Hermes). [Done] when every stage passed.
 */
fun reachRepairStep(report: ConnectionReport): ReachRepairStep {
    val stage = report.failedStage ?: return ReachRepairStep.Done
    val failed = report.results[stage] as? StageResult.Failed ?: return ReachRepairStep.Done
    return when (failed.problem.kind) {
        CheckNote.Kind.CertUntrusted, CheckNote.Kind.CertChanged, CheckNote.Kind.ServerCertRequired, CheckNote.Kind.ChatCertRequired ->
            ReachRepairStep.Certificate
        CheckNote.Kind.AccessBlocked, CheckNote.Kind.AccessTokenRefused, CheckNote.Kind.PangolinTokenRefused,
        CheckNote.Kind.ChatLoginRedirect, CheckNote.Kind.ChatGuarded ->
            ReachRepairStep.Access
        // A redirect where Hermes should answer is a proxy's login page in the way (Authelia, Authentik…).
        CheckNote.Kind.NotHermesStatus -> if (failed.problem.args.getOrNull(1)?.toIntOrNull() in 300..399) ReachRepairStep.Access else ReachRepairStep.Address
        CheckNote.Kind.NotHermes, CheckNote.Kind.NoChatEndpoint -> ReachRepairStep.Address
        else -> when (stage) {
            CheckStage.Server -> ReachRepairStep.Network
            CheckStage.SignIn -> ReachRepairStep.SignIn
            CheckStage.Live -> if (failed.problem.kind == CheckNote.Kind.TicketExpired || failed.problem.kind == CheckNote.Kind.TicketRejected) {
                ReachRepairStep.SignIn
            } else ReachRepairStep.Network
        }
    }
}

/** How trying a new home-network address went. */
enum class ReachRepairOutcome {
    /** It answered, was saved, and the live connection came up through it. */
    Saved,

    /** It answered, but the live connection didn't come up: the old address was put back. */
    RolledBack,

    /** It didn't answer as a Hermes dashboard: nothing was saved. */
    NotAnswering,
}

/**
 * The repair wizard's edit-test-save step for a gateway's home-network address: [probe] the new one first and save
 * only what answered; reconnect through it and, if the live connection isn't up within [timeoutMillis], put the
 * old address back and reconnect again. The gateway's own address (its session and chats) is never changed here.
 */
class ReachHomeAddressRepair(
    private val probe: suspend (GatewayUrl) -> ProbeResult,
    private val setLocalUrl: suspend (String?) -> Unit,
    private val reconnect: suspend () -> Unit,
    private val state: StateFlow<ConnectionState>,
    private val timeoutMillis: Long = 20_000,
) {
    suspend fun apply(old: String?, new: String?): ReachRepairOutcome {
        val next = new?.trim()?.takeIf { it.isNotEmpty() }
        if (next != null) {
            val url = GatewayUrl.parseOrNull(next) ?: return ReachRepairOutcome.NotAnswering
            if (probe(url) !is ProbeResult.Reachable) return ReachRepairOutcome.NotAnswering
        }
        setLocalUrl(next)
        reconnect()
        val up = withTimeoutOrNull(timeoutMillis) {
            state.first { it is ConnectionState.Connected }
        } != null
        if (up) return ReachRepairOutcome.Saved
        setLocalUrl(old)
        reconnect()
        return ReachRepairOutcome.RolledBack
    }
}
