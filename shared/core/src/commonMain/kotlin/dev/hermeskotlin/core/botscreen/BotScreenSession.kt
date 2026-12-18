package dev.hermeskotlin.core.botscreen

import dev.hermeskotlin.core.auth.sha256
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** How far the viewer has come. */
enum class BotScreenStage {
    /** Nothing is open. */
    Idle,

    /** The gateway was asked for a ticket, or the viewer is opening the stream. */
    Opening,

    /** The viewer shows the screen. */
    Connected,

    /** The viewer couldn't open it, or the stream dropped; [BotScreenState.problem] says which. */
    Failed,
}

/** What went wrong, as a kind the app words itself, with the gateway's own words where it gave any. */
data class BotScreenProblem(val kind: Kind, val detail: String? = null) {
    enum class Kind {
        /** The app isn't connected to the gateway, so the call never got there. */
        Unreachable,

        /** The gateway answered with an error; [detail] is its message. */
        Gateway,

        /** The gateway has no bot's screen at all (no `display.*`). */
        NoScreen,

        /** The viewer couldn't open the stream; [detail] is the page's reason code. */
        ViewerFailed,

        /** The stream closed. */
        Closed,

        /** Take over before the screen is open. */
        NotOpen,

        /** The gateway answered a take-over or hand-back without a lease: it didn't change hands. */
        Refused,
    }
}

/** What the app knows about one bot's screen. */
data class BotScreenState(
    /** The gateway's snapshot, or null before it answered. */
    val status: DisplayStatus? = null,
    /** Who holds the screen, as the gateway last said. */
    val lease: DisplayLease? = null,
    /** The id the gateway minted for this app; the lease is held in its name. */
    val viewerId: String? = null,
    /** The display stream's address with its single-use ticket, or null when nothing is open. */
    val streamUrl: String? = null,
    val stage: BotScreenStage = BotScreenStage.Idle,
    /** False when the gateway has no bot's screen at all. */
    val supported: Boolean = true,
    val problem: BotScreenProblem? = null,
    /** A take-over or hand-back is on its way to the gateway. */
    val busy: Boolean = false,
) {
    /** This app holds the screen: the lease names a human, by the hash of the viewer id the gateway minted for us. */
    val holding: Boolean get() = holdsTheScreen(lease, viewerId)
}

/**
 * Whether [lease] names the client with [viewerId]. The holder's id never leaves the gateway, only the first twelve
 * hex digits of its sha256 (`lease.public_view`), so a client that knows its own id can tell whether the lease is its.
 */
fun holdsTheScreen(lease: DisplayLease?, viewerId: String?): Boolean {
    if (lease == null || !lease.heldByHuman || viewerId == null) return false
    return lease.viewerHash == null || lease.viewerHash == botScreenViewerHash(viewerId)
}

/** The gateway's hash of a viewer id: the first twelve hex digits of its sha256. */
fun botScreenViewerHash(viewerId: String): String =
    sha256(viewerId.encodeToByteArray()).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }.take(12)

/**
 * A bot's screen and this app's hold on it (Giton22/kyllene PR #319, MIT; the hand-back on leaving from PR #321).
 *
 * The app holds no part of the picture: the viewer page draws the stream and sends what the user does, and the gateway
 * decides what reaches the screen (it drops a watcher's keyboard, pointer and clipboard). The app asks the gateway
 * where to open it, who holds it, and for the lease.
 *
 * Watching starts only when [open] or [start] is called (a tap); taking over is [takeOver] (another tap). A dropped
 * stream keeps the lease, since the user may be half-way through a sign-in, and [open] comes back with the same viewer
 * id to find it waiting. Leaving the screen ([leave]) hands it back to the bot. Nothing is recorded or kept: the state
 * lives in memory for as long as the pane is open.
 */
