package dev.hermeskotlin.ui.terminal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.terminal.TerminalEmulator
import dev.hermeskotlin.core.terminal.TerminalKey
import dev.hermeskotlin.core.terminal.TerminalKeys
import dev.hermeskotlin.core.terminal.TerminalLine
import dev.hermeskotlin.core.terminal.TerminalModifiers
import dev.hermeskotlin.core.terminal.TerminalPalette
import dev.hermeskotlin.core.terminal.TerminalSession
import dev.hermeskotlin.core.terminal.TerminalSessionState
import dev.hermeskotlin.core.terminal.TerminalStyle
import dev.hermeskotlin.core.terminal.TerminalTouchScroll
import dev.hermeskotlin.core.terminal.TerminalTyping
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.plainTextClipEntry
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A selection of cells: from where it was started ([anchorLine], [anchorCol]) to where it was dragged, inclusive. */
data class TerminalSelection(val anchorLine: Int, val anchorCol: Int, val endLine: Int, val endCol: Int) {
    private val forward: Boolean get() = endLine > anchorLine || (endLine == anchorLine && endCol >= anchorCol)
    val firstLine: Int get() = if (forward) anchorLine else endLine
    val firstCol: Int get() = if (forward) anchorCol else endCol
    val lastLine: Int get() = if (forward) endLine else anchorLine
    val lastCol: Int get() = if (forward) endCol else anchorCol

    /** The columns selected on [line], or null. */
    fun columns(line: Int, cols: Int): IntRange? {
        if (line < firstLine || line > lastLine) return null
        val from = if (line == firstLine) firstCol else 0
        val to = if (line == lastLine) lastCol else cols - 1
        return from..to
    }

    fun text(emulator: TerminalEmulator): String = emulator.text(firstLine, firstCol, lastLine, lastCol)
}

/** What the page keeps for one tab while it shows: how far it's scrolled back, the selection, the sticky keys. */
@Stable
class TerminalViewState {
    /** Lines scrolled back from the newest (main screen only). */
    var scrollBack by mutableIntStateOf(0)
    var selection by mutableStateOf<TerminalSelection?>(null)
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    var fling: Job? = null

    val modifiers: TerminalModifiers get() = TerminalModifiers(ctrl = ctrl, alt = alt)

    fun clearSticky() {
        ctrl = false
        alt = false
    }
}

/** The terminal's own colours, kept apart from the app's palette (programs expect a terminal's). */
private class TerminalColors(val foreground: Color, val background: Color, val base16: IntArray) {
    fun of(spec: Int, fallback: Color): Color = when {
        spec < 0 -> fallback
        spec >= TerminalStyle.TRUE_COLOR -> Color(0xFF000000.toInt() or (spec and 0xFFFFFF))
        else -> Color(0xFF000000.toInt() or TerminalStyle.paletteRgb(spec, base16))
    }
}

/**
 * [session]'s screen: its cells drawn on a grid sized to fit (the gateway is told the size), the keyboard's typing
 * and keys sent to the program, one-finger drags scrolling with momentum (the program's own scrolling on a full-screen
 * app such as tmux), a long press (or a mouse drag) selecting text, and the mouse wheel on the desktop.
 */
