package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import dev.hermeskotlin.core.apiserver.ApiServerAccess
import dev.hermeskotlin.core.apiserver.ApiServerChat
import dev.hermeskotlin.core.apiserver.ApiServerClient
import dev.hermeskotlin.core.apiserver.ApiServerEntry
import dev.hermeskotlin.core.apiserver.ApiServerJob
import dev.hermeskotlin.core.apiserver.ApiServerJobAction
import dev.hermeskotlin.core.apiserver.ApiServerProbe
import dev.hermeskotlin.core.apiserver.ApiServerSession
import dev.hermeskotlin.core.apiserver.ApiServerStore
import dev.hermeskotlin.core.apiserver.apiServerTransport
import dev.hermeskotlin.core.gateway.GatewayUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/*
 * endpoints4: what the API-server pages hold. The server's client and the store come from Koin when the app has one
 * (none in previews and Settings' tests, where the section isn't drawn).
 */

/** Which API server's page is open over the connect page, by its id; null for none. */
object ApiServerPages {
    private val _open = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> = _open.asStateFlow()

    fun open(id: String) {
        _open.value = id
    }

    fun close() {
        _open.value = null
    }
}

/** The app's API-server store and client, or null where there's no Koin (previews, some tests). */
internal class ApiServerDeps(val store: ApiServerStore, val client: ApiServerClient) {
    companion object {
        fun orNull(): ApiServerDeps? = runCatching {
            val koin = KoinPlatform.getKoinOrNull() ?: return@runCatching null
            val store = koin.getOrNull<ApiServerStore>() ?: return@runCatching null
            val client = koin.getOrNull<ApiServerClient>() ?: return@runCatching null
            ApiServerDeps(store, client)
        }.getOrNull()
    }
}

/** What adding an API server found wrong, for the form to word. */
sealed interface ApiServerFormProblem {
    data object NoKey : ApiServerFormProblem
    data class BadAddress(val detail: String) : ApiServerFormProblem
    data class Probe(val result: ApiServerProbe) : ApiServerFormProblem
}

/** The "Connect to an API server" form on the connect page, and the API servers already added. */
internal class ApiServerConnectModel(private val deps: ApiServerDeps, private val scope: CoroutineScope) {
    val address = TextFieldState()
    val key = TextFieldState()
    val name = TextFieldState()

    val entries: StateFlow<List<ApiServerEntry>> = deps.store.entries

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    private val _problem = MutableStateFlow<ApiServerFormProblem?>(null)
    val problem: StateFlow<ApiServerFormProblem?> = _problem.asStateFlow()

    private var job: Job? = null

    init {
        scope.launch { deps.store.all() }
    }

    /** Checks the address with the key and, when the server takes it, adds it and opens its page. */
    fun add() {
        if (_checking.value) return
        val typed = address.text.toString().trim()
        val url = try {
            GatewayUrl.parse(apiServerAddress(typed))
        } catch (e: Exception) {
            _problem.value = ApiServerFormProblem.BadAddress(typed)
            return
        }
        val secret = key.text.toString().trim()
        if (secret.isEmpty()) {
            _problem.value = ApiServerFormProblem.NoKey
            return
        }
        _problem.value = null
        _checking.value = true
        job = scope.launch {
            try {
                when (val result = deps.client.probe(ApiServerAccess(url, secret))) {
                    is ApiServerProbe.Ok -> {
                        val entry = deps.store.add(url, secret, name.text.toString())
                        address.clearText()
                        key.clearText()
                        name.clearText()
                        ApiServerPages.open(entry.id)
                    }
                    else -> _problem.value = ApiServerFormProblem.Probe(result)
                }
            } finally {
                _checking.value = false
            }
        }
    }

    fun remove(entry: ApiServerEntry) {
        scope.launch { deps.store.remove(entry.id) }
    }
}

/** An address typed without a port gets the API server's own, 8642; a scheme-less one http://, as the gateway's do. */
fun apiServerAddress(typed: String): String {
    val trimmed = typed.trim().trimEnd('/')
    if (trimmed.isEmpty()) return trimmed
    val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
    val rest = withScheme.substringAfter("://")
    val hostPort = rest.substringBefore('/')
    val hasPort = if (hostPort.startsWith("[")) "]:" in hostPort else ':' in hostPort
    // https behind a proxy usually has its own port (443): only a bare http address gets 8642.
    return if (hasPort || withScheme.startsWith("https://")) withScheme
    else withScheme.substringBefore("://") + "://" + hostPort + ":8642" + rest.removePrefix(hostPort)
}

