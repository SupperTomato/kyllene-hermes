package dev.hermeskotlin.ui.journey

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.journey.JourneyApi
import dev.hermeskotlin.core.journey.JourneyChange
import dev.hermeskotlin.core.journey.JourneyGraph
import dev.hermeskotlin.core.journey.JourneyNode
import dev.hermeskotlin.core.journey.JourneyNodeDetail
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.getString

data class JourneyState(
    val graph: JourneyGraph? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * `/journey`: what the profile's agent has learned, newest first, read from the gateway on demand; a memory or
 * skill can be rewritten or deleted ([JourneyEdits]), after which the list is read again.
 */
class JourneyController(private val api: JourneyApi, private val scope: CoroutineScope) : JourneyEdits {

    private val _state = MutableStateFlow(JourneyState())
    val state: StateFlow<JourneyState> = _state.asStateFlow()

    private var gateway: GatewayUrl? = null
    private var profile: String? = null
    private var loadJob: Job? = null

    fun load(gateway: GatewayUrl, profile: String?) {
        if (gateway != this.gateway || profile != this.profile) _state.value = JourneyState()
        this.gateway = gateway
        this.profile = profile
        _state.update { it.copy(loading = true, error = null) }
        loadJob?.cancel()
        loadJob = scope.launch {
            when (val result = api.graph(gateway, profile)) {
                is ApiResult.Success -> _state.update { it.copy(graph = result.value, loading = false) }
                else -> _state.update { it.copy(loading = false, error = result.errorMessage ?: getString(Res.string.journey_error)) }
            }
        }
    }

    suspend fun detail(node: JourneyNode): JourneyNodeDetail? {
        val gateway = gateway ?: return null
        return (api.node(gateway, node.id, profile) as? ApiResult.Success)?.value
    }

    override suspend fun current(node: JourneyNode): String? = detail(node)?.content

    override val versionScope: Pair<GatewayUrl, String?>? get() = gateway?.let { it to profile }

    override suspend fun save(node: JourneyNode, content: String): JourneyEditOutcome =
        change { gateway, profile -> api.update(gateway, node.id, content, profile) }

    override suspend fun delete(node: JourneyNode): JourneyEditOutcome =
        change { gateway, profile -> api.delete(gateway, node.id, profile) }

    /** Runs [call] for the gateway and profile the list was read from, then reads the list again. */
    private suspend fun change(call: suspend (GatewayUrl, String?) -> ApiResult<JourneyChange>): JourneyEditOutcome {
        val gateway = gateway ?: return JourneyEditOutcome.Failed(getString(Res.string.journey_error))
        val profile = profile
        return when (val result = call(gateway, profile)) {
            is ApiResult.Success -> {
                if (this.gateway == gateway && this.profile == profile) load(gateway, profile)
                JourneyEditOutcome.Done(result.value.message?.takeIf { it.isNotBlank() })
            }
            else -> JourneyEditOutcome.Failed(result.errorMessage ?: getString(Res.string.journey_error))
        }
    }
}
