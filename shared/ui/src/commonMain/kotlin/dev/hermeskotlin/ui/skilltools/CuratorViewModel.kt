package dev.hermeskotlin.ui.skilltools

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.CuratorApi
import dev.hermeskotlin.core.skilltools.CuratorStatus
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A curator pass the app started or found going: the tail of its log while it runs. */
data class CuratorRun(val running: Boolean, val lines: List<String> = emptyList(), val failed: Boolean = false)

data class CuratorUiState(
    val status: CuratorStatus? = null,
    /** `curator.consolidate`; null until read (or when the config couldn't be). */
    val consolidate: Boolean? = null,
    val run: CuratorRun? = null,
    val loadError: AdminNotice? = null,
    /** The gateway has no curator routes (an older Hermes): the card shows nothing. */
    val unsupported: Boolean = false,
)

/**
 * The skill curator's card: its state, pausing it, the AI merge pass, and a run now that the app follows until it
 * ends. Only one run at a time: Run now waits while one is going, whoever started it.
 */
class CuratorViewModel(private val api: CuratorApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(CuratorUiState())
    val state: StateFlow<CuratorUiState> = _state.asStateFlow()
    private var follower: Job? = null

    /**
     * A pass is being followed and its end not told yet: set when Run now starts one or a follower sees one running.
     * The follower that sees it end clears it, and only that one tells. Two followers can overlap (the quiet one from the
     * last refresh, still reading, when Run now starts another; on a multi-threaded dispatcher both carry on past a
     * cancel), so this is a compare-and-set, not a read of the state.
     */
    private val passOpen = MutableStateFlow(false)

    /** Called when a pass ended, so the skills list can be read again. */
    var onRunEnded: () -> Unit = {}

    override fun reset() {
        follower?.cancel()
        passOpen.value = false
        _state.value = CuratorUiState()
    }

    override fun refresh() {
        load({ url, p -> api.status(url, p) }, onError = { e ->
            _state.update { it.copy(loadError = e, unsupported = e.res == Res.string.gwadmin_not_on_gateway) }
        }) { status ->
            _state.update { it.copy(status = status, loadError = null, unsupported = false) }
            val url = gateway ?: return@load
            val p = profile
            viewModelScope.launch {
                val on = (api.consolidate(url, p) as? ApiResult.Success)?.value
                if (gateway == url && profile == p) _state.update { it.copy(consolidate = on) }
            }
            // A pass already going (started from Desktop or the CLI) is followed too.
            if (follower?.isActive != true) follow(quietIfNone = true)
        }
    }

    fun setPaused(paused: Boolean) = act("pause", { url, p -> api.setPaused(url, p, paused) }) {
        _state.update { s -> s.copy(status = s.status?.copy(paused = paused)) }
        notify(AdminNotice(res = if (paused) Res.string.st3_curator_paused_done else Res.string.st3_curator_resumed_done))
    }

    fun setConsolidate(on: Boolean) = act("consolidate", { url, p -> api.setConsolidate(url, p, on) }) {
        _state.update { it.copy(consolidate = on) }
        notify(AdminNotice(res = if (on) Res.string.st3_curator_merge_on_done else Res.string.st3_curator_merge_off_done))
    }

    /** Starts a pass unless one is going; then follows it. */
    fun runNow() {
        if (_state.value.run?.running == true) return
        act("run", { url, p -> api.run(url, p) }) { started ->
            if (!started.ok) {
                notify(AdminNotice(raw = started.error ?: started.message, error = true))
                return@act
            }
            passOpen.value = true
            _state.update { it.copy(run = CuratorRun(running = true)) }
            follow(quietIfNone = false)
        }
    }

    /** Polls the pass's action until it ends. [quietIfNone]: no pass known to the gateway is nothing to say. */
    private fun follow(quietIfNone: Boolean) {
        val url = gateway ?: return
        val p = profile
        follower?.cancel()
        follower = viewModelScope.launch {
            var polls = 0
            var misses = 0
            while (polls++ < MAX_POLLS) {
                val read = api.actionStatus(url, CuratorApi.RUN_ACTION, p, lines = 40)
                if (gateway != url || profile != p) return@launch
                when (read) {
                    is ApiResult.Success -> {
                        val st = read.value
                        if (st.running) {
                            passOpen.value = true
                            _state.update { it.copy(run = CuratorRun(running = true, lines = st.lines.tail())) }
                        } else {
                            // Told once per pass, by whichever follower sees the end first.
                            if (passOpen.compareAndSet(true, false)) {
                                refreshStatusOnly()
                                onRunEnded()
                                notify(
                                    if (st.succeeded) AdminNotice(res = Res.string.st3_curator_run_done)
                                    else AdminNotice(res = Res.string.st3_curator_run_failed, args = listOf(st.exitCode ?: -1), error = true),
                                )
                                // Last, so whoever watches the run sees the notice and the list read again with it.
                                _state.update { it.copy(run = CuratorRun(running = false, lines = st.lines.tail(), failed = !st.succeeded)) }
                            }
                            return@launch
                        }
                    }
                    is ApiResult.Failed -> {
                        // 404: no pass on record (never run since the gateway started).
                        if (read.status == 404) {
                            if (!quietIfNone) {
                                passOpen.value = false
                                _state.update { it.copy(run = null) }
                            }
                            return@launch
                        }
                        if (++misses > 3) return@launch
                    }
                    ApiResult.SessionExpired -> { failure(read); return@launch }
                    else -> if (++misses > 5) return@launch
                }
                delay(POLL_MS)
            }
        }
    }

    private fun refreshStatusOnly() {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            (api.status(url, p) as? ApiResult.Success)?.value?.let { st -> if (gateway == url) _state.update { it.copy(status = st) } }
        }
    }

    private fun List<String>.tail(): List<String> = filter { it.isNotBlank() }.takeLast(4)

    companion object {
        private const val POLL_MS = 2_000L

        /** A pass on a large library takes minutes; the app stops watching after half an hour, the gateway keeps going. */
        private const val MAX_POLLS = 900
    }
}
