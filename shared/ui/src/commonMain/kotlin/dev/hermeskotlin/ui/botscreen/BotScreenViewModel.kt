package dev.hermeskotlin.ui.botscreen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.botscreen.BotScreenCopyApi
import dev.hermeskotlin.core.botscreen.BotScreenProblem
import dev.hermeskotlin.core.botscreen.BotScreenSession
import dev.hermeskotlin.core.botscreen.BotScreenStage
import dev.hermeskotlin.core.botscreen.BotScreenState
import dev.hermeskotlin.core.botscreen.DisplayLease
import dev.hermeskotlin.core.botscreen.DisplayStatus
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Which bot's screen to show: its profile (null for the launch profile) and the name the user knows it by. */
data class BotScreenTarget(val profile: String?, val label: String)

/** Whether Copy from the bot's screen can work here: the `luna-screen` gateway plugin answers, or not. */
enum class BotScreenCopySupport { Checking, Available, MissingPlugin }

/** A Copy or Paste that just finished, for the pane to say so once. */
enum class BotScreenClipNote { Copied, Pasted, NothingSelected, CopyFailed, ClipboardEmpty }

/** What the pane shows. */
data class BotScreenUiState(
    val target: BotScreenTarget? = null,
    val status: DisplayStatus? = null,
    val lease: DisplayLease? = null,
    val streamUrl: String? = null,
    val stage: BotScreenStage = BotScreenStage.Idle,
    val supported: Boolean = true,
    val problem: BotScreenProblem? = null,
    val holding: Boolean = false,
    val busy: Boolean = false,
    /** How much bigger the screen is than the page: 1 is all of it. */
    val zoom: Float = 1f,
    val copy: BotScreenCopySupport = BotScreenCopySupport.Checking,
    val note: BotScreenClipNote? = null,
)

/** What the pane shows for the screen's state. */
enum class BotScreenPaneStage {
    /** The gateway has no bot's screen at all. */
    Unsupported,

    /** Waiting for the gateway's answer. */
    Looking,

    /** The gateway host can't run one (it isn't Linux). */
    HostUnsupported,

    /** Not installed on the gateway host: the command to run there. */
    NotInstalled,

    /** The gateway says it can't start now. */
    Blocked,

    /** Stopped: Start it. */
    Stopped,

    /** Running, not watched yet: Watch it (the first tap). */
    Ready,

    /** The viewer is opening the stream. */
    Opening,

    /** The stream couldn't open or dropped: Open it again. */
    Failed,

    /** Watching it. */
    Watching,
}

/** What the pane shows, given what the gateway last said and how far the viewer came. */
fun botScreenPaneStage(state: BotScreenUiState): BotScreenPaneStage {
    val status = state.status
    return when {
        !state.supported -> BotScreenPaneStage.Unsupported
        state.stage == BotScreenStage.Connected -> BotScreenPaneStage.Watching
        state.stage == BotScreenStage.Opening -> BotScreenPaneStage.Opening
        status == null -> if (state.stage == BotScreenStage.Failed) BotScreenPaneStage.Failed else BotScreenPaneStage.Looking
        !status.supported && !status.inSandbox -> BotScreenPaneStage.HostUnsupported
        !status.installed -> BotScreenPaneStage.NotInstalled
        status.blocker != null && !status.running -> BotScreenPaneStage.Blocked
        !status.running -> BotScreenPaneStage.Stopped
        state.stage == BotScreenStage.Failed -> BotScreenPaneStage.Failed
        else -> BotScreenPaneStage.Ready
    }
}

/**
 * A bot's screen as this app watches it (Giton22/kyllene PR #319's view model, MIT, with PR #321's clipboard). It owns
 * the [BotScreenSession] for the bot in hand and puts it away when the bot changes or the pane goes, handing the
 * screen back if the user held it. Nothing opens by itself: [watch] and [start] are taps, [takeOver] another one.
 */
