package dev.hermeskotlin.ui.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.terminal.TerminalGateway
import dev.hermeskotlin.core.terminal.TerminalKind
import dev.hermeskotlin.core.terminal.TerminalSession
import dev.hermeskotlin.core.terminal.Tmux
import dev.hermeskotlin.core.terminal.TmuxRunner
import dev.hermeskotlin.core.terminal.TmuxSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.koin.dsl.module

/** What a tab runs. */
enum class TerminalTabKind { Tui, Shell, Tmux }

/** One open terminal tab. [tmux] names its tmux session (a rename changes it). */
class TerminalTab(val id: Int, val kind: TerminalTabKind, val session: TerminalSession, tmux: String? = null) {
    var tmux by mutableStateOf(tmux)
}

/**
 * The open terminal tabs, for the gateway and profile they were opened on. They live while the app runs, so leaving
 * the terminal page (to send a selection to a chat, say) and coming back finds them as they were; a tab ends only
 * when it's closed, its program ends, or the gateway, profile or sign-in changes ([bind], [closeAll]).
 */
class TerminalWorkspace(
    private val gateway: TerminalGateway,
    private val links: ChatLinks?,
    scope: CoroutineScope? = null,
) {
    // Made on first use: only opening a tab needs it (and the main thread).
    private val scope: CoroutineScope by lazy { scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val tmux = TmuxRunner(gateway)
    var tabs by mutableStateOf<List<TerminalTab>>(emptyList())
        private set
    var activeId by mutableStateOf<Int?>(null)
    val active: TerminalTab? get() = tabs.firstOrNull { it.id == activeId } ?: tabs.lastOrNull()

    var url: GatewayUrl? = null
        private set
    var profile: String? = null
        private set
    private var nextId = 1

    private val _sentToChat = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** A selection went to the chats' share picker: the pages over the chat close so it shows. */
    val sentToChat: SharedFlow<Unit> = _sentToChat.asSharedFlow()

    /** Opens the page on [gateway] and [profile]; tabs of another gateway or profile close first. */
    fun bind(gateway: GatewayUrl, profile: String?) {
        if (url == gateway && this.profile == profile) return
        closeAll()
        url = gateway
        this.profile = profile
    }

    /** The chat's TUI tab, resuming [resume] (a stored chat) when named; an open one for the same chat is reused. */
    fun openTui(resume: String?, cols: Int = 80, rows: Int = 24): TerminalTab? {
        tabs.firstOrNull { it.kind == TerminalTabKind.Tui && resume != null && it.session.resume == resume && !it.ended }?.let {
            activeId = it.id
            return it
        }
        return add(TerminalTabKind.Tui, TerminalKind.Tui, resume = resume, cols = cols, rows = rows)
    }

    fun openShell(cols: Int = 80, rows: Int = 24): TerminalTab? = add(TerminalTabKind.Shell, TerminalKind.HostShell, cols = cols, rows = rows)

    /** A tab attached to tmux session [name], made if it isn't there; an open tab on it is shown instead. */
    fun openTmux(name: String, cols: Int = 80, rows: Int = 24): TerminalTab? {
        tabs.firstOrNull { it.tmux == name && !it.ended }?.let {
            activeId = it.id
            return it
        }
        return add(TerminalTabKind.Tmux, TerminalKind.HostShell, start = Tmux.attachInput(name), tmux = name, cols = cols, rows = rows)
    }

    /** A name for a new tmux session, not one of [taken] or of a tab's. */
    fun newTmuxName(taken: Collection<String>): String = Tmux.nextName(taken + tabs.mapNotNull { it.tmux })

    private fun add(
        tabKind: TerminalTabKind,
        kind: TerminalKind,
        resume: String? = null,
        start: String? = null,
        tmux: String? = null,
        cols: Int,
        rows: Int,
    ): TerminalTab? {
        val at = url ?: return null
        val session = TerminalSession(kind, at, profile, gateway, scope, resume = resume, startInput = start, cols = cols, rows = rows)
        val tab = TerminalTab(nextId++, tabKind, session, tmux)
        tabs = tabs + tab
        activeId = tab.id
        session.start()
        return tab
    }

    /** Ends [tab]: its socket closes and a shell ends on the gateway. A tmux session it showed keeps running. */
    fun close(tab: TerminalTab) {
        tabs = tabs - tab
        if (activeId == tab.id) activeId = tabs.lastOrNull()?.id
        scope.launch { tab.session.close() }
    }

    /** A new tab in place of the ended [tab]: the same chat's TUI, a new shell, or the same tmux session. */
    fun reopen(tab: TerminalTab) {
        val cols = tab.session.emulator.cols
        val rows = tab.session.emulator.rows
        close(tab)
        when (tab.kind) {
            TerminalTabKind.Tui -> openTui(tab.session.resume, cols, rows)
            TerminalTabKind.Shell -> openShell(cols, rows)
            TerminalTabKind.Tmux -> tab.tmux?.let { openTmux(it, cols, rows) }
        }
    }

    fun closeAll() {
        val all = tabs
        tabs = emptyList()
        activeId = null
        all.forEach { tab -> scope.launch { tab.session.close() } }
    }

    suspend fun listTmux(): Result<List<TmuxSession>> {
        val at = url ?: return Result.success(emptyList())
        return tmux.list(at, profile)
    }

    suspend fun renameTmux(from: String, to: String): Result<Unit> {
        val at = url ?: return Result.success(Unit)
        return tmux.rename(at, profile, from, to).onSuccess { tabs.filter { it.tmux == from }.forEach { it.tmux = to } }
    }

    /** Ends tmux session [name] on the gateway; its tabs end with it. */
    suspend fun killTmux(name: String): Result<Unit> {
        val at = url ?: return Result.success(Unit)
        return tmux.kill(at, profile, name).onSuccess { tabs.filter { it.tmux == name }.forEach { close(it) } }
    }

    /**
     * Puts [selection] in a chat's composer as a code block: the chats' share picker asks which chat (an open one or a
     * new one), as a share from another app does. Nothing is sent until the user sends it there.
     */
    fun sendToChat(selection: String): Boolean {
        val target = links ?: return false
        val body = selection.trimEnd()
        if (body.isBlank()) return false
        target.share(ComposeDraft(text = terminalCodeBlock(body)))
        _sentToChat.tryEmit(Unit)
        return true
    }
}

private val TerminalTab.ended: Boolean
    get() = session.state.value.phase == dev.hermeskotlin.core.terminal.TerminalSessionState.Phase.Ended

/** [body] as a Markdown code block, with a fence longer than any backtick run inside it. */
fun terminalCodeBlock(body: String): String {
    var longest = 0
    var run = 0
    for (c in body) {
        run = if (c == '`') run + 1 else 0
        if (run > longest) longest = run
    }
    val fence = "`".repeat(maxOf(3, longest + 1))
    return "$fence\n$body\n$fence"
}

/** The terminal's gateway client and its tabs. */
val terminalModule = module {
    includes(dev.hermeskotlin.core.terminal.terminalCoreModule)
    single { TerminalWorkspace(get(), getOrNull()) }
}
