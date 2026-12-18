package dev.hermeskotlin.ui.browser4

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.ui.FoldHinge
import dev.hermeskotlin.ui.WindowFit

/*
 * The agent's browser docked beside the chat (round 4, browser4): what decides whether the pane is open and where it
 * goes. Pure, so the tests can pin it. After a fork's foldable browser workspace (MIT; the commit's Source line names
 * it): the current turn's browser tools, latched for the turn, and the split from 720 dp.
 */

/**
 * Whether [name] is one of Hermes's browser tools: `browser`, `browser_*` (the built-in tools, `browser_cdp`,
 * `browser_handoff`), `browser.*`, or an MCP server's `browser_*` (`mcp__playwright__browser_click`). Web search and
 * the terminal are not.
 */
fun browser4IsBrowserTool(name: String): Boolean {
    val bare = name.lowercase().substringAfterLast('/').substringAfterLast("__")
    return bare == "browser" || bare.startsWith("browser_") || bare.startsWith("browser.")
}

/**
 * The open chat's current turn, as the pane needs it: its key (the prompt that started it), whether a turn is
 * running, and whether that turn used the browser. A queued prompt doesn't start a turn of its own.
 */
data class Browser4Activity(val turnKey: String?, val running: Boolean, val browsing: Boolean)

/** What [state]'s current turn is doing with the browser. Earlier turns' browser tools don't count. */
fun browser4Activity(state: ChatState): Browser4Activity {
    val prompt = state.messages.indexOfLast { it is ChatMessage.User && !it.queued && !it.pending }
    val replies = if (prompt >= 0) {
        state.messages.drop(prompt + 1).filterIsInstance<ChatMessage.Assistant>()
    } else state.messages.filterIsInstance<ChatMessage.Assistant>().takeLast(1)
    val used = replies.any { reply -> reply.tools.any { !it.earlier && browser4IsBrowserTool(it.name) } }
    val turn = state.messages.getOrNull(prompt)?.key ?: replies.lastOrNull()?.key
    return Browser4Activity(turn, state.running, state.running && used)
}

/**
 * Whether the pane is open and why. [byUser] when the globe opened it (it stays until closed); otherwise Hermes's
 * browsing in [turn] opened it, and it goes once a later turn has ended without the browser. A pane the user closed
 * doesn't come back by itself in the same turn ([dismissedTurn]).
 */
data class Browser4Open(
    val open: Boolean = false,
    val byUser: Boolean = false,
    val turn: String? = null,
    val dismissedTurn: String? = null,
) {
    /** The chat moved on: open for Hermes's browsing (when [auto] allows it), or closed after a later turn without it. */
    fun after(activity: Browser4Activity, auto: Boolean): Browser4Open = when {
        !open && auto && activity.browsing && activity.turnKey != dismissedTurn -> copy(open = true, byUser = false, turn = activity.turnKey)
        open && !byUser && activity.turnKey != turn && !activity.running && !activity.browsing -> copy(open = false, turn = null)
        open && !byUser && activity.browsing -> copy(turn = activity.turnKey)
        else -> this
    }

    /** The globe: open, until closed. */
    fun openedByUser(): Browser4Open = copy(open = true, byUser = true)

    /** Closed by the user; Hermes's browsing reopens it only in a later turn. */
    fun closed(activity: Browser4Activity): Browser4Open = Browser4Open(open = false, dismissedTurn = activity.turnKey)
}

/** Where the pane goes in this window. */
enum class Browser4Layout {
    /** Docked on the right of the chat, as wide as dragged: a desktop, an unfolded foldable, a tablet. */
    Side,

    /** A Flip half closed on a table: the browser on the upright half, the chat on the flat one. */
    TableTop,

    /** A phone: a sheet across the top of the chat that folds to its bar, the composer still in reach. */
    Sheet,

    /** A flip phone's cover screen: only the bar; Watch opens the bot's screen over the app. */
    Bar,
}

/** The window from which the pane docks beside the chat rather than over it (the foldable workspace's split). */
val BROWSER4_SIDE_FROM: Dp = 720.dp

/** The [Browser4Layout] for a window [width] wide, of [fit], with [hinge] (a foldable's) and on a [desktop] or not. */
fun browser4Layout(width: Dp, fit: WindowFit, hinge: FoldHinge?, desktop: Boolean): Browser4Layout = when {
    fit == WindowFit.Cover -> Browser4Layout.Bar
    hinge?.tableTop == true && width < BROWSER4_SIDE_FROM -> Browser4Layout.TableTop
    width >= BROWSER4_SIDE_FROM && (desktop || fit == WindowFit.Wide || hinge?.book == true) -> Browser4Layout.Side
    else -> Browser4Layout.Sheet
}

/**
 * The docked pane's width in a window [total] wide: on a book-style fold, the page right of the hinge
 * ([hingeRight] in dp from the left); else what was dragged ([saved]) or 44% of the window, always leaving the chat
 * 360 dp.
 */
fun browser4SideWidth(total: Dp, saved: Dp?, hingeRight: Dp?): Dp {
    val limits = browser4SideLimits(total)
    hingeRight?.let { right -> (total - right).takeIf { it in limits }?.let { return it } }
    return (saved ?: (total * 0.44f)).coerceIn(limits)
}

/** How narrow and wide the docked pane may be in a window [total] wide. */
fun browser4SideLimits(total: Dp): ClosedRange<Dp> {
    val least = minOf(300.dp, total * 0.4f)
    val most = minOf(total - 360.dp, total * 0.7f).coerceAtLeast(least)
    return least..most
}

/** The phone sheet's open height in a chat [total] tall: 45%, at least 220 dp, and never more than 60%. */
fun browser4SheetHeight(total: Dp): Dp = (total * 0.45f).coerceAtLeast(minOf(220.dp, total * 0.6f)).coerceAtMost(total * 0.6f)