@Composable
internal fun TerminalView(
    session: TerminalSession,
    view: TerminalViewState,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    fontSize: Int = 13,
) {
    val st by session.state.collectAsStateWithLifecycle()
    val emulator = session.emulator
    val dark = Theme[colors][background].luminance() < 0.5f
    val palette = remember(dark) {
        if (dark) TerminalColors(Color(0xFFD4D4D4), Color(0xFF141414), TerminalPalette.XTERM16)
        else TerminalColors(Color(0xFF1E1E1E), Color(0xFFFAFAFA), TerminalPalette.LIGHT16)
    }
    LaunchedEffect(palette) {
        emulator.defaultForeground = (palette.foreground.value shr 32).toInt() and 0xFFFFFF
        emulator.defaultBackground = (palette.background.value shr 32).toInt() and 0xFFFFFF
    }
    val selectionColor = Theme[colors][accent].copy(alpha = 0.35f)
    val cursorColor = Theme[colors][accent]
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val base = remember(fontSize, palette) { TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSize.sp, color = palette.foreground) }
    val cell = remember(base) {
        val probe = measurer.measure("MMMMMMMMMM", base, softWrap = false, maxLines = 1)
        Size(probe.size.width / 10f, probe.size.height.toFloat())
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current

    // Output that adds scrollback while reading back keeps the same lines in view.
    var lastBack by remember(session) { mutableIntStateOf(emulator.scrollbackSize) }
    LaunchedEffect(st.version) {
        val now = emulator.scrollbackSize
        if (view.scrollBack > 0 && now > lastBack) view.scrollBack = min(view.scrollBack + (now - lastBack), now)
        if (view.scrollBack > now) view.scrollBack = now
        lastBack = now
    }

    val scroll = remember(session) { TerminalTouchScroll() }
    val scrollBy: (Int) -> Unit = scrollBy@{ lines ->
        if (lines == 0) return@scrollBy
        val steps = min(abs(lines), 10)
        when {
            emulator.mouseTracking != 0 -> repeat(steps) {
                session.send(TerminalKeys.wheel(up = lines > 0, col = emulator.cols / 2, row = emulator.rows / 2, sgr = emulator.mouseSgr))
            }
            emulator.altScreen -> repeat(steps) {
                session.send(TerminalKeys.sequence(if (lines > 0) TerminalKey.Up else TerminalKey.Down, appCursor = emulator.appCursorKeys))
            }
            else -> view.scrollBack = (view.scrollBack + lines).coerceIn(0, emulator.scrollbackSize)
        }
    }
    val currentScrollBy by rememberUpdatedState(scrollBy)
    val onTap = {
        view.selection = null
        runCatching { focus.requestFocus() }
        keyboard?.show()
        Unit
    }
    val send: (String) -> Unit = { keys ->
        if (keys.isNotEmpty()) {
            view.scrollBack = 0
            view.selection = null
            session.send(keys)
        }
    }

    BoxWithConstraints(
        modifier
            .semantics { contentDescription = emulator.screenText().joinToString("\n").trimEnd() }
            .pointerInput(session, cell) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Scroll) {
                            val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                            if (dy != 0f) {
                                currentScrollBy(if (dy > 0) -3 else 3)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
            }
            .pointerInput(session, cell) {
                fun cellAt(at: Offset): Pair<Int, Int> {
                    val first = emulator.scrollbackSize - view.scrollBack
                    val row = (at.y / cell.height).toInt().coerceIn(0, emulator.rows - 1)
                    val col = (at.x / cell.width).toInt().coerceIn(0, emulator.cols - 1)
                    return (first + row) to col
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    view.fling?.cancel()
                    if (down.type == PointerType.Mouse) {
                        // A mouse drag selects, as in a desktop terminal; a click focuses.
                        val start = cellAt(down.position)
                        var moved = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (moved || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                                val end = cellAt(change.position)
                                view.selection = TerminalSelection(start.first, start.second, end.first, end.second)
                                change.consume()
                            }
                        }
                        if (!moved) onTap()
                        return@awaitEachGesture
                    }
                    var dragged: PointerInputChange? = null
                    val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var result: Int? = null
                        while (result == null) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            result = when {
                                change == null || !change.pressed -> TAP
                                (change.position - down.position).getDistance() > viewConfiguration.touchSlop -> {
                                    dragged = change
                                    DRAG
                                }
                                else -> null
                            }
                        }
                        result
                    }
                    when (outcome) {
                        TAP -> onTap()
                        DRAG -> {
                            scroll.begin(down.position.y, down.uptimeMillis)
                            dragged?.let {
                                currentScrollBy(scroll.move(it.position.y, cell.height, it.uptimeMillis))
                                it.consume()
                            }
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                currentScrollBy(scroll.move(change.position.y, cell.height, change.uptimeMillis))
                                change.consume()
                            }
                            view.fling = scope.launch {
                                var last = withFrameMillis { it }
                                while (isActive && !scroll.settled) {
                                    val now = withFrameMillis { it }
                                    currentScrollBy(scroll.fling(now - last, cell.height))
                                    last = now
                                }
                            }
                        }
                        else -> {
                            // A long press starts a selection; dragging moves its end.
                            val start = cellAt(down.position)
                            view.selection = TerminalSelection(start.first, start.second, start.first, start.second)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val end = cellAt(change.position)
                                view.selection = TerminalSelection(start.first, start.second, end.first, end.second)
                                change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val cols = (widthPx / cell.width).toInt().coerceAtLeast(10)
        val rows = (heightPx / cell.height).toInt().coerceAtLeast(4)
        LaunchedEffect(session, cols, rows) {
            delay(60)
            session.resize(cols, rows)
        }
        Canvas(Modifier.fillMaxSize()) {
            drawRect(palette.background)
            @Suppress("UNUSED_VARIABLE") val redraw = st.version
            val first = emulator.scrollbackSize - view.scrollBack
            val selection = view.selection
            for (row in 0 until min(emulator.rows, rows + 1)) {
                val index = first + row
                if (index < 0 || index >= emulator.lineCount) continue
                val line = emulator.line(index)
                val top = row * cell.height
                drawRowBackground(line, top, cell, palette)
                selection?.columns(index, emulator.cols)?.let { span ->
                    drawRect(selectionColor, Offset(span.first * cell.width, top), Size((span.last - span.first + 1) * cell.width, cell.height))
                }
                drawRowText(line, top, cell, palette, measurer, base)
            }
            if (st.phase == TerminalSessionState.Phase.Open && emulator.cursorVisible && view.scrollBack == 0) {
                val at = Offset(emulator.cursorX * cell.width, emulator.cursorY * cell.height)
                drawRect(cursorColor.copy(alpha = 0.45f), at, Size(cell.width, cell.height))
                drawRect(cursorColor, at, Size(cell.width, cell.height), style = Stroke(1f))
            }
        }
        TerminalKeyboardInput(
            focus = focus,
            view = view,
            onKeys = send,
            appCursor = { emulator.appCursorKeys },
            onCopy = {
                view.selection?.text(emulator)?.takeIf { it.isNotEmpty() }?.let { copied ->
                    scope.launch { clipboard.setClipEntry(plainTextClipEntry(copied)) }
                }
            },
            onPaste = {
                scope.launch {
                    terminalClipText(clipboard.getClipEntry())?.takeIf { it.isNotEmpty() }?.let {
                        send(TerminalKeys.paste(it, emulator.bracketedPaste))
                    }
                }
            },
        )
    }
}

