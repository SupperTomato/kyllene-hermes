package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.plugins.GenUiBoardLink
import dev.hermeskotlin.core.plugins.GenUiRevision
import dev.hermeskotlin.core.plugins.links
import dev.hermeskotlin.core.plugins.markdown
import dev.hermeskotlin.core.plugins.versions
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * A board's details (upstream #697): its revisions, each a Copy of that revision's Markdown, and the boards it links
 * to, each opening in the same card. Read when opened, from the board's own gateway and profile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GenUiBoardDetails(boardId: String, source: GenUiBoardSource, open: (String) -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val versions by produceState<ApiResult<List<GenUiRevision>>?>(null, retry) {
        value = null
        value = source.api.versions(source.gateway, source.profile, boardId)
    }
    val links by produceState<ApiResult<List<GenUiBoardLink>>?>(null, retry) {
        value = null
        value = source.api.links(source.gateway, source.profile, boardId)
    }
    val clipboard = LocalClipboard.current
    val notice = LocalNotice.current
    val scope = rememberCoroutineScope()
    val failure = stringResource(Res.string.chat_get_failed_named, "Markdown")
    val copied = stringResource(Res.string.port4_genui4_copied)
    var copying by remember { mutableStateOf(false) }
    fun copy(revision: Int?) {
        if (copying) return
        copying = true
        scope.launch {
            try {
                val response = source.api.markdown(source.gateway, source.profile, boardId, revision)
                ensureActive()
                if (response is ApiResult.Success) {
                    clipboard.setClipEntry(plainTextClipEntry(response.value))
                    notice(copied)
                } else notice(failure)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice(failure)
            } finally {
                copying = false
            }
        }
    }
    GenUiBoardDetailsView(versions, links, copying, onCopy = ::copy, onOpen = open, onRetry = { retry++ })
}

/** The details as drawn, from what was read ([versions] and [links] null while they load). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GenUiBoardDetailsView(
    versions: ApiResult<List<GenUiRevision>>?,
    links: ApiResult<List<GenUiBoardLink>>?,
    copying: Boolean,
    onCopy: (Int?) -> Unit,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val history = (versions as? ApiResult.Success)?.value
        Text(stringResource(Res.string.port4_genui4_markdown), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                versions == null -> Spinner()
                history == null -> Unit
                // A board never updated has no history: its current Markdown is the only one.
                history.isEmpty() -> Button(
                    stringResource(Res.string.port4_genui4_copy_markdown), { onCopy(null) },
                    enabled = !copying, variant = ButtonVariant.Secondary, size = ButtonSize.Small, leadingIcon = Lucide.Copy,
                )
                else -> history.forEach { revision ->
                    Button(
                        if (revision.current) stringResource(Res.string.port4_genui4_copy_current, revision.version)
                        else stringResource(Res.string.port4_genui4_copy_revision, revision.version),
                        { onCopy(revision.version) },
                        enabled = !copying, variant = ButtonVariant.Secondary, size = ButtonSize.Small,
                        leadingIcon = if (revision.current) Lucide.Copy else null,
                    )
                }
            }
        }
        val linked = (links as? ApiResult.Success)?.value.orEmpty()
        if (linked.isNotEmpty()) {
            Text(stringResource(Res.string.port4_genui4_linked), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                linked.forEach { link ->
                    Button(
                        link.note?.takeIf { it.isNotBlank() } ?: link.id, { onOpen(link.id) },
                        variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.Link,
                    )
                }
            }
        }
        if ((versions != null && versions !is ApiResult.Success) || (links != null && links !is ApiResult.Success)) {
            Text(stringResource(Res.string.port4_genui4_details_failed), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            Button(stringResource(Res.string.app_try_again), onRetry, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        }
    }
}
