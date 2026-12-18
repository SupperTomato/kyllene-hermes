package dev.hermeskotlin.ui.apiserver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.apiserver.ApiServerChatState
import dev.hermeskotlin.core.apiserver.ApiServerJob
import dev.hermeskotlin.core.apiserver.ApiServerJobAction
import dev.hermeskotlin.core.apiserver.ApiServerProbe
import dev.hermeskotlin.core.apiserver.ApiServerSession
import dev.hermeskotlin.core.apiserver.apiServerTransport
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/*
 * endpoints4: where the API server shows in the app. On the connect page (a fresh start, or Add a gateway), a card
 * lists the API servers added and adds one ([ApiServerConnectSection]); a server opens as a page over it
 * ([ApiServerOverlay]). Both draw nothing without the app's Koin (previews, tests), and nothing changes for the
 * dashboard gateways, which connect as before.
 */

/** The connect page's API-server card. */
@Composable
internal fun ApiServerConnectSection() {
    val deps = remember { ApiServerDeps.orNull() } ?: return
    val scope = rememberCoroutineScope()
    val model = remember(deps) { ApiServerConnectModel(deps, scope) }
    val entries by model.entries.collectAsState()
    val checking by model.checking.collectAsState()
    val problem by model.problem.collectAsState()
    ApiServerConnectView(
        entries = entries,
        address = model.address,
        key = model.key,
        name = model.name,
        checking = checking,
        problem = problem,
        onAdd = model::add,
        onOpen = { ApiServerPages.open(it.id) },
    )
}

/**
 * The open API server's page, over whatever it was opened from; Back closes it. [reopen]: with no dashboard gateway
 * saved, the server that was open when the app last closed opens again, so a phone that only uses an API server goes
 * straight back to it.
 */
@Composable
internal fun ApiServerOverlay(reopen: Boolean) {
    val deps = remember { ApiServerDeps.orNull() } ?: return
    LaunchedEffect(deps) {
        if (reopen && ApiServerPages.open.value == null) {
            deps.store.lastOpened()?.let { id -> if (deps.store.find(id) != null) ApiServerPages.open(id) }
        }
        // Remembered while a page is open, forgotten once it's closed.
        ApiServerPages.open.collect { deps.store.setLastOpened(it) }
    }
    val open by ApiServerPages.open.collectAsState()
    val id = open ?: return
    val entries by deps.store.entries.collectAsState()
    val entry = entries.firstOrNull { it.id == id }
    LaunchedEffect(deps) { deps.store.all() }
    if (entry == null) return
    // Its own scope: a turn under way isn't tied to a recomposition, and leaving the page ends it.
    val model = remember(entry.id) { ApiServerPageModel(entry, deps, CoroutineScope(SupervisorJob() + Dispatchers.Main)) }
    DisposableEffect(model) { onDispose { model.dispose() } }
    PlatformBackHandler(enabled = true) { model.close() }

    val probe by model.probe.collectAsState()
    val chat by model.chat.collectAsState()
    val idle = remember { MutableStateFlow(ApiServerChatState()) }
    val chatState by (chat?.state ?: idle).collectAsState()
    val sessions by model.sessions.collectAsState()
    val jobs by model.jobs.collectAsState()
    val busyJob by model.busyJob.collectAsState()
    var tab by rememberSaveable(entry.id) { mutableStateOf(ApiServerTab.Chat) }
    var removing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val actions = remember(model) {
        object : ApiServerPageActions {
            override fun back() = model.close()
            override fun retry() = model.connect()
            override fun remove() {
                removing = true
            }
            override fun send() = model.send()
            override fun stop() {
                model.chat.value?.stop()
            }
            override fun answer(choice: String) {
                model.chat.value?.answer(choice)
            }
            override fun newChat() {
                model.chat.value?.newChat()
            }
            override fun dismissError() {
                model.chat.value?.dismissError()
            }
            override fun loadSessions() = model.loadSessions()
            override fun openSession(session: ApiServerSession) = model.openSession(session) { tab = ApiServerTab.Chat }
            override fun loadJobs() = model.loadJobs()
            override fun jobAction(job: ApiServerJob, action: ApiServerJobAction) = model.jobAction(job, action)
        }
    }
    val ready = (probe as? ApiServerLoad.Ready)?.value as? ApiServerProbe.Ok
    ApiServerPageView(
        ui = ApiServerPageUi(
            title = entry.label,
            address = entry.url.substringAfter("://"),
            probe = probe,
            transport = ready?.let { apiServerTransport(it.features) },
            chat = chatState,
            composer = model.composer,
            sessions = sessions,
            jobs = jobs,
            busyJob = busyJob,
        ),
        actions = actions,
        tab = tab,
        onTab = { tab = it },
        voice = apiServerVoiceSlots(model),
    )
    Dialog(
        visible = removing,
        onDismissRequest = { removing = false },
        title = stringResource(Res.string.port4_endpoints4_api_remove_title, entry.label),
        message = stringResource(Res.string.port4_endpoints4_api_remove_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { removing = false }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.common_remove), onClick = {
                removing = false
                scope.launch { deps.store.remove(entry.id) }
                ApiServerPages.close()
            })
        },
    )
}

/** Gateway voice on this page; none until the voice item hooks in here. */
@Composable
internal fun apiServerVoiceSlots(model: ApiServerPageModel): ApiServerVoiceSlots = ApiServerVoiceSlots.None