private const val TAP = 1
private const val DRAG = 2

/** Draws the cells' backgrounds that differ from the terminal's, merged into runs. */
private fun DrawScope.drawRowBackground(line: TerminalLine, top: Float, cell: Size, palette: TerminalColors) {
    var runStart = -1
    var runColor = Color.Unspecified
    fun flush(end: Int) {
        if (runStart >= 0 && runColor != Color.Unspecified) {
            drawRect(runColor, Offset(runStart * cell.width, top), Size((end - runStart) * cell.width, cell.height))
        }
        runStart = -1
        runColor = Color.Unspecified
    }
    for (x in 0 until line.size) {
        val style = line.styles[x]
        val inverse = TerminalStyle.flags(style) and TerminalStyle.INVERSE != 0
        val spec = if (inverse) TerminalStyle.foreground(style) else TerminalStyle.background(style)
        val color = if (inverse) palette.of(spec, palette.foreground) else if (spec < 0) Color.Unspecified else palette.of(spec, palette.background)
        if (color != runColor) {
            flush(x)
            if (color != Color.Unspecified) {
                runStart = x
                runColor = color
            }
        }
    }
    flush(line.size)
}

/**
 * Draws a row's text in segments placed on the grid: a run of narrow characters (styled spans) at its first column,
 * and each wide character on its own, so a font whose wide glyphs aren't exactly two cells can't push the rest off.
 */
