package dev.hermeskotlin.ui.composer3

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStore
import dev.hermeskotlin.core.composer3.Composer3ChatDisplay
import dev.hermeskotlin.core.composer3.Composer3Jobs
import dev.hermeskotlin.core.composer3.Composer3Mode
import dev.hermeskotlin.core.composer3.Composer3Settings
import dev.hermeskotlin.core.composer3.composer3ChatKey
import dev.hermeskotlin.core.composer3.composer3JoinDraft
import dev.hermeskotlin.core.composer3.displayFor
import dev.hermeskotlin.core.composer3.modeFor
import dev.hermeskotlin.core.composer3.withDisplay
import dev.hermeskotlin.core.composer3.withMode
import dev.hermeskotlin.core.composer3.withModeMoved
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.components.LocalCodeWrap
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.ChatActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/**
 * The open chat's round-3 composer and message actions (composer3): its mode, the sheets they open, the schedule card
 * over the composer, and jumps around the transcript (outline, quotes). One per chat screen; [LocalComposer3Chat]
 * hands it to the composer, the messages and their menus. App objects come from Koin when there is a graph; without
 * one (previews, tests) what needs them is left out.
 */
@Stable
class Composer3Chat internal constructor(
    val gateway: GatewayUrl,
    val profile: String?,
    /** The bot whose chat this is, if any, by its profile name. */
    val botName: String?,
    internal val actions: ChatActions,
    internal val settings: SettingsStore?,
    internal val jobs: Composer3Jobs?,
    private val drafts: DraftStore?,
    private val links: ChatLinks?,
    internal val sessionsApi: dev.hermeskotlin.core.sessions.SessionsApi?,
    private val scope: CoroutineScope,
) {
    /** The stored session, once the chat has one. */
    var sessionId by mutableStateOf<String?>(null)
        internal set
    var title by mutableStateOf<String?>(null)
        internal set
    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        internal set
    var connected by mutableStateOf(false)
        internal set

    internal var onOpenChat: (String, String?) -> Unit = { _, _ -> }
    internal var onNewChat: () -> Unit = {}

    // The sheets and cards this chat has open.
    var toolsOpen by mutableStateOf(false)
    var promptsOpen by mutableStateOf(false)
    var outlineOpen by mutableStateOf(false)
    var displayOpen by mutableStateOf(false)
    var forwarding by mutableStateOf<ChatMessage?>(null)
    var reactingTo by mutableStateOf<String?>(null)
    var schedule by mutableStateOf<Composer3ScheduleDraft?>(null)
    var watch by mutableStateOf<Composer3WatchDraft?>(null)

    /** The composer text the user closed the scheduling suggestion for; it stays away until the text changes. */
    var dismissedSuggestion by mutableStateOf<String?>(null)

    /** The text a watcher was suggested for and turned down. */
    var dismissedWatch by mutableStateOf<String?>(null)

    /** The saved prompt being written or changed in this chat's sheets. */
    val promptEdit = Composer3PromptEdit()

    /** A short line over the composer: what just happened. */
    var notice by mutableStateOf<String?>(null)

    val key: String get() = composer3ChatKey(gateway.value, profile, sessionId)

    private val newKey: String get() = composer3ChatKey(gateway.value, profile, null)

    fun settingsNow(): Composer3Settings = settings?.settings?.value?.composer3 ?: Composer3Settings()

    fun update(change: (Composer3Settings) -> Composer3Settings) {
        settings?.update { it.copy(composer3 = change(it.composer3)) }
    }

    fun setMode(mode: Composer3Mode) = update { it.withMode(key, mode) }

    fun setDisplay(display: Composer3ChatDisplay) = update { it.withDisplay(key, display) }

    /** A new chat's mode stays with it once it is stored. */
    internal fun stored(id: String) {
        if (sessionId == id) return
        val wasNew = sessionId == null
        sessionId = id
        if (wasNew && settingsNow().modes.containsKey(newKey)) update { it.withModeMoved(newKey, key) }
    }

    fun say(text: String) {
        notice = text
        scope.launch {
            delay(3_500)
            if (notice == text) notice = null
        }
    }

    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    // --- Forwarding: into another chat's draft, never sent from here. ---

    /** Puts [text] after what [sessionId] had typed and opens it there. */
    fun forwardToChat(sessionId: String, title: String?, text: String) {
        val store = drafts ?: return
        scope.launch {
            store.set(gateway, sessionId, composer3JoinDraft(store.get(gateway, sessionId, profile), text), profile)
            onOpenChat(sessionId, title)
        }
    }

    /** Opens a new chat with [text] in its composer. */
    fun forwardToNewChat(text: String) {
        val store = drafts ?: return
        scope.launch {
            store.set(gateway, null, composer3JoinDraft(store.get(gateway, null, profile), text), profile)
            onNewChat()
        }
    }

    /** Opens [bot]'s chat with [text] added to its composer. */
    fun forwardToBot(bot: String, text: String) {
        links?.shareToBot(bot, ComposeDraft(text = text)) ?: return
    }

    val canForward: Boolean get() = drafts != null

    // --- Jumps around the transcript: the outline, a quote and back. ---

    internal var list: LazyListState? = null
    internal var onNavigate: () -> Unit = {}

    /** The message just jumped to, marked for a moment. */
    var highlight by mutableStateOf<String?>(null)
        private set

    /** Where the reader was before the last jump, to go back to. */
    var returnTo by mutableStateOf<Int?>(null)
        private set

    /** Scrolls to message [index] ([fraction] of the way into it), marks [key], and keeps the place left for Back. */
    fun jumpTo(index: Int, key: String?, fraction: Float = 0f) {
        val list = list ?: return
        val from = list.firstVisibleItemIndex
        onNavigate()
        scope.launch {
            list.animateScrollToItem(index)
            if (fraction > 0.02f) {
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                if (item != null) list.animateScrollBy((item.size * fraction - 96f).coerceAtLeast(0f))
            }
            returnTo = from.takeIf { it != index }
            highlight = key
            delay(1_600)
            if (highlight == key) highlight = null
        }
    }

    fun jumpBack() {
        val to = returnTo ?: return
        returnTo = null
        val list = list ?: return
        onNavigate()
        scope.launch { list.animateScrollToItem(to) }
    }

    fun forgetReturn() {
        returnTo = null
    }
}

