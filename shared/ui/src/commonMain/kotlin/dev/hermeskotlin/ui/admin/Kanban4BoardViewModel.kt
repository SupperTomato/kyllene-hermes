package dev.hermeskotlin.ui.admin

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.admin.KanbanBoards
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.kanban4.Kanban4Api
import dev.hermeskotlin.core.kanban4.Kanban4BoardView
import dev.hermeskotlin.core.kanban4.Kanban4Events
import dev.hermeskotlin.core.kanban4.Kanban4TaskDetail
import dev.hermeskotlin.core.kanban4.kanban4Changed
import dev.hermeskotlin.core.kanban4.kanban4Moved
import dev.hermeskotlin.core.kanban4.kanban4Slug
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the native Kanban board shows. */
data class Kanban4UiState(
    val boards: KanbanBoards? = null,
    /** The board looked at; null is the gateway's current one. */
    val board: String? = null,
    val view: Kanban4BoardView? = null,
    /** The lane shown on a narrow screen. */
    val lane: String = "ready",
    val loading: Boolean = false,
    val loadError: AdminNotice? = null,
    /** The task whose sheet is open, and what was read of it. */
    val open: String? = null,
    val detail: Kanban4TaskDetail? = null,
    /** The board's event socket is open: changes show as they happen. */
    val live: Boolean = false,
) {
    /** The board the calls name: the one picked, else the gateway's current one. */
    val shownBoard: String? get() = board ?: boards?.current
}

/**
 * The kanban plugin's board, natively (kshishtovsky's fork, upstream PRs #411/#432): its eight lanes, a task's sheet
 * (comments, events, runs, files), create, assign and move with the change shown at once and put back if the gateway
 * refuses it, the board's live event tail while it is open, and boards made, renamed and archived. Read only while the
 * page is open.
 */