private fun DrawScope.drawRowText(line: TerminalLine, top: Float, cell: Size, palette: TerminalColors, measurer: TextMeasurer, base: TextStyle) {
    var x = 0
    while (x < line.size) {
        val code = line.codes[x]
        if (code == 0 || code == TerminalLine.WIDE_TAIL) {
            // Blank cells need drawing only for an underline or strike.
            if (code == 0 && TerminalStyle.flags(line.styles[x]) and (TerminalStyle.UNDERLINE or TerminalStyle.STRIKE) != 0) {
                drawSegment(line, x, x + 1, top, cell, palette, measurer, base)
            }
            x++
            continue
        }
        val wide = x + 1 < line.size && line.codes[x + 1] == TerminalLine.WIDE_TAIL
        if (wide) {
            drawSegment(line, x, x + 2, top, cell, palette, measurer, base)
            x += 2
            continue
        }
        var end = x + 1
        while (end < line.size && line.codes[end] != TerminalLine.WIDE_TAIL && !(end + 1 < line.size && line.codes[end + 1] == TerminalLine.WIDE_TAIL)) end++
        drawSegment(line, x, end, top, cell, palette, measurer, base)
        x = end
    }
}

private fun DrawScope.drawSegment(
    line: TerminalLine,
    from: Int,
    to: Int,
    top: Float,
    cell: Size,
    palette: TerminalColors,
    measurer: TextMeasurer,
    base: TextStyle,
) {
    val builder = AnnotatedString.Builder()
    var runStart = 0
    var runStyle: Long? = null
    fun flush(at: Int) {
        val style = runStyle ?: return
        builder.addStyle(spanOf(style, palette), runStart, at)
    }
    for (i in from until to) {
        val code = line.codes[i]
        if (code == TerminalLine.WIDE_TAIL) continue
        val style = line.styles[i]
        if (style != runStyle) {
            flush(builder.length)
            runStart = builder.length
            runStyle = style
        }
        if (code == 0) builder.append(' ') else appendCode(builder, code)
    }
    flush(builder.length)
    val textValue = builder.toAnnotatedString()
    if (textValue.isBlank() && textValue.spanStyles.none { it.item.textDecoration != null }) return
    val layout: TextLayoutResult = measurer.measure(textValue, base, overflow = TextOverflow.Clip, softWrap = false, maxLines = 1)
    drawText(layout, topLeft = Offset(from * cell.width, top))
}

private fun appendCode(builder: AnnotatedString.Builder, code: Int) {
    if (code < 0x10000) {
        builder.append(code.toChar())
    } else {
        val v = code - 0x10000
        builder.append((0xD800 + (v shr 10)).toChar())
        builder.append((0xDC00 + (v and 0x3FF)).toChar())
    }
}

private fun spanOf(style: Long, palette: TerminalColors): SpanStyle {
    val flags = TerminalStyle.flags(style)
    val inverse = flags and TerminalStyle.INVERSE != 0
    var fg = palette.of(TerminalStyle.foreground(style), palette.foreground)
    if (inverse) fg = palette.of(TerminalStyle.background(style), palette.background)
    if (flags and TerminalStyle.HIDDEN != 0) fg = Color.Transparent
    if (flags and TerminalStyle.DIM != 0) fg = fg.copy(alpha = fg.alpha * 0.6f)
    val decorations = buildList {
        if (flags and TerminalStyle.UNDERLINE != 0) add(TextDecoration.Underline)
        if (flags and TerminalStyle.STRIKE != 0) add(TextDecoration.LineThrough)
    }
    return SpanStyle(
        color = fg,
        fontWeight = if (flags and TerminalStyle.BOLD != 0) FontWeight.Bold else null,
        fontStyle = if (flags and TerminalStyle.ITALIC != 0) FontStyle.Italic else null,
        textDecoration = if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
    )
}

/**
 * The keyboard's way in: a field nobody sees, focused while the terminal is, whose edits become keys
 * ([TerminalTyping]); special keys and Ctrl/Alt chords from a hardware keyboard are read before it.
 * Ctrl+Shift+C copies the selection and Ctrl+Shift+V pastes, as desktop terminals do.
 */
