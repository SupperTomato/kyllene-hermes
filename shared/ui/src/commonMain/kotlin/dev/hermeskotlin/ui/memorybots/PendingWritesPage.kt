package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.FileDiff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.memorybots.PendingListing
import dev.hermeskotlin.core.memorybots.PendingOrigin
import dev.hermeskotlin.core.memorybots.PendingSubsystem
import dev.hermeskotlin.core.memorybots.PendingWrite
import dev.hermeskotlin.core.memorybots.PendingWriteKind
import dev.hermeskotlin.core.memorybots.PendingWritesApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.chat.DiffView
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import dev.hermeskotlin.designsystem.label

data class PendingWritesState(
    /** Memory, then skills; null until read. */
    val listings: List<PendingListing>? = null,
    val loading: Boolean = false,
    val loadError: AdminNotice? = null,
    /** A skill write's diff being shown: its id and the gateway's diff text. */
    val diff: Pair<String, String>? = null,
) {
    val count: Int get() = listings.orEmpty().sumOf { it.items.size }
}

/**
 * The waiting-for-you list: memory and skill writes Hermes staged until someone approves them, read with the gateway's
 * own `/memory pending` and `/skills pending` and settled with `approve` or `reject` (each after a yes). Ported from
 * cedricziel/hermes-app's memory proposals.
 */
class PendingWritesViewModel(private val api: PendingWritesApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(PendingWritesState())
    val state: StateFlow<PendingWritesState> = _state.asStateFlow()

    override fun reset() {
        _state.value = PendingWritesState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ _, p -> rpc { api.listAll(p) } }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { listings ->
            _state.update { it.copy(listings = listings, loading = false) }
        }
    }

    fun approve(item: PendingWrite) = settle("approve:${item.id}", item.subsystem, item.id, approve = true)

    fun reject(item: PendingWrite) = settle("reject:${item.id}", item.subsystem, item.id, approve = false)

    fun approveAll(subsystem: PendingSubsystem) = settle("approve:all:${subsystem.command}", subsystem, "all", approve = true)

    fun rejectAll(subsystem: PendingSubsystem) = settle("reject:all:${subsystem.command}", subsystem, "all", approve = false)

    private fun settle(key: String, subsystem: PendingSubsystem, id: String, approve: Boolean) =
        actRpc(key, { _, p -> if (approve) api.approve(p, subsystem, id) else api.reject(p, subsystem, id) }) { outcome ->
            notify(AdminNotice(raw = outcome.text.ifBlank { null }, res = Res.string.mbots_pending_done.takeIf { outcome.text.isBlank() }, error = !outcome.ok))
            refresh()
        }

    fun showDiff(item: PendingWrite) = actRpc("diff:${item.id}", { _, p -> api.skillDiff(p, item.id).orEmpty() }) { text ->
        _state.update { it.copy(diff = item.id to text) }
    }

    fun closeDiff() = _state.update { it.copy(diff = null) }
}

/** How many writes wait, both queues together; null when it can't be told (not connected, an older gateway). */
suspend fun pendingWritesCount(api: PendingWritesApi, profile: String?): Int? =
    when (val r = AdminViewModel.rpc { api.listAll(profile) }) {
        is ApiResult.Success -> if (r.value.all { it.unsupported }) null else r.value.sumOf { it.items.size }
        else -> null
    }