/** A list read from the server: loading, what came, or why not. */
sealed interface ApiServerLoad<out T> {
    data object Loading : ApiServerLoad<Nothing>
    data class Ready<T>(val value: T) : ApiServerLoad<T>
    data class Failed(val message: String) : ApiServerLoad<Nothing>
}

enum class ApiServerTab { Chat, Chats, Jobs, About }

/** One API server's page: its probe, its chat, its kept chats and its jobs. Close it with [close]. */
internal class ApiServerPageModel(
    val entry: ApiServerEntry,
    private val deps: ApiServerDeps,
    private val scope: CoroutineScope,
) {
    private val _probe = MutableStateFlow<ApiServerLoad<ApiServerProbe>>(ApiServerLoad.Loading)
    val probe: StateFlow<ApiServerLoad<ApiServerProbe>> = _probe.asStateFlow()

    private val _chat = MutableStateFlow<ApiServerChat?>(null)
    val chat: StateFlow<ApiServerChat?> = _chat.asStateFlow()

    private val _sessions = MutableStateFlow<ApiServerLoad<List<ApiServerSession>>>(ApiServerLoad.Loading)
    val sessions: StateFlow<ApiServerLoad<List<ApiServerSession>>> = _sessions.asStateFlow()

    private val _jobs = MutableStateFlow<ApiServerLoad<List<ApiServerJob>>>(ApiServerLoad.Loading)
    val jobs: StateFlow<ApiServerLoad<List<ApiServerJob>>> = _jobs.asStateFlow()

    private val _busyJob = MutableStateFlow<String?>(null)
    val busyJob: StateFlow<String?> = _busyJob.asStateFlow()

    val composer = TextFieldState()

    var access: ApiServerAccess? = null
        private set

    init {
        connect()
    }

    /** Reads the key and asks the server what it can do; the chat goes the best way it allows. */
    fun connect() {
        _probe.value = ApiServerLoad.Loading
        scope.launch {
            val key = deps.store.key(entry.id)
            if (key == null) {
                _probe.value = ApiServerLoad.Ready(ApiServerProbe.BadKey)
                return@launch
            }
            val access = ApiServerAccess(entry.gatewayUrl, key).also { access = it }
            val result = deps.client.probe(access)
            _probe.value = ApiServerLoad.Ready(result)
            if (result is ApiServerProbe.Ok && _chat.value == null) {
                _chat.value = ApiServerChat(deps.client, access, apiServerTransport(result.features), scope)
            }
        }
    }

    fun send() {
        val chat = _chat.value ?: return
        val text = composer.text.toString()
        if (text.isBlank() || chat.state.value.busy) return
        chat.send(text)
        composer.clearText()
    }

    fun loadSessions() = load(_sessions) { deps.client.sessions(it) }

    fun loadJobs() = load(_jobs) { deps.client.jobs(it) }

    /** Opens a kept chat in the Chat tab; [onOpened] once its messages are in. */
    fun openSession(session: ApiServerSession, onOpened: () -> Unit) {
        val access = access ?: return
        val chat = _chat.value ?: return
        scope.launch {
            try {
                chat.open(session.id, deps.client.messages(access, session.id))
                onOpened()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _sessions.value = ApiServerLoad.Failed(e.message ?: "")
            }
        }
    }

    fun jobAction(job: ApiServerJob, action: ApiServerJobAction) {
        val access = access ?: return
        if (_busyJob.value != null) return
        _busyJob.value = job.id
        scope.launch {
            try {
                deps.client.jobAction(access, job.id, action)
                _jobs.value = ApiServerLoad.Ready(deps.client.jobs(access))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _jobs.value = ApiServerLoad.Failed(e.message ?: "")
            } finally {
                _busyJob.value = null
            }
        }
    }

    /** Leaves the page; a turn under way is let go (a run goes on on the server, and shows in Chats). */
    fun close() = ApiServerPages.close()

    private fun <T> load(target: MutableStateFlow<ApiServerLoad<T>>, read: suspend (ApiServerAccess) -> T) {
        val access = access ?: return
        target.value = ApiServerLoad.Loading
        scope.launch {
            target.value = try {
                ApiServerLoad.Ready(read(access))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiServerLoad.Failed(e.message ?: "")
            }
        }
    }

    fun dispose() = scope.cancel()
}
