package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * Above the MCP list: the servers the running gateway hasn't loaded as configured, with Reload. Shows nothing while
 * all match, or when the gateway can't say.
 */
@Composable
fun McpReloadBanner(gateway: SavedGateway, profile: String?, refreshKey: Any?) {
    val model: McpReloadViewModel = koinViewModel(key = "st3-mcp-reload-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) { model.bind(gateway.gatewayUrl, profile) }
    LaunchedEffect(refreshKey) { model.refresh() }
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    if (state.pending.isEmpty() && notice == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        if (state.pending.isNotEmpty()) {
            Section(stringResource(Res.string.st3_mcp_pending_title)) {
                AdminValueRow(
                    pluralStringResource(Res.plurals.st3_mcp_pending, state.pending.size, state.pending.size),
                    state.pending.joinToString(", "),
                )
                val ask = AdminAsk(stringResource(Res.string.st3_mcp_reload), stringResource(Res.string.st3_mcp_reload_ask, state.pending.joinToString(", ")), stringResource(Res.string.st3_mcp_reload)) { model.reload() }
                AdminButtons {
                    Button(stringResource(Res.string.st3_mcp_reload), onClick = { confirm.ask(ask) }, size = ButtonSize.Small, leadingIcon = Lucide.RefreshCw, loading = busy == "reload", enabled = busy == null)
                }
            }
        }
        notice?.let { Box(Modifier.padding(top = 6.dp)) { AdminNoticeLine(it) } }
    }
    AdminConfirmDialog(confirm)
}
