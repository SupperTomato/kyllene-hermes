package dev.hermeskotlin.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Search
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.ForeignPreview
import dev.hermeskotlin.core.admin.ForeignSession
import dev.hermeskotlin.core.admin.ForeignSessionsApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class ForeignImportUiState(
    /** `claude`, `codex`, or null for both. */
    val source: String? = null,
    val sessions: List<ForeignSession>? = null,
    val nextOffset: Int? = null,
    val unreadable: Int = 0,
    val loading: Boolean = false,
    val loadError: AdminNotice? = null,
    val query: String = "",
    /** The chat being previewed, and its tail once read. */
    val previewing: ForeignSession? = null,
    val preview: ForeignPreview? = null,
    /** The Hermes chat the last import made (or found), ready to open. */
    val imported: Pair<String, String>? = null,
) {
    val shown: List<ForeignSession> get() = ForeignSessionsApi.search(sessions.orEmpty(), query)
}

/** Claude Code and Codex chats on the gateway's machine: filter, search, preview, import, then open in the chat. */
class ForeignImportViewModel(private val api: ForeignSessionsApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(ForeignImportUiState())
    val state: StateFlow<ForeignImportUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = ForeignImportUiState()
    }

    override fun refresh() {
        val source = _state.value.source
        _state.update { it.copy(loading = true, loadError = null, sessions = null, nextOffset = null) }
        load({ url, p -> rpc { api.list(url, p, 0, PAGE, source) } }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { page ->
            if (_state.value.source != source) return@load
            _state.update { it.copy(loading = false, sessions = page.sessions, nextOffset = page.nextOffset, unreadable = page.unreadable) }
        }
    }

    fun pickSource(source: String?) {
        if (_state.value.source == source) return
        _state.update { it.copy(source = source) }
        refresh()
    }

    fun search(query: String) = _state.update { it.copy(query = query) }

    fun more() {
        val offset = _state.value.nextOffset ?: return
        val source = _state.value.source
        actRpc("more", { url, p -> api.list(url, p, offset, PAGE, source) }) { page ->
            if (_state.value.source != source) return@actRpc
            _state.update { it.copy(sessions = it.sessions.orEmpty() + page.sessions.filter { s -> it.sessions.orEmpty().none { o -> o.id == s.id } }, nextOffset = page.nextOffset, unreadable = it.unreadable + page.unreadable) }
        }
    }

    fun preview(session: ForeignSession) {
        _state.update { it.copy(previewing = session, preview = null) }
        actRpc("preview:${session.id}", { url, p -> api.preview(url, p, session.id) }) { preview ->
            if (_state.value.previewing?.id == session.id) _state.update { it.copy(preview = preview) }
        }
    }

    fun closePreview() = _state.update { it.copy(previewing = null, preview = null) }

    fun import(session: ForeignSession) = actRpc("import:${session.id}", { url, p -> api.import(url, p, session.id) }) { (id, already) ->
        if (id != null) _state.update { it.copy(imported = id to session.title) }
        notify(AdminNotice(res = if (already) Res.string.gwadmin_foreign_already else Res.string.gwadmin_foreign_imported, args = listOf(session.title)))
    }

    companion object {
        const val PAGE = 25
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ForeignImportPage(
    gateway: GatewayUrl,
    profile: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    /** Opens a Hermes chat by id and title; null where the app can't from here. */
    onOpenSession: ((String, String?) -> Unit)?,
    model: ForeignImportViewModel = koinViewModel(),
) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val search = rememberTextFieldState(state.query)
    LaunchedEffect(search) { snapshotFlow { search.text.toString() }.collect(model::search) }
    AdminScaffold(stringResource(Res.string.gwa3_import), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        AdminHint(stringResource(Res.string.gwadmin_foreign_intro))
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(Res.string.gwa3_import_all), selected = state.source == null, onClick = { model.pickSource(null) })
            Chip("Claude Code", selected = state.source == "claude", onClick = { model.pickSource("claude") })
            Chip("Codex", selected = state.source == "codex", onClick = { model.pickSource("codex") })
        }
        TextField(
            state = search,
            modifier = Modifier.fillMaxWidth(),
            placeholder = stringResource(Res.string.gwa3_import_search),
            leadingIcon = Lucide.Search,
            clearable = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        )
        AdminNoticeLine(notice)
        state.imported?.let { (id, title) ->
            if (onOpenSession != null) {
                AdminButtons {
                    Button(stringResource(Res.string.gwa3_import_open, title), onClick = { onOpenSession(id, title) }, size = ButtonSize.Small, leadingIcon = Lucide.MessagesSquare)
                }
            }
        }
        val sessions = state.sessions
        val error = state.loadError
        if (sessions == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        state.previewing?.let { session -> PreviewSection(session, state.preview, busy, confirm, model) }
        Section(stringResource(Res.string.gwa3_import_found)) {
            val shown = state.shown
            if (shown.isEmpty()) AdminHint(stringResource(Res.string.gwadmin_foreign_none))
            shown.forEachIndexed { i, session ->
                if (i > 0) Divider()
                val extra = listOfNotNull(sourceLabel(session.source), stringResource(Res.string.gwadmin_foreign_turns, session.turns), session.cwd).joinToString(" · ")
                AdminItemRow(title = session.title, detail = session.excerpt.lines().firstOrNull(), icon = Lucide.MessagesSquare, extra = extra) {
                    IconButton(Lucide.Eye, contentDescription = stringResource(Res.string.gwa3_import_preview, session.title), onClick = { model.preview(session) }, enabled = busy == null)
                    val import = stringResource(Res.string.gwadmin_foreign_import)
                    val ask = AdminAsk(import, stringResource(Res.string.gwadmin_foreign_import_detail, session.title, session.label), import) { model.import(session) }
                    IconButton(Lucide.Download, contentDescription = stringResource(Res.string.gwadmin_foreign_import_named, session.title), onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
            if (state.unreadable > 0) AdminHint(stringResource(Res.string.gwa3_import_unreadable, state.unreadable))
            if (state.nextOffset != null) {
                AdminButtons {
                    Button(stringResource(Res.string.gwa3_more), onClick = model::more, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = busy == null, loading = busy == "more")
                }
            }
        }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun sourceLabel(source: String): String? = when (source) {
    "claude" -> "Claude Code"
    "codex" -> "Codex"
    "" -> null
    else -> source
}

@Composable
private fun PreviewSection(session: ForeignSession, preview: ForeignPreview?, busy: String?, confirm: AdminConfirmState, model: ForeignImportViewModel) {
    Section(stringResource(Res.string.gwa3_import_preview_of, session.title)) {
        if (preview == null) {
            if (busy == "preview:${session.id}") AdminLoading()
        } else {
            preview.cwd?.let { AdminValueRow(stringResource(Res.string.gwa3_import_folder), it, mono = true) }
            if (preview.alreadyImported != null) AdminHint(stringResource(Res.string.gwa3_import_already_hint))
            if (preview.truncated) AdminHint(stringResource(Res.string.gwa3_import_tail, preview.turns.size, preview.total))
            preview.turns.forEach { turn ->
                Divider()
                AdminItemRow(
                    title = if (turn.role == "user") stringResource(Res.string.gwa3_import_you) else turn.role.replaceFirstChar { it.uppercase() },
                    detail = turn.content.take(600),
                    extraColor = Theme[colors][textTertiary],
                )
            }
        }
        AdminButtons {
            val import = stringResource(Res.string.gwadmin_foreign_import)
            val ask = AdminAsk(import, stringResource(Res.string.gwadmin_foreign_import_detail, session.title, session.label), import) { model.import(session) }
            Button(import, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, leadingIcon = Lucide.Download, enabled = busy == null, loading = busy == "import:${session.id}")
            Button(stringResource(Res.string.gwa3_close), onClick = model::closePreview, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
        }
    }
}