@Composable
private fun TerminalKeyboardInput(
    focus: FocusRequester,
    view: TerminalViewState,
    onKeys: (String) -> Unit,
    appCursor: () -> Boolean,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
) {
    val field = rememberTextFieldState(TerminalTyping.SENTINEL)
    var last by remember { mutableStateOf(TerminalTyping.SENTINEL) }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { now ->
            if (now == last) return@collect
            val (deletes, typed) = TerminalTyping.diff(last, now)
            val mods = view.modifiers
            if (deletes == 0 && typed.length == 1 && (mods.ctrl || mods.alt)) {
                // The sticky Ctrl or Alt from the touch row takes this one key.
                view.clearSticky()
                onKeys(TerminalKeys.applyModifiers(typed, mods))
                last = TerminalTyping.SENTINEL
                field.setTextAndPlaceCursorAtEnd(TerminalTyping.SENTINEL)
                return@collect
            }
            onKeys(TerminalTyping.keys(deletes, typed))
            if (TerminalTyping.shouldReset(now)) {
                last = TerminalTyping.SENTINEL
                field.setTextAndPlaceCursorAtEnd(TerminalTyping.SENTINEL)
            } else {
                last = now
            }
        }
    }
    Box(Modifier.size(1.dp).alpha(0f)) {
        BasicTextField(
            state = field,
            modifier = Modifier
                .focusRequester(focus)
                .onPreviewKeyEvent { event -> handleTerminalKey(event, view, appCursor(), onKeys, onCopy, onPaste) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Send,
            ),
            onKeyboardAction = { onKeys("\r") },
        )
    }
}

private val SPECIAL_KEYS: Map<Key, TerminalKey> = mapOf(
    Key.Enter to TerminalKey.Enter,
    Key.NumPadEnter to TerminalKey.Enter,
    Key.Backspace to TerminalKey.Backspace,
    Key.Tab to TerminalKey.Tab,
    Key.Escape to TerminalKey.Escape,
    Key.DirectionUp to TerminalKey.Up,
    Key.DirectionDown to TerminalKey.Down,
    Key.DirectionLeft to TerminalKey.Left,
    Key.DirectionRight to TerminalKey.Right,
    Key.MoveHome to TerminalKey.Home,
    Key.MoveEnd to TerminalKey.End,
    Key.PageUp to TerminalKey.PageUp,
    Key.PageDown to TerminalKey.PageDown,
    Key.Insert to TerminalKey.Insert,
    Key.Delete to TerminalKey.Delete,
    Key.F1 to TerminalKey.F1,
    Key.F2 to TerminalKey.F2,
    Key.F3 to TerminalKey.F3,
    Key.F4 to TerminalKey.F4,
    Key.F5 to TerminalKey.F5,
    Key.F6 to TerminalKey.F6,
    Key.F7 to TerminalKey.F7,
    Key.F8 to TerminalKey.F8,
    Key.F9 to TerminalKey.F9,
    Key.F10 to TerminalKey.F10,
    Key.F11 to TerminalKey.F11,
    Key.F12 to TerminalKey.F12,
)

private val LETTER_KEYS: Map<Key, Char> = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
).mapIndexed { i, key -> key to ('a' + i) }.toMap()

private fun handleTerminalKey(
    event: KeyEvent,
    view: TerminalViewState,
    appCursor: Boolean,
    onKeys: (String) -> Unit,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val ctrl = event.isCtrlPressed || view.ctrl
    val alt = event.isAltPressed || view.alt
    val shift = event.isShiftPressed
    if (event.isCtrlPressed && shift && event.key == Key.C) { onCopy(); return true }
    if (event.isCtrlPressed && shift && event.key == Key.V) { onPaste(); return true }
    SPECIAL_KEYS[event.key]?.let { key ->
        onKeys(TerminalKeys.sequence(key, TerminalModifiers(ctrl, alt, shift), appCursor))
        view.clearSticky()
        return true
    }
    if (ctrl || alt) {
        val cp = event.utf16CodePoint
        // A chord's character: what the key types, or its letter where the platform already made it a control code.
        val typed = when {
            cp in 0x20..0x7E -> cp.toChar()
            else -> LETTER_KEYS[event.key]
        }
        if (typed != null) {
            onKeys(TerminalKeys.applyModifiers(typed.toString(), TerminalModifiers(ctrl, alt)))
            view.clearSticky()
            return true
        }
    }
    return false
}
