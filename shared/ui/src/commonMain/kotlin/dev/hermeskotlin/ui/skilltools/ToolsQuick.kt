package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.SlidersHorizontal
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform

/** Whether the chat menu's Tools & MCP sheet is open. */
class ToolsQuickPanel {
    var open by mutableStateOf(false)
}

@Composable
fun rememberToolsQuickPanel(): ToolsQuickPanel = remember { ToolsQuickPanel() }

/** Only where the app's graph has the Capabilities client (a host test's partial one has none). */
private fun quickToolsAvailable(): Boolean = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<CapabilitiesApi>() != null }.getOrDefault(false)

/** The chat menu's row: Tools & MCP. [dismiss] closes the menu first. */
@Composable
fun ToolsQuickMenuAction(panel: ToolsQuickPanel, dismiss: () -> Unit) {
    if (!remember { quickToolsAvailable() }) return
    SheetAction(stringResource(Res.string.st3_quick_menu), Lucide.SlidersHorizontal, {
        dismiss()
        panel.open = true
    })
}

/**
 * The chat's Tools & MCP sheet: the profile's toolsets and MCP servers, each with a switch that applies at once and
 * flips back if the gateway refuses. The switches are the profile's, so they hold for its other chats too.
 */
@Composable
fun ToolsQuickOverlay(panel: ToolsQuickPanel, gateway: GatewayUrl, profile: String?) {
    if (!panel.open || !remember { quickToolsAvailable() }) return
    val model: ToolsQuickViewModel = koinViewModel(key = "st3-quick-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) {
        model.unbind()
        model.bind(gateway, profile)
    }
    val state by model.state.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    BottomSheet(visible = panel.open, onDismiss = { panel.open = false }) {
        SheetHeader(stringResource(Res.string.st3_quick_title), stringResource(Res.string.st3_quick_detail))
        LunaHermesLook {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            AdminNoticeLine(notice)
            state.loadError?.let { AdminNoticeLine(it) }
            val toolsets = state.toolsets
            val servers = state.servers
            if (toolsets == null && servers == null && state.loadError == null) AdminLoading()
            toolsets?.let { list ->
                Section(stringResource(Res.string.st3_quick_toolsets)) {
                    list.forEachIndexed { i, t ->
                        if (i > 0) Divider()
                        SwitchRow(
                            t.label,
                            if (!t.configured) stringResource(Res.string.sessions_toolset_needs_setup) else t.description.lines().firstOrNull()?.ifBlank { null },
                            checked = t.enabled,
                            onCheckedChange = { on -> model.setToolset(t, on) },
                        )
                    }
                }
            }
            servers?.let { list ->
                Section(stringResource(Res.string.st3_quick_servers)) {
                    if (list.isEmpty()) AdminValueRow(stringResource(Res.string.sessions_no_mcp_servers), "")
                    list.forEachIndexed { i, s ->
                        if (i > 0) Divider()
                        SwitchRow(
                            s.name,
                            s.plugin?.let { stringResource(Res.string.sessions_mcp_set_by_plugin, it) } ?: s.target.ifBlank { null },
                            checked = s.enabled,
                            onCheckedChange = { on -> model.setServer(s, on) },
                            icon = Lucide.Plug,
                            enabled = s.plugin == null,
                        )
                    }
                }
                Text(stringResource(Res.string.st3_quick_mcp_hint), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
        }
    }
}