class BotScreenViewModel(
    private val connection: GatewayConnection,
    private val copyApi: BotScreenCopyApi,
) : ViewModel() {

    private val sessions = MutableStateFlow<BotScreenSession?>(null)
    private var core = BotScreenState()
    private var target: BotScreenTarget? = null
    private var zoom = 1f
    private var copy = BotScreenCopySupport.Checking
    private var note: BotScreenClipNote? = null

    private val _state = MutableStateFlow(BotScreenUiState())
    val state: StateFlow<BotScreenUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            sessions.collectLatest { session -> session?.state?.collect { core = it; publish() } }
        }
    }

    /** Points the pane at [bot]'s screen and asks the gateway how it is. Nothing is opened. */
    fun bind(bot: BotScreenTarget) {
        if (target == bot && sessions.value != null) {
            refresh()
            return
        }
        sessions.value?.let { old -> viewModelScope.launch { old.leave(); old.dispose() } }
        target = bot
        core = BotScreenState()
        zoom = 1f
        note = null
        val session = BotScreenSession(bot.profile, connection, viewModelScope)
        sessions.value = session
        publish()
        viewModelScope.launch { session.refresh() }
        checkCopy()
    }

    /** The user left the screen: hand it back if held, and put the stream away. */
    fun leave() {
        val session = sessions.value ?: return
        sessions.value = null
        target = null
        core = BotScreenState()
        publish()
        viewModelScope.launch { session.leave(); session.dispose() }
    }

    /** Opens the stream of a running screen: the user's tap on Watch. */
    fun watch() {
        sessions.value?.open()
    }

    /** Starts the screen on the gateway host and opens it. */
    fun start() {
        viewModelScope.launch { sessions.value?.start() }
    }

    fun refresh() {
        viewModelScope.launch { sessions.value?.refresh() }
    }

    fun takeOver() {
        viewModelScope.launch { sessions.value?.takeOver() }
    }

    fun handBack() {
        viewModelScope.launch { sessions.value?.handBack() }
    }

    /** What the viewer page says about the stream it was opened for. */
    fun viewerEvent(event: BotScreenViewerEvent) {
        val session = sessions.value ?: return
        when (event) {
            BotScreenViewerEvent.Connected -> session.viewerConnected()
            is BotScreenViewerEvent.Failed -> session.viewerFailed(event.reason)
            BotScreenViewerEvent.Closed -> session.viewerClosed()
            is BotScreenViewerEvent.Zoomed -> setZoom(event.factor)
        }
    }

    fun setZoom(factor: Float) {
        val value = botScreenZoom(factor)
        if (value == zoom) return
        zoom = value
        publish()
    }

    /**
     * Copy: the text selected on the bot's screen, read on the host by the `luna-screen` plugin for the viewer that
     * holds the screen, handed to [onText] for this device's clipboard. Only while in control; nothing is kept here.
     */
    fun copySelection(onText: (String) -> Unit) {
        val session = sessions.value ?: return
        val viewer = core.viewerId ?: return
        if (!core.holding) return
        val url = (connection.state.value as? ConnectionState.Connected)?.gateway ?: return
        viewModelScope.launch {
            note = when (val read = copyApi.selection(url, session.profile, viewer)) {
                is ApiResult.Success -> if (read.value.text.isEmpty()) BotScreenClipNote.NothingSelected else {
                    onText(read.value.text)
                    BotScreenClipNote.Copied
                }
                is ApiResult.Failed -> if (read.status == 404) {
                    copy = BotScreenCopySupport.MissingPlugin
                    BotScreenClipNote.CopyFailed
                } else if (read.status == 409 || read.status == 422) BotScreenClipNote.NothingSelected else BotScreenClipNote.CopyFailed
                else -> BotScreenClipNote.CopyFailed
            }
            publish()
        }
    }

    /** Paste went to the bot's screen (the page put it there); or the device's clipboard had nothing to paste. */
    fun pasted(sent: Boolean) {
        note = if (sent) BotScreenClipNote.Pasted else BotScreenClipNote.ClipboardEmpty
        publish()
    }

    /** The note was shown. */
    fun noteShown() {
        if (note == null) return
        note = null
        publish()
    }

    private fun checkCopy() {
        val url = (connection.state.value as? ConnectionState.Connected)?.gateway
        if (url == null) {
            copy = BotScreenCopySupport.MissingPlugin
            return
        }
        viewModelScope.launch {
            copy = when (val health = copyApi.health(url)) {
                is ApiResult.Success -> if (health.value.copy.isNotEmpty() && health.value.copy != "unavailable") BotScreenCopySupport.Available else BotScreenCopySupport.MissingPlugin
                else -> BotScreenCopySupport.MissingPlugin
            }
            publish()
        }
    }

    private fun publish() {
        _state.value = BotScreenUiState(
            target = target,
            status = core.status,
            lease = core.lease,
            streamUrl = core.streamUrl,
            stage = core.stage,
            supported = core.supported,
            problem = core.problem,
            holding = core.holding,
            busy = core.busy,
            zoom = zoom,
            copy = copy,
            note = note,
        )
    }

    override fun onCleared() {
        // The app's own scope is gone with the view model: the gateway also hands back a screen whose viewer closed
        // cleanly, and the page closes it as the WebView goes.
        sessions.value?.dispose()
        sessions.value = null
        super.onCleared()
    }
}

/** How much closer the screen can be looked at: the buttons' steps, from all of it to eight times closer. */
val BOT_SCREEN_ZOOM_STEPS = listOf(1f, 1.5f, 2f, 3f, 4f, 6f, 8f)

fun botScreenZoom(factor: Float): Float = factor.coerceIn(1f, BOT_SCREEN_ZOOM_STEPS.last())

fun botScreenZoomIn(current: Float): Float = BOT_SCREEN_ZOOM_STEPS.firstOrNull { it > current + 0.001f } ?: BOT_SCREEN_ZOOM_STEPS.last()

fun botScreenZoomOut(current: Float): Float = BOT_SCREEN_ZOOM_STEPS.lastOrNull { it < current - 0.001f } ?: BOT_SCREEN_ZOOM_STEPS.first()