class BotScreenSession(
    /** The bot's profile name; null for the gateway's launch profile. */
    val profile: String?,
    private val connection: GatewayConnection,
    scope: CoroutineScope,
) {
    private val api = DisplayApi(connection)

    /** The session's own work, a child of [scope]: a session put away takes its watchers with it. */
    private val work = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    private val _state = MutableStateFlow(BotScreenState())
    val state: StateFlow<BotScreenState> = _state.asStateFlow()

    /** The opening in flight; closing calls it off, so a late ticket opens nothing. */
    private var opening: Job? = null

    /** Bumped each time the screen is put away: work answered afterwards is about a pane that's gone. */
    private var generation = 0

    init {
        work.launch {
            connection.events.collect { event ->
                if (!isAboutThisScreen(event)) return@collect
                val payload = event.payload as? JsonObject ?: return@collect
                when (event.type) {
                    "display.lease" -> (payload["lease"] as? JsonObject)?.toDisplayLease()?.let { lease ->
                        _state.update { it.copy(lease = lease, status = it.status?.copy(lease = lease)) }
                    }
                    "display.status" -> {
                        val status = payload.toDisplayStatus(profile.orEmpty())
                        _state.update { it.copy(status = status, lease = status.lease) }
                    }
                    "display.install.done" -> refresh()
                }
            }
        }
    }

    /** Reads the gateway's state of this bot's screen. */
    suspend fun refresh() {
        val mine = generation
        val status = ask { api.status(profile) }.getOrElse { return }
        if (mine != generation) return
        if (status == null) {
            _state.update { it.copy(supported = false, status = null, lease = null) }
            return
        }
        // A refresh says how the screen is, not whether the last attempt worked: a failure stays until one succeeds.
        _state.update { it.copy(supported = true, status = status, lease = status.lease) }
    }

    /** Starts the screen on the gateway host, then opens it. */
    suspend fun start() {
        val mine = generation
        _state.update { it.copy(stage = BotScreenStage.Opening, problem = null) }
        val status = ask { api.start(profile) }.getOrElse {
            _state.update { it.copy(stage = BotScreenStage.Failed) }
            return
        }
        if (mine != generation) return
        if (status == null) {
            _state.update { it.copy(supported = false, stage = BotScreenStage.Failed, problem = BotScreenProblem(BotScreenProblem.Kind.NoScreen)) }
            return
        }
        _state.update { it.copy(supported = true, status = status, lease = status.lease) }
        open()
    }

    /**
     * Opens the screen: a fresh single-use ticket and, the first time, the viewer id the lease is held in. An opening
     * in flight is called off and replaced.
     */
    fun open() {
        opening?.cancel()
        val mine = generation
        opening = work.launch { openNow(mine) }
    }

    /** The viewer shows the screen. */
    fun viewerConnected() {
        _state.update { it.copy(stage = BotScreenStage.Connected, problem = null) }
    }

    /** The viewer couldn't open the stream or it dropped ([reason] is the page's code). The ticket is spent. */
    fun viewerFailed(reason: String?) {
        _state.update { it.copy(stage = BotScreenStage.Failed, streamUrl = null, problem = BotScreenProblem(BotScreenProblem.Kind.ViewerFailed, reason)) }
    }

    /** The stream closed cleanly. */
    fun viewerClosed() {
        _state.update { it.copy(stage = BotScreenStage.Failed, streamUrl = null, problem = BotScreenProblem(BotScreenProblem.Kind.Closed)) }
    }

    /** Takes over: the user's taps and keys reach the bot's screen until they hand back. True when the gateway agreed. */
    suspend fun takeOver(): Boolean {
        val id = _state.value.viewerId
        if (id == null || _state.value.streamUrl == null) {
            _state.update { it.copy(problem = BotScreenProblem(BotScreenProblem.Kind.NotOpen)) }
            return false
        }
        _state.update { it.copy(busy = true) }
        val lease = ask { api.acquire(profile, id) }.getOrElse { _state.update { it.copy(busy = false) }; return false }
        _state.update { it.copy(busy = false, lease = lease ?: it.lease, problem = if (lease == null) BotScreenProblem(BotScreenProblem.Kind.Refused) else null) }
        return lease != null
    }

    /**
     * Hands the screen back to the bot. A refusal leaves the lease as it was: the gateway may still count this viewer
     * in control, and the app says so rather than the other way round.
     */
    suspend fun handBack(): Boolean {
        val id = _state.value.viewerId ?: return false
        _state.update { it.copy(busy = true) }
        val lease = ask { api.release(profile, id) }.getOrElse { _state.update { it.copy(busy = false) }; return false }
        _state.update { it.copy(busy = false, lease = lease ?: it.lease, problem = if (lease == null) BotScreenProblem(BotScreenProblem.Kind.Refused) else null) }
        return lease != null
    }

    /**
     * The user left the screen: it is handed back if this app held it (best effort; the gateway also hands it back when
     * the viewer closes cleanly) and the stream is put away.
     */
    suspend fun leave() {
        val held = _state.value.holding
        close()
        if (!held) return
        val id = _state.value.viewerId ?: return
        try {
            api.release(profile, id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort: the gateway also hands the screen back when the viewer closes cleanly.
        }
    }

    /** Puts the stream away without a word to the gateway: an opening in flight is called off. */
    fun close() {
        generation++
        opening?.cancel()
        opening = null
        _state.update { it.copy(stage = BotScreenStage.Idle, streamUrl = null, busy = false) }
    }

    /** The session is done with: its watchers stop, so a bot the user left asks the gateway nothing more. */
    fun dispose() {
        close()
        work.cancel()
    }

    private suspend fun openNow(mine: Int) {
        _state.update { it.copy(stage = BotScreenStage.Opening, problem = null, streamUrl = null) }
        val ticket = ask { api.observe(profile, _state.value.viewerId) }.getOrElse {
            if (mine == generation) _state.update { it.copy(stage = BotScreenStage.Failed) }
            return
        }
        if (mine != generation) return
        if (ticket == null) {
            _state.update { it.copy(stage = BotScreenStage.Failed, problem = BotScreenProblem(BotScreenProblem.Kind.NoScreen)) }
            return
        }
        // Where the socket actually is (the gateway's own-network address while on that network): the stream goes there.
        val at = (connection.state.value as? ConnectionState.Connected)?.reachedAt ?: run {
            _state.update { it.copy(stage = BotScreenStage.Failed, problem = BotScreenProblem(BotScreenProblem.Kind.Unreachable)) }
            return
        }
        val url = at.siblingSocketUrl(ticket.path) + "?display_ticket=" + ticket.ticket
        _state.update {
            it.copy(
                supported = true,
                status = ticket.status.takeIf { s -> s.profileKey.isNotEmpty() || s.running } ?: it.status,
                lease = ticket.status.lease,
                viewerId = ticket.viewerId,
                streamUrl = url,
                stage = BotScreenStage.Opening,
                problem = null,
            )
        }
    }

    /** Whether a `display.*` event is about this bot's screen: it names the profile's key, or none at all. */
    private fun isAboutThisScreen(event: GatewayEvent): Boolean {
        if (!event.type.startsWith("display.")) return false
        val named = ((event.payload as? JsonObject)?.get("profile_key") as? JsonPrimitive)?.contentOrNull ?: return true
        val mine = _state.value.status?.profileKey.orEmpty()
        return mine.isEmpty() || named == mine
    }

    /** Asks the gateway something; a call that failed leaves what the app knew and says why. */
    private suspend fun <T> ask(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val problem = when (e) {
            is GatewayUnreachable -> BotScreenProblem(BotScreenProblem.Kind.Unreachable)
            is RpcException -> BotScreenProblem(BotScreenProblem.Kind.Gateway, e.message)
            else -> BotScreenProblem(BotScreenProblem.Kind.Unreachable, e.message)
        }
        _state.update { it.copy(problem = problem) }
        Result.failure(e)
    }
}
