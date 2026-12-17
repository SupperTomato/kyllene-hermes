package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.memorybots.DocDiff
import dev.hermeskotlin.core.memorybots.DocRef
import dev.hermeskotlin.core.memorybots.DocVersion
import dev.hermeskotlin.core.memorybots.DocumentVersions
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.DiffView
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import dev.hermeskotlin.ui.components.localMoment
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** A save waiting for its review: from [base] (what was read) to [draft]. [conflict]: [base] is the gateway's newer text. */
data class DocReview(val base: String, val draft: String, val conflict: Boolean = false) {
    val diff: DocDiff by lazy { DocDiff.of(base, draft) }
}

/**
 * Saving an agent document the careful way, after cindl's document editor: edit, then review the exact line diff with
 * its counts, then save. Saving reads the document again first ([reread]); when it changed since it was read, nothing
 * is written: the draft stays and is reviewed again against the new text. What a save replaces is kept on this
 * device as a version ([versions]). [write] returns null when saved, else why not.
 */
@Stable
class DocSaveFlow(
    private val doc: () -> DocRef?,
    private val versions: DocumentVersions?,
    private val reread: suspend () -> String?,
    private val write: suspend (String) -> String?,
) {
    var review by mutableStateOf<DocReview?>(null)
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    /** Opens the review of [draft] over [base]; nothing to review when they're the same. */
    fun request(base: String, draft: String): Boolean {
        if (same(base, draft)) return false
        error = null
        review = DocReview(base, draft)
        return true
    }

    fun cancel() {
        review = null
    }

    /** Saves the reviewed draft; true when it was written. A conflict reopens the review against the newer text. */
    suspend fun confirm(): Boolean {
        val pending = review ?: return false
        busy = true
        try {
            val current = try {
                reread()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (current != null && !same(current, pending.base)) {
                review = DocReview(current, pending.draft, conflict = true)
                return false
            }
            doc()?.let { versions?.capture(it, current ?: pending.base) }
            val problem = write(pending.draft)
            if (problem != null) {
                error = problem
                review = null
                return false
            }
            review = null
            return true
        } finally {
            busy = false
        }
    }

    private fun same(a: String, b: String) = a.replace("\r\n", "\n").trimEnd() == b.replace("\r\n", "\n").trimEnd()
}

/** The document versions store, where the app's graph has one (a host test's partial graph may not). */
internal fun memoryBotsVersions(): DocumentVersions? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DocumentVersions>() }.getOrNull()

@Composable
internal fun rememberDocSaveFlow(doc: () -> DocRef?, reread: suspend () -> String?, write: suspend (String) -> String?): DocSaveFlow =
    remember { DocSaveFlow(doc, memoryBotsVersions(), reread, write) }

/** The review before a save: the counts, the changed lines with their numbers, and a note when it changed meanwhile. */
@Composable
internal fun DocReviewDialog(flow: DocSaveFlow, name: String, onSaved: () -> Unit = {}) {
    val review = flow.review
    val scope = rememberCoroutineScope()
    Dialog(
        visible = review != null,
        onDismissRequest = { if (!flow.busy) flow.cancel() },
        title = stringResource(if (review?.conflict == true) Res.string.mbots_review_conflict_title else Res.string.mbots_review_title, name),
        message = review?.let { r ->
            listOfNotNull(
                stringResource(Res.string.mbots_review_counts, r.diff.added, r.diff.removed),
                stringResource(Res.string.mbots_review_conflict_detail).takeIf { r.conflict },
            ).joinToString("\n\n")
        },
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = flow::cancel, variant = ButtonVariant.Ghost, size = ButtonSize.Small, enabled = !flow.busy)
            Button(
                stringResource(Res.string.mbots_review_save),
                onClick = { scope.launch { if (flow.confirm()) onSaved() } },
                size = ButtonSize.Small,
                loading = flow.busy,
            )
        },
    ) {
        review?.let { r ->
            Box(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                DiffView(r.diff.unified(name), title = name)
            }
        }
    }
}

/** A version's time, in this device's zone: `2026-12-17 09:41`. */
internal fun versionTime(millis: Long): String {
    val t = localMoment(millis)
    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${t.year}-${two(t.month)}-${two(t.day)} ${two(t.hour)}:${two(t.minute)}"
}

/**
 * The document's earlier versions kept on this device, newest first: each one's diff against [current] on a tap, and
 * Restore, which puts it back in the editor for a normal review and save (nothing is sent from here). Clear history
 * asks first. After clawket's document history sheet (AGPL; no code copied).
 */
@Composable
internal fun DocHistorySheet(visible: Boolean, doc: DocRef?, current: String, onRestore: (String) -> Unit, onDismiss: () -> Unit) {
    val versions = remember { memoryBotsVersions() }
    var list by remember { mutableStateOf<List<DocVersion>?>(null) }
    var open by remember { mutableStateOf<DocVersion?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(visible, doc) {
        open = null
        list = if (visible && doc != null) versions?.list(doc).orEmpty() else null
    }
    BottomSheet(visible = visible, onDismiss = onDismiss, onEscape = if (open != null) ({ open = null }) else null) {
        SheetHeader(stringResource(Res.string.mbots_history_title, doc?.label.orEmpty()), stringResource(Res.string.mbots_history_detail, DocumentVersions.MAX_VERSIONS))
        val shown = open
        val all = list
        when {
            all == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner() }
            all.isEmpty() -> Text(stringResource(Res.string.mbots_history_empty), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
            shown != null -> Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val diff = remember(shown, current) { DocDiff.of(current, shown.text) }
                Text(
                    stringResource(Res.string.mbots_history_vs_now, versionTime(shown.savedAt), diff.added, diff.removed),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textSecondary],
                )
                Box(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    if (diff.unchanged) Text(stringResource(Res.string.mbots_history_same), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    else DiffView(diff.unified(doc?.label ?: "document"), title = doc?.label ?: "")
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    Button(stringResource(Res.string.mbots_back), onClick = { open = null }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                    Button(stringResource(Res.string.mbots_history_restore), onClick = { onRestore(shown.text) }, size = ButtonSize.Small, enabled = !diff.unchanged)
                }
            }
            else -> {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(all) { version ->
                        val diff = remember(version, current) { DocDiff.of(current, version.text) }
                        Row(
                            Modifier.fillMaxWidth().clickable { open = version }.padding(horizontal = 18.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(versionTime(version.savedAt), style = Theme[typography][body], color = Theme[colors][text])
                                Text(version.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(80), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1)
                            }
                            Text(stringResource(Res.string.mbots_review_counts, diff.added, diff.removed), style = Theme[typography][caption], color = Theme[colors][textSecondary])
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End) {
                    Button(stringResource(Res.string.mbots_history_clear), onClick = { clearing = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                }
            }
        }
    }
    Dialog(
        visible = clearing,
        onDismissRequest = { clearing = false },
        title = stringResource(Res.string.mbots_history_clear),
        message = stringResource(Res.string.mbots_history_clear_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { clearing = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.mbots_history_clear), onClick = {
                clearing = false
                scope.launch {
                    doc?.let { versions?.clear(it) }
                    list = emptyList()
                }
            }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

/** The History button an editor shows beside its other actions. */
@Composable
internal fun DocHistoryButton(onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(Lucide.History, contentDescription = stringResource(Res.string.mbots_history_open), onClick = onClick, enabled = enabled)
}