/** A scheduled job about to be made: the fields of the card, as the user may change them. */
data class Composer3ScheduleDraft(
    val prompt: String,
    /** What the gateway parses ("every 2h", "0 9 * * 1-5", an ISO time, "every monday 9am"). */
    val schedule: String,
    val name: String,
    /** The schedule in plain words, as read from what was typed; null when the user writes the schedule. */
    val words: dev.hermeskotlin.core.composer3.Composer3When? = null,
    /** From the composer as typed: Just send stays on offer, and the composer clears once it's made. */
    val fromComposer: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
)

/** A watcher about to be made: what to watch and how often. */
data class Composer3WatchDraft(val what: String, val schedule: String = "every 1h", val busy: Boolean = false, val error: String? = null)

val LocalComposer3Chat = staticCompositionLocalOf<Composer3Chat?> { null }

/** The chat on screen, for the chat menu (drawn by the app, outside the chat's own composition). */
object Composer3Active {
    val chat = MutableStateFlow<Composer3Chat?>(null)
}

@Composable
fun rememberComposer3Chat(
    gateway: GatewayUrl,
    profile: String?,
    botName: String?,
    actions: ChatActions,
    sessionId: String?,
    title: String?,
    messages: List<ChatMessage>,
    connected: Boolean,
    onOpenChat: (String, String?) -> Unit,
    onNewChat: () -> Unit,
): Composer3Chat {
    val scope = rememberCoroutineScope()
    val chat = remember(gateway, profile, botName, actions) {
        val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull()
        Composer3Chat(
            gateway, profile, botName, actions,
            settings = koin?.getOrNull<SettingsStore>(),
            jobs = koin?.getOrNull<Composer3Jobs>(),
            drafts = koin?.getOrNull<DraftStore>(),
            links = koin?.getOrNull<ChatLinks>(),
            sessionsApi = koin?.getOrNull<dev.hermeskotlin.core.sessions.SessionsApi>(),
            scope = scope,
        )
    }
    val openChat by rememberUpdatedState(onOpenChat)
    val newChat by rememberUpdatedState(onNewChat)
    chat.onOpenChat = { id, t -> openChat(id, t) }
    chat.onNewChat = { newChat() }
    chat.title = title
    chat.messages = messages
    chat.connected = connected
    LaunchedEffect(chat, sessionId) { if (sessionId != null) chat.stored(sessionId) else chat.sessionId = null }
    DisposableEffect(chat) {
        Composer3Active.chat.value = chat
        onDispose { if (Composer3Active.chat.value === chat) Composer3Active.chat.value = null }
    }
    return chat
}

/** The app's settings with [chat]'s own display choices over them, for its transcript. */
fun AppSettings.withComposer3Display(display: Composer3ChatDisplay): AppSettings = copy(
    showReasoning = display.showReasoning ?: showReasoning,
    showToolActivity = display.showToolActivity ?: showToolActivity,
    showUsage = display.showUsage ?: showUsage,
    showTimestamps = display.showTimestamps ?: showTimestamps,
    showLinkPreviews = display.showLinkPreviews ?: showLinkPreviews,
    wrapCode = display.wrapCode ?: wrapCode,
)

/** What the chat's transcript reads its display settings from, with the chat's overrides (Chat display…). */
@Composable
fun composer3DisplayLocals(chat: Composer3Chat?): Array<ProvidedValue<*>> {
    val base = LocalAppSettings.current
    val key = chat?.key ?: return arrayOf(LocalAppSettings provides base)
    val display = base.composer3.displayFor(key)
    if (display.isEmpty) return arrayOf(LocalAppSettings provides base)
    val merged = remember(base, display) { base.withComposer3Display(display) }
    return arrayOf(LocalAppSettings provides merged, LocalCodeWrap provides merged.wrapCode)
}

/** The chat's mode, as the settings hold it. */
@Composable
fun Composer3Chat.mode(): Composer3Mode {
    val all = settings?.settings?.collectAsState()?.value ?: return Composer3Mode.Agent
    return all.composer3.modeFor(key)
}

