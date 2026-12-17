package dev.hermeskotlin.ui.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.composables.icons.lucide.FileJson
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.SaveOutcome
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.chat.transcriptFileName
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * The chat menu's Export as Hermes JSON: the gateway's own export of the session (`GET /api/sessions/{id}/export`),
 * every row with its compacted ones, which Hermes Desktop's and the dashboard's Import read back. Saved through the
 * desktop's Save dialog, or handed to the phone's share sheet, as the Markdown export is.
 */
@Composable
internal fun HermesJsonExportAction(
    sessionId: String?,
    title: String,
    viewModel: SessionsViewModel,
    dismiss: () -> Unit,
    onOutcome: (SaveOutcome?) -> Unit,
) {
    val id = sessionId ?: return
    val media = rememberMediaActions()
    val scope = rememberCoroutineScope()
    SheetAction(stringResource(Res.string.port2_export_hermes_json), Lucide.FileJson, {
        dismiss()
        scope.launch {
            when (val result = viewModel.exportHermesJson(id)) {
                is ApiResult.Success -> {
                    val name = hermesJsonFileName(title, id)
                    if (isDesktop) onOutcome(media.saveOutcome(result.value, name)) else media.share(result.value, name)
                }
                null -> Unit
                else -> onOutcome(SaveOutcome(getString(Res.string.port2_export_hermes_json_failed, result.reason()), saved = false))
            }
        }
    })
}

/** `my-title-1a2b3c4d.json`, beside the Markdown export's name. */
internal fun hermesJsonFileName(title: String, sessionId: String): String =
    transcriptFileName(title, sessionId).removeSuffix(".md") + ".json"

private fun ApiResult<*>.reason(): String = when (this) {
    is ApiResult.Failed -> message.ifBlank { "HTTP $status" }
    is ApiResult.Unavailable -> message
    ApiResult.SessionExpired, ApiResult.InvalidCredentials -> "sign in again"
    ApiResult.RateLimited -> "try again shortly"
    is ApiResult.Success -> ""
}