@Composable
internal fun PendingWritesPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: PendingWritesViewModel = koinViewModel()) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    AdminScaffold(stringResource(Res.string.mbots_pending_title), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val listings = state.listings
        if (listings == null) {
            state.loadError?.let { AdminLoadError(it, model::refresh) } ?: AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        AdminHint(stringResource(Res.string.mbots_pending_intro))
        if (listings.all { it.unsupported }) {
            AdminHint(stringResource(Res.string.mbots_pending_unsupported))
            return@AdminScaffold
        }
        listings.forEachIndexed { index, listing ->
            val subsystem = PendingSubsystem.entries[index]
            val heading = stringResource(if (subsystem == PendingSubsystem.Memory) Res.string.mbots_pending_memory else Res.string.mbots_pending_skills)
            Section(heading) {
                when {
                    listing.unsupported -> AdminHint(stringResource(Res.string.mbots_pending_unsupported))
                    listing.gateOff -> AdminHint(stringResource(Res.string.mbots_pending_gate_off))
                    listing.items.isEmpty() -> AdminHint(stringResource(Res.string.mbots_pending_none))
                    else -> {
                        listing.items.forEach { item -> PendingWriteCard(item, busy, confirm, model) }
                        if (listing.items.size > 1) {
                            val count = listing.items.size
                            val approveAll = stringResource(Res.string.mbots_pending_approve_all)
                            val rejectAll = stringResource(Res.string.mbots_pending_reject_all)
                            val approveAllAsk = AdminAsk(approveAll, stringResource(Res.string.mbots_pending_approve_all_detail, count, heading), approveAll) { model.approveAll(subsystem) }
                            val rejectAllAsk = AdminAsk(rejectAll, stringResource(Res.string.mbots_pending_reject_all_detail, count, heading), rejectAll, destructive = true) { model.rejectAll(subsystem) }
                            AdminButtons {
                                Button(approveAll, onClick = { confirm.ask(approveAllAsk) }, size = ButtonSize.Small, leadingIcon = Lucide.Check, enabled = busy == null)
                                Button(rejectAll, onClick = { confirm.ask(rejectAllAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.X, enabled = busy == null)
                            }
                        }
                    }
                }
            }
        }
    }
    val diff = state.diff
    Dialog(
        visible = diff != null,
        onDismissRequest = model::closeDiff,
        title = stringResource(Res.string.mbots_pending_changes),
        actions = { Button(stringResource(Res.string.mbots_close), onClick = model::closeDiff, size = ButtonSize.Small, variant = ButtonVariant.Ghost) },
    ) {
        diff?.second?.let { shown ->
            val unified = shown.substringAfter("\n\n", shown)
            Box(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (unified.lines().any { it.startsWith("@@") || it.startsWith("+++") }) DiffView(unified, title = stringResource(Res.string.mbots_pending_changes))
                else Text(shown, style = Theme[typography][code], color = Theme[colors][textSecondary])
            }
        }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun PendingWriteCard(item: PendingWrite, busy: String?, confirm: AdminConfirmState, model: PendingWritesViewModel) {
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(shape).border(1.dp, Theme[colors][stroke], shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KindBadge(item.kind)
            Text(
                item.target ?: item.id,
                style = Theme[typography][label],
                color = Theme[colors][textSecondary],
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Text(
                stringResource(if (item.origin == PendingOrigin.Background) Res.string.mbots_pending_from_review else Res.string.mbots_pending_from_chat),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
            )
        }
        if (item.oldText == null && item.newText == null) {
            Text(item.summary, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], maxLines = 6)
        }
        item.oldText?.let { old ->
            Text(old, style = Theme[typography][bodySmall].copy(textDecoration = if (item.kind == PendingWriteKind.Remove || item.kind == PendingWriteKind.Replace) TextDecoration.LineThrough else null), color = Theme[colors][danger], maxLines = 8)
        }
        item.newText?.let { new -> Text(new, style = Theme[typography][bodySmall], color = Theme[colors][success], maxLines = 8) }
        val what = item.newText ?: item.oldText ?: item.summary
        val approve = stringResource(Res.string.mbots_pending_approve)
        val reject = stringResource(Res.string.mbots_pending_reject)
        val where = item.target ?: item.id
        val approveAsk = AdminAsk(approve, approveDetail(item, where, what), approve) { model.approve(item) }
        val rejectAsk = AdminAsk(reject, stringResource(Res.string.mbots_pending_reject_detail, where), reject, destructive = true) { model.reject(item) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (item.subsystem == PendingSubsystem.Skills) {
                Button(stringResource(Res.string.mbots_pending_show_changes), onClick = { model.showDiff(item) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.FileDiff, enabled = busy == null)
            }
            Button(reject, onClick = { confirm.ask(rejectAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = busy == null, loading = busy == "reject:${item.id}")
            Button(approve, onClick = { confirm.ask(approveAsk) }, size = ButtonSize.Small, enabled = busy == null, loading = busy == "approve:${item.id}")
        }
    }
}

@Composable
private fun approveDetail(item: PendingWrite, where: String, what: String): String {
    val shortWhat = what.lines().first().let { if (it.length > 160) it.take(160) + "…" else it }
    return when (item.kind) {
        PendingWriteKind.Add -> stringResource(Res.string.mbots_pending_approve_add, shortWhat, where)
        PendingWriteKind.Replace -> stringResource(Res.string.mbots_pending_approve_replace, where)
        PendingWriteKind.Remove -> stringResource(Res.string.mbots_pending_approve_remove, shortWhat, where)
        PendingWriteKind.Skill -> stringResource(Res.string.mbots_pending_approve_skill, item.summary.lines().first())
    }
}

@Composable
internal fun KindBadge(kind: PendingWriteKind) {
    val (words, tint) = when (kind) {
        PendingWriteKind.Add -> stringResource(Res.string.mbots_kind_add) to Theme[colors][success]
        PendingWriteKind.Replace -> stringResource(Res.string.mbots_kind_replace) to Theme[colors][warning]
        PendingWriteKind.Remove -> stringResource(Res.string.mbots_kind_remove) to Theme[colors][danger]
        PendingWriteKind.Skill -> stringResource(Res.string.mbots_kind_skill) to Theme[colors][accentText]
    }
    Text(
        words,
        style = Theme[typography][label],
        color = tint,
        modifier = Modifier.background(tint.copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
