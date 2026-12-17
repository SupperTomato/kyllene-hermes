package dev.hermeskotlin.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.rpc.RpcException
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.gwadmin_not_on_gateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** A line under a page's header after something ran: the gateway's own words, or one of ours. */
data class AdminNotice(val raw: String? = null, val res: StringResource? = null, val args: List<Any> = emptyList(), val error: Boolean = false)

/**
 * What every gateway-admin page's view model shares: the gateway and profile it's bound to (answers that come in
 * after either changed are dropped), which action is running (one at a time, so a second tap doesn't send twice),
 * the notice the last one left, and an expired sign-in. Errors also go to the diagnostics log, redacted.
 */
abstract class AdminViewModel(private val diagnostics: DiagnosticsLog?) : ViewModel() {

    protected var gateway: GatewayUrl? = null
        private set
    protected var profile: String? = null
        private set

    private val _busy = MutableStateFlow<String?>(null)

    /** The key of the action running now, or null. */
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _notice = MutableStateFlow<AdminNotice?>(null)
    val notice: StateFlow<AdminNotice?> = _notice.asStateFlow()

    private val _sessionExpired = MutableStateFlow(false)
    val sessionExpired: StateFlow<Boolean> = _sessionExpired.asStateFlow()

    private var loadJob: Job? = null

    /** Binds to [gateway] and [profile]; another pair starts over from nothing. */
    fun bind(gateway: GatewayUrl, profile: String?) {
        if (this.gateway == gateway && this.profile == profile) return
        this.gateway = gateway
        this.profile = profile
        _busy.value = null
        _notice.value = null
        reset()
        refresh()
    }

    /** Lets go of the gateway: the page went away. The next [bind] starts over. */
    fun unbind() {
        gateway = null
        profile = null
        _busy.value = null
        reset()
    }

    /** Forgets what was shown for the last gateway or profile. */
    protected abstract fun reset()

    /** Reads the page again. */
    abstract fun refresh()

    fun dismissNotice() {
        _notice.value = null
    }

    fun consumeSessionExpired() {
        _sessionExpired.value = false
    }

    protected fun notify(notice: AdminNotice?) {
        _notice.value = notice
    }

    /**
     * Reads with [call] in place of the last read (a newer one cancels it); [onOk] runs only while still bound to
     * the same gateway and profile. A failure goes to [onError] as the words to show.
     */
    protected fun <T> load(call: suspend (GatewayUrl, String?) -> ApiResult<T>, onError: (AdminNotice) -> Unit, onOk: (T) -> Unit) {
        val url = gateway ?: return
        val p = profile
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val result = call(url, p)
            if (gateway != url || profile != p) return@launch
            when (result) {
                is ApiResult.Success -> onOk(result.value)
                else -> failure(result)?.let(onError)
            }
        }
    }

    /**
     * Runs a change named [key] unless one is running; [onOk] gets its answer while still bound to the same gateway
     * and profile, and may [notify]. A failure is noticed for the user.
     */
    protected fun <T> act(key: String, call: suspend (GatewayUrl, String?) -> ApiResult<T>, onOk: (T) -> Unit) {
        val url = gateway ?: return
        val p = profile
        if (_busy.value != null) return
        _busy.value = key
        _notice.value = null
        viewModelScope.launch {
            val result = try {
                call(url, p)
            } finally {
                if (_busy.value == key) _busy.value = null
            }
            if (gateway != url || profile != p) return@launch
            when (result) {
                is ApiResult.Success -> onOk(result.value)
                else -> failure(result)?.let(::notify)
            }
        }
    }

    /** As [act], for calls over the live connection, which throw [RpcException] when refused. */
    protected fun <T> actRpc(key: String, call: suspend (GatewayUrl, String?) -> T, onOk: (T) -> Unit) =
        act(key, { url, p -> rpc { call(url, p) } }, onOk)

    /** The notice for a failed [result]; null for an expired sign-in, which is raised for the screen instead. */
    protected fun failure(result: ApiResult<*>): AdminNotice? = when {
        result == ApiResult.SessionExpired -> null.also { _sessionExpired.value = true }
        result is ApiResult.Failed && (result.status == 404 || result.status == 405) && isRouteMissing(result.message) ->
            AdminNotice(res = Res.string.gwadmin_not_on_gateway, error = true)
        else -> AdminNotice(raw = result.errorMessage, error = true)
    }.also { notice -> notice?.raw?.let { diagnostics?.record("admin", "${this::class.simpleName}: $it") } }

    companion object {
        /** A 404 for the route itself rather than for a thing it looked up. */
        internal fun isRouteMissing(message: String): Boolean =
            message == "Not Found" || message == "HTTP 404" || message == "HTTP 405" || message.startsWith("No such API endpoint") ||
                message == "Method Not Allowed"

        /** [block]'s value as a result, an RPC refusal as a failure with the gateway's words. */
        suspend fun <T> rpc(block: suspend () -> T): ApiResult<T> = try {
            ApiResult.Success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: RpcException) {
            if (e.code == -32601) ApiResult.Failed(404, "Not Found") else ApiResult.Failed(e.code, e.message)
        } catch (e: Exception) {
            ApiResult.Unavailable(e.message ?: e::class.simpleName ?: "Failed")
        }
    }
}
