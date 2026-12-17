package dev.hermeskotlin.ui.skilltools

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.capabilities.McpServer
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The chat menu's quick switches: the profile's toolsets and MCP servers, each flipped at once and back on failure. */
data class ToolsQuickState(
    val toolsets: List<Toolset>? = null,
    val servers: List<McpServer>? = null,
    val loadError: AdminNotice? = null,
)

class ToolsQuickViewModel(private val caps: CapabilitiesApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(ToolsQuickState())
    val state: StateFlow<ToolsQuickState> = _state.asStateFlow()

    override fun reset() {
        _state.value = ToolsQuickState()
    }

    override fun refresh() {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            val toolsets = async { caps.toolsets(url, p) }
            val servers = async { caps.mcpServers(url, p) }
            val t = toolsets.await()
            val s = servers.await()
            if (gateway != url || profile != p) return@launch
            val error = listOf(t, s).firstOrNull { it !is ApiResult.Success }?.let { failure(it) }
            _state.update {
                it.copy(
                    toolsets = (t as? ApiResult.Success)?.value ?: it.toolsets,
                    servers = (s as? ApiResult.Success)?.value ?: it.servers,
                    loadError = error.takeIf { t !is ApiResult.Success && s !is ApiResult.Success },
                )
            }
        }
    }

    fun setToolset(toolset: Toolset, on: Boolean) = flip(
        apply = { s, v -> s.copy(toolsets = s.toolsets?.map { if (it.name == toolset.name) it.copy(enabled = v) else it }) },
        on = on,
        label = toolset.label,
    ) { url, p -> caps.setToolsetEnabled(url, p, toolset.name, on) }

    fun setServer(server: McpServer, on: Boolean) = flip(
        apply = { s, v -> s.copy(servers = s.servers?.map { if (it.name == server.name) it.copy(enabled = v) else it }) },
        on = on,
        label = server.name,
    ) { url, p -> caps.setMcpServerEnabled(url, p, server.name, on) }

    private fun flip(apply: (ToolsQuickState, Boolean) -> ToolsQuickState, on: Boolean, label: String, call: suspend (dev.hermeskotlin.core.gateway.GatewayUrl, String?) -> ApiResult<Unit>) {
        val url = gateway ?: return
        val p = profile
        _state.update { apply(it, on) }
        viewModelScope.launch {
            val result = call(url, p)
            if (gateway != url || profile != p) return@launch
            if (result !is ApiResult.Success) {
                _state.update { apply(it, !on) }
                val why = failure(result)
                notify(AdminNotice(res = if (on) Res.string.st3_quick_on_failed else Res.string.st3_quick_off_failed, args = listOf(label, why?.raw.orEmpty()), error = true))
            }
        }
    }
}
