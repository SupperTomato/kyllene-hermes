package dev.hermeskotlin.ui.skilltools

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.McpRuntimeApi
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** MCP servers whose config the running gateway hasn't loaded, and the reload that loads it. */
data class McpReloadState(val pending: List<String> = emptyList(), val checked: Boolean = false)

class McpReloadViewModel(private val caps: CapabilitiesApi, private val runtime: McpRuntimeApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(McpReloadState())
    val state: StateFlow<McpReloadState> = _state.asStateFlow()

    override fun reset() {
        _state.value = McpReloadState()
    }

    /** Compares the config with what's loaded; quietly shows nothing when either can't be read. */
    override fun refresh() {
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            val configured = caps.mcpServers(url, p)
            val live = rpc { runtime.status(url, p) }
            if (gateway != url || profile != p) return@launch
            val pending = if (configured is ApiResult.Success && live is ApiResult.Success) {
                McpRuntimeApi.pending(configured.value.filter { it.plugin == null }.associate { it.name to it.enabled }, live.value)
            } else emptyList()
            _state.update { it.copy(pending = pending, checked = true) }
        }
    }

    /** Reloads after the user said yes in the app's dialog. */
    fun reload() {
        actRpc("reload", { url, _ -> runtime.reload(url, sessionId = null, confirmed = true) }) { result ->
            notify(
                when {
                    result.reloaded && result.unavailable.isEmpty() -> AdminNotice(res = Res.string.st3_mcp_reloaded)
                    result.reloaded -> AdminNotice(res = Res.string.st3_mcp_reloaded_some, args = listOf(result.unavailable.joinToString()), error = true)
                    else -> AdminNotice(raw = result.message ?: result.status, error = true)
                },
            )
            refresh()
        }
    }
}
