package dev.hermeskotlin.ui.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.designsystem.components.SidebarLayout
import dev.hermeskotlin.designsystem.components.SidebarState
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.isDesktop

/**
 * How the chat list draws itself, as the shell around it asks: [Classic] is the old sidebar (previews and tests that
 * draw it alone), [Home] a phone's home screen (the greeting, the filters, the list's cards and the floating dock),
 * [Nav] the wide screens' docked sidebar (the menu's pages as rows, then the chats).
 */
enum class LunaListMode { Classic, Home, Nav }

/** The [LunaListMode] the chat list is drawn in here. */
val LocalLunaListMode = compositionLocalOf { LunaListMode.Classic }

/**
 * The app's frame around the chats. A phone ([docked] false) shows one screen at a time: Home ([homeShown]: the chat
 * list and its pages, with the floating dock), or the chat. A wide window docks the list beside the chat in
 * [sidebar], as before. [docked] is set by [LunaShellLayout] from the window's size.
 */
@Stable
class LunaShellState internal constructor(val sidebar: SidebarState, homeShown: Boolean) {
    /** The list is docked beside the content (a tablet, an unfolded foldable, a desktop window). */
    var docked by mutableStateOf(false)
        internal set

    /** On a phone, Home rather than the chat. Phones open on Home. */
    var homeShown by mutableStateOf(homeShown)
        private set

    /** The chat list is in view: Home on a phone, the docked sidebar left open on a wide screen. */
    val listShown: Boolean get() = if (docked) sidebar.isOpen else homeShown

    /** Home covers the chat (a phone's): what the chat would show over it (a banner, a toast) waits. */
    val listOver: Boolean get() = !docked && homeShown

    /** Home, on a phone; a wide screen's docked list opens. */
    suspend fun showList() {
        if (docked) sidebar.open() else homeShown = true
    }

    /** The chat (or what's open in its place), on a phone; a wide screen's list stays as it is. */
    fun showContent() {
        if (!docked) homeShown = false
    }

    /** The chat's list button: Home and back on a phone, the docked list folded or opened on a wide screen. */
    suspend fun toggleList() {
        if (docked) sidebar.toggle() else homeShown = !homeShown
    }

    /** Home, at once (the phone's Back from the chat). */
    fun showHome() {
        homeShown = true
    }
}

/**
 * A [LunaShellState] over [sidebar] that keeps whether Home shows through a rotation or a process restart. Phones open
 * on Home; a desktop window too narrow to dock the list opens on the chat, as its drawer started closed.
 */
@Composable
fun rememberLunaShellState(sidebar: SidebarState, desktop: Boolean = isDesktop): LunaShellState =
    rememberSaveable(sidebar, saver = Saver(save = { it.homeShown }, restore = { LunaShellState(sidebar, it) })) {
        LunaShellState(sidebar, homeShown = !desktop)
    }

/**
 * Lays out [list] and [content] as [shell] says: docked side by side ([SidebarLayout], resizable as before) where the
 * window has room, else one at a time, Home sliding in over the chat. Both keep everything they remember across the
 * switch (an unfolded phone, a resized window): they move, rather than being drawn again.
 */
@Composable
fun LunaShellLayout(
    shell: LunaShellState,
    dockedBreakpoint: Dp?,
    dockedWidth: Dp,
    onDockedWidthChange: ((Dp) -> Unit)?,
    list: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val latestList by rememberUpdatedState(list)
    val latestContent by rememberUpdatedState(content)
    val movableList = remember { movableContentOf { latestList() } }
    val movableContent = remember { movableContentOf { latestContent() } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val sides = with(density) { (insets.getLeft(this, direction) + insets.getRight(this, direction)).toDp() }
        val docked = dockedBreakpoint?.let { maxWidth >= it } ?: lunaListDocks(maxWidth, maxHeight, sides, dockedWidth)
        // Set while composing, so this frame's readers (Back, the dock) already see it.
        if (shell.docked != docked) shell.docked = docked
        if (docked) {
            SidebarLayout(
                state = shell.sidebar,
                sidebar = { movableList() },
                // Docked: decided here, so the layout never disagrees.
                dockedBreakpoint = 0.dp,
                dockedWidth = dockedWidth,
                onDockedWidthChange = onDockedWidthChange,
            ) { movableContent() }
        } else {
            LunaPhoneFrame(shell.homeShown, home = movableList, chat = movableContent)
        }
    }
}

/**
 * Whether the list docks beside the chat in a window [width] by [height] (the design system's rule for its sidebar):
 * from 840dp wide always; narrower, when the chat beside a [listWidth] list still gets a phone's 360dp and the
 * window is a screen's height, not a phone's on its side. [sideInsets] come off the width.
 */
fun lunaListDocks(width: Dp, height: Dp, sideInsets: Dp, listWidth: Dp): Boolean =
    width >= 840.dp || height >= 480.dp && width - sideInsets - listWidth - 1.dp >= 360.dp

/**
 * A phone's two screens: the chat underneath, and Home over it while [homeShown], sliding in from the start edge. The
 * one out of sight is out of reach too: no screen reader, no keyboard focus, and Home takes every touch over it.
 */
@Composable
private fun LunaPhoneFrame(homeShown: Boolean, home: @Composable () -> Unit, chat: @Composable () -> Unit) {
    val shown by animateFloatAsState(if (homeShown) 1f else 0f, spring(stiffness = 700f), label = "home")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Nudged aside under Home, and not drawn at all once Home covers it.
                    translationX = size.width * 0.2f * shown * (if (rtl) -1 else 1)
                    alpha = if (shown >= 1f) 0f else 1f
                }
                .then(if (homeShown) Unreachable else Modifier),
        ) { chat() }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = -size.width * (1f - shown) * (if (rtl) -1 else 1) }
                .then(if (!homeShown && shown == 0f) Unreachable else Modifier)
                .takeAllTouches(),
        ) { home() }
    }
}

/** Out of sight: nothing for a screen reader, and Tab doesn't go in. */
private val Unreachable: Modifier = Modifier
    .clearAndSetSemantics { }
    .focusProperties { onEnter = { cancelFocusChange() } }
    .focusGroup()

/** Every press, wheel turn and hover over Home stops there, whatever its children leave untaken. */
private fun Modifier.takeAllTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

/**
 * Back on a phone ([shell] not docked): in the chat ([chatShown]: nothing over it), Back goes to Home; on Home nothing
 * here takes it, so the system leaves the app. A desktop window too narrow to dock the list (only at a large zoom)
 * goes back from Home to the chat instead, as its drawer did; a desktop's Back is Escape.
 */
@Composable
fun LunaHomeBackHandler(shell: LunaShellState, chatShown: Boolean, onShowContent: () -> Unit, desktop: Boolean = isDesktop) {
    PlatformBackHandler(enabled = !desktop && !shell.docked && !shell.homeShown && chatShown) { shell.showHome() }
    PlatformBackHandler(enabled = desktop && shell.listOver) { onShowContent() }
}
