package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.capabilities.SkillsHubApi
import dev.hermeskotlin.core.capabilities.HubActionResult
import dev.hermeskotlin.core.skilltools.HubSkillUpdate
import dev.hermeskotlin.core.skilltools.SkillsExtrasApi
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The hub's update check: which installed hub skills have newer versions, then Update all on the user's yes. */
data class HubUpdatesState(
    val updates: List<HubSkillUpdate>? = null,
    val checking: Boolean = false,
    val loadError: AdminNotice? = null,
)

class HubUpdatesViewModel(private val extras: SkillsExtrasApi, private val hub: SkillsHubApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(HubUpdatesState())
    val state: StateFlow<HubUpdatesState> = _state.asStateFlow()

    var onUpdated: () -> Unit = {}

    override fun reset() {
        _state.value = HubUpdatesState()
    }

    /** Asks the hub (it reads every source, so it may take a while). */
    override fun refresh() {
        _state.update { it.copy(checking = true, loadError = null) }
        load({ url, p -> extras.hubUpdates(url, p) }, onError = { e -> _state.update { it.copy(checking = false, loadError = e) } }) { list ->
            _state.update { it.copy(updates = list, checking = false) }
        }
    }

    fun updateAll() {
        act("update", { url, p -> hub.updateAll(url, p) }) { result ->
            when (result) {
                is HubActionResult.Done -> {
                    notify(AdminNotice(res = Res.string.st3_updates_done))
                    _state.update { it.copy(updates = emptyList()) }
                    onUpdated()
                }
                is HubActionResult.StillRunning -> notify(AdminNotice(raw = result.lines.firstOrNull()))
                else -> notify(AdminNotice(raw = result.lines.lastOrNull { it.isNotBlank() }, res = Res.string.st3_updates_failed.takeIf { result.lines.isEmpty() }, error = true))
            }
        }
    }
}
