package dev.hermeskotlin.ui.magpie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.magpieErrors
import dev.hermeskotlin.core.magpie.magpieFetchedAt
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * One reply as a tab shows it: [value] once read, kept while it's read again ([loading]); the [error] when the last
 * read failed; the [notes] the reply itself lists (parts Magpie couldn't read); when it was [fetchedAt]. [retry]
 * reads it again.
 */
data class MagpieLoad<out T>(
    val value: T? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val notes: List<String> = emptyList(),
    val fetchedAt: String? = null,
    val retry: () -> Unit = {},
)

data class MagpieUiState(
    val tab: MagpieTab = MagpieTab.Overview,
    /** The tab last open in each group, which picking the group opens again. */
    val lastTab: Map<MagpieGroup, MagpieTab> = emptyMap(),
    /** Null until the gateway's plugin list is read (or when it can't be); false when it hasn't the plugin. */
    val installed: Boolean? = null,
    val sessionExpired: Boolean = false,
)

/**
 * The Magpie page: which tab is open, and every reply the tabs read, kept per route and query so a tab opened again
 * shows its numbers at once while they're read afresh. A reply is read when something first shows it, again on
 * [refresh] or [refreshAll], and never for a gateway it wasn't read from.
 */
class MagpieViewModel(private val api: MagpieApi) : ViewModel() {

    private val _state = MutableStateFlow(MagpieUiState())
    val state: StateFlow<MagpieUiState> = _state.asStateFlow()

    private var url: GatewayUrl? = null
    private var profile: String? = null
    private val entries = mutableMapOf<String, Entry>()
    private val shown = mutableMapOf<String, Int>()

    private class Entry(val route: String, val query: Map<String, String>) {
        val flow = MutableStateFlow(MagpieLoad<JsonObject>())
        var job: Job? = null
        var stale = true
    }

    fun bind(gateway: SavedGateway, profile: String?) {
        val next = gateway.gatewayUrl
        if (url == next && this.profile == profile) return
        url = next
        this.profile = profile
        entries.values.forEach { it.job?.cancel() }
        entries.clear()
        _state.update { MagpieUiState(tab = it.tab, lastTab = it.lastTab) }
        checkInstalled()
    }

    fun select(tab: MagpieTab) = _state.update { it.copy(tab = tab, lastTab = it.lastTab + (tab.group to tab)) }

    /** Opens [group] on the tab last open in it, or its first. */
    fun selectGroup(group: MagpieGroup) = select(_state.value.lastTab[group] ?: MagpieTab.of(group).first())

    /** Reads the gateway's plugin list: whether it has the Magpie page plugin. */
    fun checkInstalled() {
        val gateway = url ?: return
        val profile = profile
        viewModelScope.launch {
            when (val result = api.installed(gateway, profile)) {
                is ApiResult.Success -> _state.update { it.copy(installed = result.value) }
                ApiResult.SessionExpired -> _state.update { it.copy(sessionExpired = true) }
                // Unknown: the tabs say what went wrong with their own reads.
                else -> Unit
            }
        }
    }

    /** [route]'s reply with [query], as last read. [show] it to have it read. */
    fun reply(route: String, query: Map<String, String> = emptyMap()): StateFlow<MagpieLoad<JsonObject>> =
        entry(route, query).flow.asStateFlow()

    /** Something shows [route] now: read it if it hasn't been, or has been marked stale since. */
    fun show(route: String, query: Map<String, String> = emptyMap()) {
        val key = keyOf(route, query)
        shown[key] = (shown[key] ?: 0) + 1
        val entry = entry(route, query)
        if (entry.stale && entry.job?.isActive != true) fetch(entry)
    }

    /** What showed [route] is gone. */
    fun hide(route: String, query: Map<String, String> = emptyMap()) {
        val key = keyOf(route, query)
        val left = (shown[key] ?: 0) - 1
        if (left > 0) shown[key] = left else shown.remove(key)
    }

    /** Reads [route] again now. */
    fun refresh(route: String, query: Map<String, String> = emptyMap()) = fetch(entry(route, query))

    /** Reads again what's on screen now; the rest is read again when next shown. */
    fun refreshAll() {
        checkInstalled()
        entries.forEach { (key, entry) -> if ((shown[key] ?: 0) > 0) fetch(entry) else entry.stale = true }
    }

    /** A read not kept: details opened on demand (one request's trace, one library item). */
    suspend fun read(route: String, query: Map<String, String> = emptyMap()): ApiResult<JsonObject> {
        val gateway = url ?: return ApiResult.Unavailable("Not connected to a gateway.")
        return api.get(gateway, route, query, profile).also(::noteExpiry)
    }

    /** An action: [body] to [route] (`cards/use-reset`, `playground/chat`, `playground/speech`). */
    suspend fun post(route: String, body: JsonObject): ApiResult<JsonObject> {
        val gateway = url ?: return ApiResult.Unavailable("Not connected to a gateway.")
        return api.post(gateway, route, body, profile).also(::noteExpiry)
    }

    /** Clears the expiry flag once the screen has acted on it, so the next mount after signing in again isn't bounced. */
    fun consumeSessionExpired() = _state.update { it.copy(sessionExpired = false) }

    private fun noteExpiry(result: ApiResult<*>) {
        if (result == ApiResult.SessionExpired) _state.update { it.copy(sessionExpired = true) }
    }

    private fun entry(route: String, query: Map<String, String>): Entry =
        entries.getOrPut(keyOf(route, query)) { Entry(route, query) }

    private fun fetch(entry: Entry) {
        val gateway = url ?: return
        val profile = profile
        entry.job?.cancel()
        entry.stale = false
        entry.flow.update { it.copy(loading = true) }
        entry.job = viewModelScope.launch {
            val result = api.get(gateway, entry.route, entry.query, profile)
            noteExpiry(result)
            entry.flow.update { load ->
                when (result) {
                    is ApiResult.Success -> MagpieLoad(
                        value = result.value,
                        notes = result.value.magpieErrors,
                        fetchedAt = result.value.magpieFetchedAt,
                    )
                    // The last numbers stay up, with what went wrong.
                    else -> load.copy(loading = false, error = result.errorMessage ?: FALLBACK_ERROR)
                }
            }
        }
    }

    internal companion object {
        const val FALLBACK_ERROR = "Magpie didn't answer."

        fun keyOf(route: String, query: Map<String, String>): String =
            route.trim().trimStart('/') + query.entries.sortedBy { it.key }.joinToString("") { "&${it.key}=${it.value}" }
    }
}