class Kanban4BoardViewModel(
    private val api: Kanban4Api,
    private val events: Kanban4Events?,
    diagnostics: DiagnosticsLog?,
) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(Kanban4UiState())
    val state: StateFlow<Kanban4UiState> = _state.asStateFlow()

    private var quietRead: Job? = null

    override fun reset() {
        _state.value = Kanban4UiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.boards(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { boards ->
            _state.update { s -> s.copy(boards = boards, board = s.board?.takeIf { b -> boards.boards.any { it.slug == b && !it.archived } }) }
            readBoard(showLoading = true)
        }
    }

    fun pickBoard(slug: String) {
        _state.update { it.copy(board = slug, view = null, open = null, detail = null) }
        readBoard(showLoading = true)
    }

    fun pickLane(lane: String) = _state.update { it.copy(lane = lane) }

    /** Reads the board shown; a quiet read (after a change or an event) keeps what's on screen until it answers. */
    private fun readBoard(showLoading: Boolean) {
        val url = gateway ?: return
        val p = profile
        val board = _state.value.shownBoard
        if (showLoading) _state.update { it.copy(loading = true) }
        quietRead?.cancel()
        quietRead = viewModelScope.launch {
            val result = api.board(url, p, board)
            if (gateway != url || profile != p || _state.value.shownBoard != board) return@launch
            when (result) {
                is ApiResult.Success -> _state.update { it.copy(view = result.value, loading = false, loadError = null) }
                else -> {
                    val notice = failure(result)
                    _state.update { it.copy(loading = false, loadError = if (it.view == null) notice else it.loadError) }
                    if (_state.value.view != null) notice?.let(::notify)
                }
            }
        }
    }

    fun openTask(id: String) {
        _state.update { it.copy(open = id, detail = null) }
        readTask(id)
    }

    fun closeTask() = _state.update { it.copy(open = null, detail = null) }

    private fun readTask(id: String) {
        val url = gateway ?: return
        val p = profile
        val board = _state.value.shownBoard
        viewModelScope.launch {
            val result = api.task(url, p, board, id)
            if (gateway != url || profile != p || _state.value.open != id) return@launch
            when (result) {
                is ApiResult.Success -> _state.update { it.copy(detail = result.value) }
                else -> failure(result)?.let(::notify)
            }
        }
    }

    /** Moves [id] to [lane] on screen at once, then on the gateway; put back where it was if the gateway refuses. */
    fun move(id: String, lane: String) {
        val before = _state.value.view?.task(id) ?: return
        if (before.status == lane) return
        optimistic(
            id,
            show = { view -> kanban4Moved(view, id, lane) },
            undo = { view -> kanban4Moved(view, id, before.status) },
            call = { url, p, board -> api.move(url, p, board, id, lane) },
        )
    }

    /** Gives [id] to [assignee] (blank: nobody), shown at once. */
    fun assign(id: String, assignee: String) {
        val before = _state.value.view?.task(id) ?: return
        val who = assignee.trim().ifEmpty { null }
        optimistic(
            id,
            show = { view -> kanban4Changed(view, id) { it.copy(assignee = who) } },
            undo = { view -> kanban4Changed(view, id) { it.copy(assignee = before.assignee) } },
            call = { url, p, board -> api.assign(url, p, board, id, assignee) },
        )
    }

    private fun optimistic(
        id: String,
        show: (Kanban4BoardView) -> Kanban4BoardView,
        undo: (Kanban4BoardView) -> Kanban4BoardView,
        call: suspend (url: dev.hermeskotlin.core.gateway.GatewayUrl, profile: String?, board: String?) -> ApiResult<Unit>,
    ) {
        val url = gateway ?: return
        val p = profile
        val board = _state.value.shownBoard
        _state.update { s -> s.copy(view = s.view?.let(show), detail = s.detail?.let { d -> s.view?.let(show)?.task(id)?.let { d.copy(task = it) } ?: d }) }
        viewModelScope.launch {
            val result = call(url, p, board)
            if (gateway != url || profile != p || _state.value.shownBoard != board) return@launch
            if (result is ApiResult.Success) {
                readBoard(showLoading = false)
                if (_state.value.open == id) readTask(id)
            } else {
                _state.update { s -> s.copy(view = s.view?.let(undo), detail = s.detail?.let { d -> s.view?.let(undo)?.task(id)?.let { d.copy(task = it) } ?: d }) }
                failure(result)?.let(::notify)
            }
        }
    }

    fun comment(id: String, body: String) {
        if (body.isBlank()) return
        val board = _state.value.shownBoard
        act("comment", { url, p -> api.comment(url, p, board, id, body) }) { readTask(id) }
    }

    fun create(title: String, body: String, assignee: String) {
        if (title.isBlank()) return
        val board = _state.value.shownBoard
        act("create", { url, p -> api.create(url, p, board, title, body, assignee) }) { task ->
            task?.let { _state.update { s -> s.copy(lane = it.status) } }
            notify(AdminNotice(res = Res.string.files4_kanban_created))
            readBoard(showLoading = false)
        }
    }

    fun createBoard(name: String) {
        if (name.isBlank()) return
        val slug = kanban4Slug(name)
        act("board", { url, p -> api.createBoard(url, p, slug, name) }) {
            _state.update { it.copy(board = slug) }
            refresh()
        }
    }

    fun renameBoard(slug: String, name: String) {
        if (name.isBlank()) return
        act("board", { url, p -> api.renameBoard(url, p, slug, name) }) { refresh() }
    }

    fun archiveBoard(slug: String) = act("board", { url, p -> api.archiveBoard(url, p, slug) }) {
        _state.update { it.copy(board = null, view = null, open = null, detail = null) }
        refresh()
    }

    /**
     * Follows the shown board's event socket while the page is open (run from the page, so it ends with it): each batch
     * reads the board again (and the open task's sheet when the batch names it). A dropped socket is opened again
     * after a pause that grows to a minute; after [MAX_FAILURES] failures in a row it stays closed until the page is
     * opened again, and Refresh still works.
     */
    suspend fun follow() {
        val source = events ?: return
        var failures = 0
        while (failures < MAX_FAILURES) {
            val url = gateway
            val view = _state.value.view
            if (url == null || view == null) {
                delay(500)
                continue
            }
            val board = _state.value.shownBoard
            var cursor = view.latestEventId
            try {
                source.tail(url, profile, board, cursor).collect { batch ->
                    _state.update { it.copy(live = true) }
                    failures = 0
                    cursor = batch.cursor
                    if (_state.value.shownBoard != board) throw BoardChanged()
                    readBoard(showLoading = false)
                    _state.value.open?.takeIf { open -> batch.events.any { it.taskId == open } }?.let(::readTask)
                }
                failures++
            } catch (e: BoardChanged) {
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failures++
            }
            _state.update { it.copy(live = false) }
            if (failures > 0) delay((2_000L shl (failures - 1).coerceAtMost(5)).coerceAtMost(60_000))
        }
    }

    private class BoardChanged : Exception()

    companion object {
        const val MAX_FAILURES = 6
    }
}
