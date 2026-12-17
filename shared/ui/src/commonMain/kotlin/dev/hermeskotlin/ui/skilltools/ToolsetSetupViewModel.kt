package dev.hermeskotlin.ui.skilltools

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.ToolsetConfig
import dev.hermeskotlin.core.skilltools.ToolsetModels
import dev.hermeskotlin.core.skilltools.ToolsetSetupApi
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Toolset setup: the providers, keys, models and install step of one toolset. */
data class ToolsetSetupState(
    val toolset: Toolset? = null,
    val config: ToolsetConfig? = null,
    val models: ToolsetModels? = null,
    val loadError: AdminNotice? = null,
    /** The install step's log while it runs, and after. */
    val postSetup: CuratorRun? = null,
)

class ToolsetSetupViewModel(private val api: ToolsetSetupApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(ToolsetSetupState())
    val state: StateFlow<ToolsetSetupState> = _state.asStateFlow()
    private var follower: Job? = null

    var onChanged: () -> Unit = {}

    fun open(toolset: Toolset) {
        follower?.cancel()
        _state.value = ToolsetSetupState(toolset = toolset)
        refresh()
    }

    override fun reset() {
        follower?.cancel()
        _state.value = ToolsetSetupState(toolset = _state.value.toolset)
    }

    override fun refresh() {
        val name = _state.value.toolset?.name ?: return
        load({ url, p -> api.config(url, p, name) }, onError = { e -> _state.update { it.copy(loadError = e) } }) { config ->
            _state.update { it.copy(config = config, loadError = null) }
            loadModels(config.activeProvider)
        }
    }

    private fun loadModels(provider: String?) {
        val url = gateway ?: return
        val p = profile
        val name = _state.value.toolset?.name ?: return
        viewModelScope.launch {
            val models = (api.models(url, p, name, provider) as? ApiResult.Success)?.value
            if (gateway == url && _state.value.toolset?.name == name) _state.update { it.copy(models = models?.takeIf { m -> m.hasModels }) }
        }
    }

    fun selectProvider(provider: String) {
        val name = _state.value.toolset?.name ?: return
        act("provider", { url, p -> api.selectProvider(url, p, name, provider) }) {
            notify(AdminNotice(res = Res.string.st3_setup_provider_done, args = listOf(provider)))
            refresh()
            onChanged()
        }
    }

    /** Sends the typed keys once; the form forgets them as it closes, and the gateway answers only set or not. */
    fun saveKeys(values: Map<String, String>) {
        val name = _state.value.toolset?.name ?: return
        val typed = values.filterValues { it.isNotBlank() }
        if (typed.isEmpty()) return
        act("keys", { url, p -> api.saveKeys(url, p, name, typed) }) { saved ->
            notify(AdminNotice(res = Res.string.st3_setup_keys_done, args = listOf(saved.saved.size)))
            refresh()
            onChanged()
        }
    }

    fun clearKey(key: String) = act("clear:$key", { url, p -> api.clearKey(url, p, key) }) {
        notify(AdminNotice(res = Res.string.st3_setup_key_cleared, args = listOf(key)))
        refresh()
        onChanged()
    }

    fun selectModel(model: String) {
        val name = _state.value.toolset?.name ?: return
        val provider = _state.value.models?.provider
        act("model", { url, p -> api.selectModel(url, p, name, model, provider) }) {
            _state.update { s -> s.copy(models = s.models?.copy(current = model)) }
            notify(AdminNotice(res = Res.string.st3_setup_model_done, args = listOf(model)))
        }
    }

    fun runPostSetup(key: String) {
        val name = _state.value.toolset?.name ?: return
        if (_state.value.postSetup?.running == true) return
        act("post", { url, p -> api.postSetup(url, p, name, key) }) { started ->
            if (!started.ok) return@act notify(AdminNotice(raw = started.error ?: started.message, error = true))
            _state.update { it.copy(postSetup = CuratorRun(running = true)) }
            followPostSetup(started.name.ifBlank { ToolsetSetupApi.POST_SETUP_ACTION })
        }
    }

    private fun followPostSetup(action: String) {
        val url = gateway ?: return
        val p = profile
        follower?.cancel()
        follower = viewModelScope.launch {
            var misses = 0
            repeat(MAX_POLLS) {
                delay(POLL_MS)
                when (val read = api.actionStatus(url, action, p, lines = 60)) {
                    is ApiResult.Success -> {
                        val st = read.value
                        _state.update { it.copy(postSetup = CuratorRun(running = st.running, lines = st.lines.filter { l -> l.isNotBlank() }.takeLast(8), failed = !st.running && !st.succeeded)) }
                        if (!st.running) {
                            notify(if (st.succeeded) AdminNotice(res = Res.string.st3_setup_post_done) else AdminNotice(res = Res.string.st3_setup_post_failed, error = true))
                            refresh()
                            onChanged()
                            return@launch
                        }
                    }
                    else -> if (++misses > 5) {
                        failure(read)?.let(::notify)
                        _state.update { it.copy(postSetup = it.postSetup?.copy(running = false)) }
                        return@launch
                    }
                }
            }
        }
    }

    private companion object {
        const val POLL_MS = 1_500L
        const val MAX_POLLS = 800
    }
}
