package dev.hermeskotlin.ui.skilltools

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.capabilities.CapabilitiesApi
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.SkillBundle
import dev.hermeskotlin.core.skilltools.SkillBundlesApi
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Skill bundles: the list, and making or removing one. */
data class BundlesState(
    val bundles: List<SkillBundle>? = null,
    val skills: List<String> = emptyList(),
    val loadError: AdminNotice? = null,
)

class SkillBundlesViewModel(private val api: SkillBundlesApi, private val caps: CapabilitiesApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(BundlesState())
    val state: StateFlow<BundlesState> = _state.asStateFlow()

    override fun reset() {
        _state.value = BundlesState()
    }

    override fun refresh() {
        load({ url, p -> api.list(url, p) }, onError = { e -> _state.update { it.copy(loadError = e) } }) { bundles ->
            _state.update { it.copy(bundles = bundles, loadError = null) }
        }
        val url = gateway ?: return
        val p = profile
        viewModelScope.launch {
            (caps.skills(url, p) as? ApiResult.Success)?.value?.let { skills ->
                if (gateway == url && profile == p) _state.update { it.copy(skills = skills.filter { s -> s.enabled }.map { s -> s.name }.sorted()) }
            }
        }
    }

    fun create(name: String, skills: List<String>, description: String, instruction: String) =
        act("create", { url, p -> api.create(url, p, name, skills, description, instruction) }) {
            notify(AdminNotice(res = Res.string.st3_bundle_created, args = listOf("/" + SkillBundlesApi.slugOf(name))))
            refresh()
        }

    fun delete(bundle: SkillBundle) = act("delete:${bundle.slug}", { url, p -> api.delete(url, p, bundle.name.ifBlank { bundle.slug }) }) {
        notify(AdminNotice(res = Res.string.st3_bundle_deleted, args = listOf("/" + bundle.slug)))
        refresh()
    }
}
