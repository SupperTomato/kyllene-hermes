package dev.hermeskotlin.core.terminal

/**
 * A cell's look, packed in a Long: foreground colour (bits 0-25), background colour (26-51), flags (52-59).
 * A colour is 0 for the terminal's default, else `1 + spec` where spec is a 256-colour index (0-255) or
 * `0x1000000 or rgb` for a true colour.
 */
object TerminalStyle {
    const val BOLD = 1
    const val DIM = 2
    const val ITALIC = 4
    const val UNDERLINE = 8
    const val INVERSE = 16
    const val STRIKE = 32
    const val HIDDEN = 64

    /** A spec's true-colour marker: `TRUE_COLOR or 0xRRGGBB`. */
    const val TRUE_COLOR = 0x1000000

    /** No colour set: the terminal's default. */
    const val DEFAULT_COLOR = -1

    private const val COLOR_MASK = (1L shl 26) - 1
    private const val BG_SHIFT = 26
    private const val FLAG_SHIFT = 52

    fun foreground(style: Long): Int = ((style and COLOR_MASK).toInt()) - 1
    fun background(style: Long): Int = (((style shr BG_SHIFT) and COLOR_MASK).toInt()) - 1
    fun flags(style: Long): Int = ((style shr FLAG_SHIFT) and 0xFF).toInt()

    fun withForeground(style: Long, spec: Int): Long = (style and COLOR_MASK.inv()) or ((spec + 1).toLong() and COLOR_MASK)
    fun withBackground(style: Long, spec: Int): Long =
        (style and (COLOR_MASK shl BG_SHIFT).inv()) or (((spec + 1).toLong() and COLOR_MASK) shl BG_SHIFT)
    fun withFlags(style: Long, flags: Int): Long = (style and (0xFFL shl FLAG_SHIFT).inv()) or ((flags.toLong() and 0xFF) shl FLAG_SHIFT)

    /** Only the background kept: what erased cells take (xterm's background colour erase). */
    fun eraseOf(style: Long): Long = style and (COLOR_MASK shl BG_SHIFT)

    /** The xterm 256-colour palette entry [index] as 0xRRGGBB; the first 16 come from [base16]. */
    fun paletteRgb(index: Int, base16: IntArray = TerminalPalette.XTERM16): Int = when {
        index < 16 -> base16[index.coerceAtLeast(0)]
        index < 232 -> {
            val i = index - 16
            val steps = intArrayOf(0, 95, 135, 175, 215, 255)
            (steps[i / 36] shl 16) or (steps[(i / 6) % 6] shl 8) or steps[i % 6]
        }
        else -> {
            val v = 8 + (index.coerceAtMost(255) - 232) * 10
            (v shl 16) or (v shl 8) or v
        }
    }
}

/** The sixteen base colours, as 0xRRGGBB. */
object TerminalPalette {
    val XTERM16 = intArrayOf(
        0x1E1E1E, 0xCD3131, 0x0DBC79, 0xE5E510, 0x2472C8, 0xBC3FBC, 0x11A8CD, 0xE5E5E5,
        0x666666, 0xF14C4C, 0x23D18B, 0xF5F543, 0x3B8EEA, 0xD670D6, 0x29B8DB, 0xFFFFFF,
    )
    val LIGHT16 = intArrayOf(
        0x000000, 0xC72E2E, 0x0F8A5F, 0x9A7B00, 0x1F5FBF, 0xA23BA2, 0x0E7C99, 0x8A8A8A,
        0x555555, 0xE04848, 0x14A372, 0xB59200, 0x3070D8, 0xBA4DBA, 0x1690B0, 0x3A3A3A,
    )
}

/** One row of cells. A code of 0 is blank; [WIDE_TAIL] is the second half of a double-width character. */
class TerminalLine(cols: Int) {
    var codes = IntArray(cols)
        private set
    var styles = LongArray(cols)
        private set

    /** The row ran on into the next one (autowrap), so copied text joins them without a break. */
    var wrapped = false

    val size: Int get() = codes.size

    fun resize(cols: Int) {
        if (cols == codes.size) return
        codes = codes.copyOf(cols)
        styles = styles.copyOf(cols)
    }

    fun clear(from: Int, to: Int, style: Long) {
        for (i in from.coerceAtLeast(0) until to.coerceAtMost(codes.size)) {
            codes[i] = 0
            styles[i] = style
        }
    }

    /** The text of columns [from] until [to], trailing blanks dropped. */
    fun text(from: Int = 0, to: Int = codes.size): String {
        val sb = StringBuilder()
        for (i in from.coerceAtLeast(0) until to.coerceAtMost(codes.size)) {
            val c = codes[i]
            when {
                c == WIDE_TAIL -> Unit
                c == 0 -> sb.append(' ')
                else -> appendCodePoint(sb, c)
            }
        }
        return sb.trimEnd(' ').toString()
    }

    fun copy(): TerminalLine = TerminalLine(0).also {
        it.codes = codes.copyOf()
        it.styles = styles.copyOf()
        it.wrapped = wrapped
    }

    companion object {
        const val WIDE_TAIL = -1
    }
}

internal fun appendCodePoint(sb: StringBuilder, cp: Int) {
    if (cp < 0x10000) {
        sb.append(cp.toChar())
    } else {
        val v = cp - 0x10000
        sb.append((0xD800 + (v shr 10)).toChar())
        sb.append((0xDC00 + (v and 0x3FF)).toChar())
    }
}

/** How many cells [cp] takes: 0 for combining marks, 2 for East Asian wide and emoji, else 1. */
fun terminalCharWidth(cp: Int): Int = when {
    cp < 0x300 -> 1
    cp in 0x300..0x36F || cp in 0x200B..0x200F || cp in 0x20D0..0x20FF || cp in 0xFE00..0xFE0F || cp == 0x200D -> 0
    cp in 0x1100..0x115F || cp in 0x2E80..0x303E || cp in 0x3041..0x33FF || cp in 0x3400..0x4DBF ||
        cp in 0x4E00..0x9FFF || cp in 0xA000..0xA4CF || cp in 0xAC00..0xD7A3 || cp in 0xF900..0xFAFF ||
        cp in 0xFE30..0xFE4F || cp in 0xFF00..0xFF60 || cp in 0xFFE0..0xFFE6 || cp in 0x1F300..0x1F64F ||
        cp in 0x1F900..0x1F9FF || cp in 0x20000..0x3FFFD -> 2
    else -> 1
}

/**
 * A small xterm-compatible terminal: it reads the bytes a program on the gateway writes (UTF-8 text, C0 controls,
 * ESC/CSI/OSC sequences) into a grid of cells with a scrollback, the way xterm.js does for Hermes Desktop's terminal
 * pane. It covers what shells, `hermes --tui` (Ink) and tmux use: cursor moves, erase, insert/delete, scroll regions,
 * SGR colours (16, 256, true colour), the alternate screen, DEC line drawing, bracketed paste and mouse modes. Answers
 * to the program's queries (cursor position, device attributes) go out through [respond].
 *
 * Not thread-safe: feed and read on one thread.
 */
class TerminalEmulator(
    cols: Int = 80,
    rows: Int = 24,
    val scrollbackMax: Int = 5_000,
    private val respond: (String) -> Unit = {},
) {
    var cols = cols.coerceAtLeast(2)
        private set
    var rows = rows.coerceAtLeast(2)
        private set

    private var main = MutableList(this.rows) { TerminalLine(this.cols) }
    private var alt: MutableList<TerminalLine>? = null
    private val history = ArrayDeque<TerminalLine>()
    private val screen: MutableList<TerminalLine> get() = alt ?: main

    /** The program is on the alternate screen (a full-screen app: tmux, the TUI, vim): no scrollback there. */
    val altScreen: Boolean get() = alt != null

    /** Lines kept above the screen (main screen only). */
    val scrollbackSize: Int get() = if (alt != null) 0 else history.size

    var cursorX = 0
        private set
    var cursorY = 0
        private set
    var cursorVisible = true
        private set
    private var wrapPending = false
    private var style = 0L
    private var scrollTop = 0
    private var scrollBottom = this.rows - 1
    private var originMode = false
    private var autoWrap = true
    private var insertMode = false

    /** Arrow keys send `ESC O x` (DECCKM): vim, less and tmux ask for it. */
    var appCursorKeys = false
        private set

    /** Pastes are wrapped in `ESC [200~ … ESC [201~` (mode 2004). */
    var bracketedPaste = false
        private set

    /** Mouse reporting the program asked for (1000, 1002, 1003; 0 none). */
    var mouseTracking = 0
        private set

    /** Mouse reports in SGR form (mode 1006). */
    var mouseSgr = false
        private set

    /** The window title the program set (OSC 0/2), or null. */
    var title: String? = null
        private set

    /** Bumped on every change, for a view to redraw. */
    var version = 0L
        private set

    /** The default colours, for the program's colour queries (OSC 10/11). */
    var defaultForeground = 0xD4D4D4
    var defaultBackground = 0x141414

    private var tabStops = BooleanArray(this.cols) { it % 8 == 0 && it > 0 }
    private var g0Graphics = false
    private var g1Graphics = false
    private var shifted = false

    private class Saved(val x: Int, val y: Int, val style: Long, val origin: Boolean, val autoWrap: Boolean, val g0: Boolean, val g1: Boolean, val shifted: Boolean)
    private var savedMain: Saved? = null
    private var savedAlt: Saved? = null

    // Parser.
    private var state = GROUND
    private val params = StringBuilder()
    private var intermediate: Char? = null
    private var privateMarker: Char? = null
    private val osc = StringBuilder()
    private var stringEscape = false
    private var utf8Need = 0
    private var utf8Code = 0
    private var utf8Min = 0
    private var lastPrinted = 0

    /** Reads [bytes] (UTF-8, split anywhere) from the program. */
    fun feed(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        for (i in offset until offset + length) {
            val b = bytes[i].toInt() and 0xFF
            if (utf8Need > 0) {
                if (b and 0xC0 == 0x80) {
                    utf8Code = (utf8Code shl 6) or (b and 0x3F)
                    if (--utf8Need == 0) {
                        process(if (utf8Code < utf8Min || utf8Code in 0xD800..0xDFFF || utf8Code > 0x10FFFF) 0xFFFD else utf8Code)
                    }
                    continue
                }
                utf8Need = 0
                process(0xFFFD)
            }
            when {
                b < 0x80 -> process(b)
                b and 0xE0 == 0xC0 -> { utf8Need = 1; utf8Code = b and 0x1F; utf8Min = 0x80 }
                b and 0xF0 == 0xE0 -> { utf8Need = 2; utf8Code = b and 0x0F; utf8Min = 0x800 }
                b and 0xF8 == 0xF0 -> { utf8Need = 3; utf8Code = b and 0x07; utf8Min = 0x10000 }
                else -> process(0xFFFD)
            }
        }
        version++
    }

    /** Reads [text] from the program (a text frame). */
    fun feed(text: String) {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                process(((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000)
                i += 2
            } else {
                process(c.code)
                i++
            }
        }
        version++
    }

    // ---- Reading ----

    /** The line [index] counts from the top of the scrollback (main screen) or the screen (alternate screen). */
    fun line(index: Int): TerminalLine {
        val back = scrollbackSize
        return if (index < back) history[index] else screen[(index - back).coerceIn(0, rows - 1)]
    }

    /** All lines, scrollback then screen. */
    val lineCount: Int get() = scrollbackSize + rows

    /** The text from ([startLine], [startCol]) to ([endLine], [endCol]) inclusive, wrapped rows joined. */
    fun text(startLine: Int, startCol: Int, endLine: Int, endCol: Int): String {
        val sb = StringBuilder()
        val last = endLine.coerceAtMost(lineCount - 1)
        for (i in startLine.coerceAtLeast(0)..last) {
            val l = line(i)
            val from = if (i == startLine) startCol else 0
            val to = if (i == endLine) endCol + 1 else l.size
            sb.append(l.text(from, to))
            if (i != last && !l.wrapped) sb.append('\n')
        }
        return sb.toString().trimEnd('\n')
    }

    /** What the screen shows, one string per row (tests, accessibility). */
    fun screenText(): List<String> = screen.map { it.text() }

    // ---- Resize and reset ----

    fun resize(newCols: Int, newRows: Int) {
        val c = newCols.coerceIn(2, 1000)
        val r = newRows.coerceIn(2, 500)
        if (c == cols && r == rows) return
        if (c != cols) {
            main.forEach { it.resize(c) }
            alt?.forEach { it.resize(c) }
            history.forEach { it.resize(c) }
            tabStops = BooleanArray(c) { it % 8 == 0 && it > 0 }
        }
        cols = c
        resizeRows(main, r, isMain = true)
        alt?.let { resizeRows(it, r, isMain = false) }
        rows = r
        scrollTop = 0
        scrollBottom = r - 1
        cursorX = cursorX.coerceIn(0, c - 1)
        cursorY = cursorY.coerceIn(0, r - 1)
        wrapPending = false
        version++
    }

    private fun resizeRows(lines: MutableList<TerminalLine>, newRows: Int, isMain: Boolean) {
        val onThis = (lines === screen)
        if (newRows < lines.size) {
            // Rows below the cursor go first, then rows at the top, into the scrollback.
            while (lines.size > newRows && (!onThis || lines.size - 1 > cursorY)) lines.removeAt(lines.size - 1)
            while (lines.size > newRows) {
                val top = lines.removeAt(0)
                if (isMain) pushHistory(top)
                if (onThis) cursorY--
            }
        } else {
            while (lines.size < newRows) {
                if (isMain && onThis && history.isNotEmpty()) {
                    lines.add(0, history.removeLast())
                    cursorY++
                } else {
                    lines.add(TerminalLine(cols))
                }
            }
        }
        if (onThis) cursorY = cursorY.coerceIn(0, newRows - 1)
    }

    /** Clears everything, scrollback too: a new program, or a replay that brings its history again. */
    fun reset() {
        main = MutableList(rows) { TerminalLine(cols) }
        alt = null
        history.clear()
        cursorX = 0
        cursorY = 0
        cursorVisible = true
        wrapPending = false
        style = 0L
        scrollTop = 0
        scrollBottom = rows - 1
        originMode = false
        autoWrap = true
        insertMode = false
        appCursorKeys = false
        bracketedPaste = false
        mouseTracking = 0
        mouseSgr = false
        title = null
        g0Graphics = false
        g1Graphics = false
        shifted = false
        savedMain = null
        savedAlt = null
        state = GROUND
        tabStops = BooleanArray(cols) { it % 8 == 0 && it > 0 }
        version++
    }

    // ---- Parser ----

    private fun process(cp: Int) {
        when (state) {
            GROUND -> if (cp < 0x20 || cp == 0x7F) control(cp) else print(cp)
            ESCAPE -> escape(cp)
            ESCAPE_INTER -> escapeIntermediate(cp)
            CSI -> csiByte(cp)
            OSC -> oscByte(cp)
            IGNORE_STRING -> ignoreStringByte(cp)
        }
    }

    private fun control(cp: Int) {
        when (cp) {
            0x07 -> Unit
            0x08 -> { if (cursorX > 0) cursorX--; wrapPending = false }
            0x09 -> tab(1)
            0x0A, 0x0B, 0x0C -> { lineFeed(); }
            0x0D -> { cursorX = 0; wrapPending = false }
            0x0E -> shifted = true
            0x0F -> shifted = false
            0x1B -> { state = ESCAPE; intermediate = null }
            else -> Unit
        }
    }

    private fun escape(cp: Int) {
        state = GROUND
        when (cp.toChar()) {
            '[' -> { state = CSI; params.setLength(0); intermediate = null; privateMarker = null }
            ']' -> { state = OSC; osc.setLength(0); stringEscape = false }
            'P', 'X', '^', '_' -> { state = IGNORE_STRING; stringEscape = false }
            '(', ')', '*', '+', '#', '%', ' ' -> { state = ESCAPE_INTER; intermediate = cp.toChar() }
            '7' -> saveCursor()
            '8' -> restoreCursor()
            'D' -> lineFeed()
            'E' -> { cursorX = 0; lineFeed() }
            'M' -> reverseIndex()
            'H' -> if (cursorX in 0 until cols) tabStops[cursorX] = true
            'c' -> reset()
            '=', '>' -> Unit
            '\\' -> Unit
            else -> if (cp < 0x20) control(cp)
        }
    }

    private fun escapeIntermediate(cp: Int) {
        state = GROUND
        when (intermediate) {
            '(' -> g0Graphics = cp == '0'.code
            ')' -> g1Graphics = cp == '0'.code
            '#' -> if (cp == '8'.code) screen.forEach { l -> for (i in 0 until cols) { l.codes[i] = 'E'.code; l.styles[i] = 0 } }
            else -> Unit
        }
    }

    private fun csiByte(cp: Int) {
        when {
            cp == 0x1B -> { state = ESCAPE; intermediate = null }
            cp < 0x20 -> control(cp)
            cp in 0x30..0x3F -> {
                if (params.isEmpty() && privateMarker == null && cp in 0x3C..0x3F) privateMarker = cp.toChar()
                else params.append(cp.toChar())
            }
            cp in 0x20..0x2F -> intermediate = cp.toChar()
            cp in 0x40..0x7E -> { state = GROUND; csi(cp.toChar()) }
            else -> state = GROUND
        }
    }

    private fun oscByte(cp: Int) {
        if (stringEscape) {
            stringEscape = false
            if (cp == '\\'.code) { state = GROUND; oscDone(); return }
            state = GROUND
            oscDone()
            process(0x1B)
            process(cp)
            return
        }
        when (cp) {
            0x07 -> { state = GROUND; oscDone() }
            0x1B -> stringEscape = true
            else -> if (osc.length < 4096) appendCodePoint(osc, cp)
        }
    }

    private fun ignoreStringByte(cp: Int) {
        if (stringEscape) {
            stringEscape = false
            if (cp == '\\'.code) state = GROUND
            return
        }
        when (cp) {
            0x07 -> state = GROUND
            0x1B -> stringEscape = true
        }
    }

    private fun oscDone() {
        val text = osc.toString()
        val split = text.indexOf(';')
        val command = (if (split < 0) text else text.substring(0, split)).toIntOrNull() ?: return
        val arg = if (split < 0) "" else text.substring(split + 1)
        when (command) {
            0, 2 -> title = arg.take(200)
            10, 11 -> if (arg == "?") {
                val rgb = if (command == 10) defaultForeground else defaultBackground
                fun hex(v: Int) = ((v and 0xFF) * 0x101).toString(16).padStart(4, '0')
                respond("\u001b]$command;rgb:${hex(rgb shr 16)}/${hex(rgb shr 8)}/${hex(rgb)}\u001b\\")
            }
        }
    }

    // ---- Printing ----

    private fun print(input: Int) {
        var cp = input
        val graphics = if (shifted) g1Graphics else g0Graphics
        if (graphics && cp in 0x60..0x7E) cp = DEC_GRAPHICS[cp - 0x60].code
        val width = terminalCharWidth(cp)
        if (width == 0) return
        if (wrapPending) {
            if (autoWrap) {
                screen[cursorY].wrapped = true
                cursorX = 0
                lineFeed()
            }
            wrapPending = false
        }
        if (width == 2 && cursorX == cols - 1) {
            if (autoWrap) {
                screen[cursorY].codes[cursorX] = 0
                screen[cursorY].wrapped = true
                cursorX = 0
                lineFeed()
            } else {
                return
            }
        }
        val line = screen[cursorY]
        if (insertMode) shiftRight(line, cursorX, width)
        clearWideAt(line, cursorX)
        line.codes[cursorX] = cp
        line.styles[cursorX] = style
        if (width == 2) {
            clearWideAt(line, cursorX + 1)
            line.codes[cursorX + 1] = TerminalLine.WIDE_TAIL
            line.styles[cursorX + 1] = style
        }
        lastPrinted = cp
        cursorX += width
        if (cursorX >= cols) {
            cursorX = cols - 1
            wrapPending = true
        }
    }

    /** Writing over half of a wide character blanks its other half. */
    private fun clearWideAt(line: TerminalLine, x: Int) {
        if (x !in 0 until cols) return
        if (line.codes[x] == TerminalLine.WIDE_TAIL && x > 0) line.codes[x - 1] = 0
        if (x + 1 < cols && line.codes[x + 1] == TerminalLine.WIDE_TAIL && line.codes[x] != TerminalLine.WIDE_TAIL) line.codes[x + 1] = 0
    }

    private fun shiftRight(line: TerminalLine, at: Int, n: Int) {
        for (i in cols - 1 downTo at + n) {
            line.codes[i] = line.codes[i - n]
            line.styles[i] = line.styles[i - n]
        }
        line.clear(at, (at + n).coerceAtMost(cols), TerminalStyle.eraseOf(style))
    }

    private fun tab(n: Int) {
        repeat(n) {
            var x = cursorX + 1
            while (x < cols - 1 && !tabStops[x]) x++
            cursorX = x.coerceAtMost(cols - 1)
        }
        wrapPending = false
    }

    private fun backTab(n: Int) {
        repeat(n) {
            var x = cursorX - 1
            while (x > 0 && !tabStops[x]) x--
            cursorX = x.coerceAtLeast(0)
        }
        wrapPending = false
    }

    private fun lineFeed() {
        wrapPending = false
        if (cursorY == scrollBottom) scrollUp(1) else if (cursorY < rows - 1) cursorY++
    }

    private fun reverseIndex() {
        wrapPending = false
        if (cursorY == scrollTop) scrollDown(1) else if (cursorY > 0) cursorY--
    }

    private fun pushHistory(line: TerminalLine) {
        if (scrollbackMax <= 0) return
        history.addLast(line)
        while (history.size > scrollbackMax) history.removeFirst()
    }

    private fun scrollUp(n: Int) {
        val count = n.coerceIn(0, scrollBottom - scrollTop + 1)
        val keep = alt == null && scrollTop == 0
        repeat(count) {
            val gone = screen.removeAt(scrollTop)
            if (keep) pushHistory(gone)
            screen.add(scrollBottom, blankLine())
        }
    }

    private fun scrollDown(n: Int) {
        val count = n.coerceIn(0, scrollBottom - scrollTop + 1)
        repeat(count) {
            screen.removeAt(scrollBottom)
            screen.add(scrollTop, blankLine())
        }
    }

    private fun blankLine() = TerminalLine(cols).also { it.clear(0, cols, TerminalStyle.eraseOf(style)) }

    // ---- CSI ----

    private fun csi(final: Char) {
        val p = parseParams()
        fun arg(i: Int, default: Int = 1): Int = p.getOrNull(i)?.firstOrNull()?.takeIf { it > 0 } ?: default
        fun raw(i: Int): Int = p.getOrNull(i)?.firstOrNull() ?: -1
        val marker = privateMarker
        if (marker == '?') {
            when (final) {
                'h' -> p.forEach { setPrivateMode(it.firstOrNull() ?: -1, true) }
                'l' -> p.forEach { setPrivateMode(it.firstOrNull() ?: -1, false) }
            }
            return
        }
        if (marker == '>') {
            if (final == 'c') respond("\u001b[>0;276;0c")
            return
        }
        if (marker != null) return
        if (intermediate != null) return // DECSCUSR (`CSI n SP q`) and others: no effect here.
        when (final) {
            '@' -> { val line = screen[cursorY]; shiftRight(line, cursorX, arg(0).coerceAtMost(cols - cursorX)); wrapPending = false }
            'A' -> moveTo(cursorX, (cursorY - arg(0)).coerceAtLeast(if (cursorY >= scrollTop) scrollTop else 0))
            'B' -> moveTo(cursorX, (cursorY + arg(0)).coerceAtMost(if (cursorY <= scrollBottom) scrollBottom else rows - 1))
            'C', 'a' -> moveTo(cursorX + arg(0), cursorY)
            'D' -> moveTo(cursorX - arg(0), cursorY)
            'E' -> moveTo(0, (cursorY + arg(0)).coerceAtMost(scrollBottom))
            'F' -> moveTo(0, (cursorY - arg(0)).coerceAtLeast(scrollTop))
            'G', '`' -> moveTo(arg(0) - 1, cursorY)
            'H', 'f' -> cursorPosition(arg(0), arg(1))
            'I' -> tab(arg(0))
            'Z' -> backTab(arg(0))
            'J' -> eraseDisplay(raw(0).coerceAtLeast(0))
            'K' -> eraseLine(raw(0).coerceAtLeast(0))
            'L' -> if (cursorY in scrollTop..scrollBottom) {
                repeat(arg(0).coerceAtMost(scrollBottom - cursorY + 1)) {
                    screen.removeAt(scrollBottom)
                    screen.add(cursorY, blankLine())
                }
                cursorX = 0; wrapPending = false
            }
            'M' -> if (cursorY in scrollTop..scrollBottom) {
                repeat(arg(0).coerceAtMost(scrollBottom - cursorY + 1)) {
                    screen.removeAt(cursorY)
                    screen.add(scrollBottom, blankLine())
                }
                cursorX = 0; wrapPending = false
            }
            'P' -> {
                val line = screen[cursorY]
                val n = arg(0).coerceAtMost(cols - cursorX)
                for (i in cursorX until cols - n) { line.codes[i] = line.codes[i + n]; line.styles[i] = line.styles[i + n] }
                line.clear(cols - n, cols, TerminalStyle.eraseOf(style))
                wrapPending = false
            }
            'S' -> scrollUp(arg(0))
            'T' -> scrollDown(arg(0))
            'X' -> { screen[cursorY].clear(cursorX, cursorX + arg(0), TerminalStyle.eraseOf(style)); wrapPending = false }
            'b' -> if (lastPrinted != 0) repeat(arg(0).coerceAtMost(cols * rows)) { print(lastPrinted) }
            'c' -> if (raw(0) <= 0) respond("\u001b[?1;2c")
            'd' -> moveTo(cursorX, (if (originMode) scrollTop else 0) + arg(0) - 1, clampOrigin = true)
            'e' -> moveTo(cursorX, cursorY + arg(0))
            'g' -> when (raw(0).coerceAtLeast(0)) {
                0 -> if (cursorX in 0 until cols) tabStops[cursorX] = false
                3 -> tabStops.fill(false)
            }
            'h' -> p.forEach { if (it.firstOrNull() == 4) insertMode = true }
            'l' -> p.forEach { if (it.firstOrNull() == 4) insertMode = false }
            'm' -> sgr(p)
            'n' -> when (raw(0)) {
                5 -> respond("\u001b[0n")
                6 -> respond("\u001b[${cursorY - (if (originMode) scrollTop else 0) + 1};${cursorX + 1}R")
            }
            'r' -> {
                val top = arg(0) - 1
                val bottom = (p.getOrNull(1)?.firstOrNull()?.takeIf { it > 0 } ?: rows) - 1
                if (top < bottom && bottom < rows) {
                    scrollTop = top
                    scrollBottom = bottom
                } else if (raw(0) <= 0 && p.size <= 1) {
                    scrollTop = 0
                    scrollBottom = rows - 1
                }
                cursorPosition(1, 1)
            }
            's' -> saveCursor()
            'u' -> restoreCursor()
            else -> Unit
        }
    }

    /** Parameters split on `;`, each with its `:` sub-parameters; a missing number is -1. */
    private fun parseParams(): List<IntArray> {
        if (params.isEmpty()) return emptyList()
        return params.split(';').map { group ->
            group.split(':').map { it.toIntOrNull()?.coerceAtMost(65_535) ?: -1 }.toIntArray()
        }
    }

    private fun moveTo(x: Int, y: Int, clampOrigin: Boolean = false) {
        cursorX = x.coerceIn(0, cols - 1)
        cursorY = if (clampOrigin && originMode) y.coerceIn(scrollTop, scrollBottom) else y.coerceIn(0, rows - 1)
        wrapPending = false
    }

    private fun cursorPosition(row: Int, col: Int) {
        if (originMode) moveTo(col - 1, scrollTop + row - 1, clampOrigin = true) else moveTo(col - 1, row - 1)
    }

    private fun eraseDisplay(mode: Int) {
        val erase = TerminalStyle.eraseOf(style)
        when (mode) {
            0 -> {
                screen[cursorY].clear(cursorX, cols, erase)
                for (y in cursorY + 1 until rows) screen[y].also { it.clear(0, cols, erase); it.wrapped = false }
            }
            1 -> {
                for (y in 0 until cursorY) screen[y].also { it.clear(0, cols, erase); it.wrapped = false }
                screen[cursorY].clear(0, cursorX + 1, erase)
            }
            2 -> screen.forEach { it.clear(0, cols, erase); it.wrapped = false }
            3 -> if (alt == null) history.clear()
        }
        wrapPending = false
    }

    private fun eraseLine(mode: Int) {
        val erase = TerminalStyle.eraseOf(style)
        val line = screen[cursorY]
        when (mode) {
            0 -> { line.clear(cursorX, cols, erase); line.wrapped = false }
            1 -> line.clear(0, cursorX + 1, erase)
            2 -> { line.clear(0, cols, erase); line.wrapped = false }
        }
        wrapPending = false
    }

    private fun setPrivateMode(mode: Int, on: Boolean) {
        when (mode) {
            1 -> appCursorKeys = on
            6 -> { originMode = on; cursorPosition(1, 1) }
            7 -> autoWrap = on
            25 -> cursorVisible = on
            47, 1047 -> setAlt(on, clear = mode == 1047 && on)
            1048 -> if (on) saveCursor() else restoreCursor()
            1049 -> if (on) {
                saveCursor()
                setAlt(true, clear = true)
            } else {
                setAlt(false, clear = false)
                restoreCursor()
            }
            1000, 1002, 1003 -> mouseTracking = if (on) mode else 0
            1006 -> mouseSgr = on
            2004 -> bracketedPaste = on
        }
    }

    private fun setAlt(on: Boolean, clear: Boolean) {
        if (on) {
            if (alt == null) alt = MutableList(rows) { TerminalLine(cols) }
            else if (clear) alt?.forEach { it.clear(0, cols, 0L); it.wrapped = false }
        } else {
            alt = null
        }
        scrollTop = 0
        scrollBottom = rows - 1
        wrapPending = false
    }

    private fun saveCursor() {
        val s = Saved(cursorX, cursorY, style, originMode, autoWrap, g0Graphics, g1Graphics, shifted)
        if (alt != null) savedAlt = s else savedMain = s
    }

    private fun restoreCursor() {
        val s = (if (alt != null) savedAlt else savedMain)
        if (s == null) {
            moveTo(0, 0)
            return
        }
        cursorX = s.x.coerceIn(0, cols - 1)
        cursorY = s.y.coerceIn(0, rows - 1)
        style = s.style
        originMode = s.origin
        autoWrap = s.autoWrap
        g0Graphics = s.g0
        g1Graphics = s.g1
        shifted = s.shifted
        wrapPending = false
    }

    private fun sgr(p: List<IntArray>) {
        if (p.isEmpty()) {
            style = 0L
            return
        }
        var i = 0
        var flags = TerminalStyle.flags(style)
        while (i < p.size) {
            val group = p[i]
            val code = group.firstOrNull() ?: -1
            when (code) {
                -1, 0 -> { style = 0L; flags = 0 }
                1 -> flags = flags or TerminalStyle.BOLD
                2 -> flags = flags or TerminalStyle.DIM
                3 -> flags = flags or TerminalStyle.ITALIC
                4 -> flags = if (group.size > 1 && group[1] == 0) flags and TerminalStyle.UNDERLINE.inv() else flags or TerminalStyle.UNDERLINE
                7 -> flags = flags or TerminalStyle.INVERSE
                8 -> flags = flags or TerminalStyle.HIDDEN
                9 -> flags = flags or TerminalStyle.STRIKE
                21 -> flags = flags or TerminalStyle.UNDERLINE
                22 -> flags = flags and (TerminalStyle.BOLD or TerminalStyle.DIM).inv()
                23 -> flags = flags and TerminalStyle.ITALIC.inv()
                24 -> flags = flags and TerminalStyle.UNDERLINE.inv()
                27 -> flags = flags and TerminalStyle.INVERSE.inv()
                28 -> flags = flags and TerminalStyle.HIDDEN.inv()
                29 -> flags = flags and TerminalStyle.STRIKE.inv()
                in 30..37 -> style = TerminalStyle.withForeground(style, code - 30)
                39 -> style = TerminalStyle.withForeground(style, TerminalStyle.DEFAULT_COLOR)
                in 40..47 -> style = TerminalStyle.withBackground(style, code - 40)
                49 -> style = TerminalStyle.withBackground(style, TerminalStyle.DEFAULT_COLOR)
                in 90..97 -> style = TerminalStyle.withForeground(style, code - 90 + 8)
                in 100..107 -> style = TerminalStyle.withBackground(style, code - 100 + 8)
                38, 48, 58 -> {
                    val (spec, used) = extendedColor(p, i)
                    if (spec != null) {
                        if (code == 38) style = TerminalStyle.withForeground(style, spec)
                        else if (code == 48) style = TerminalStyle.withBackground(style, spec)
                    }
                    i += used
                }
            }
            i++
        }
        style = TerminalStyle.withFlags(style, flags)
    }

    /** A 38/48 colour at [at]: its spec and how many more `;` groups it used (0 for the `:` form). */
    private fun extendedColor(p: List<IntArray>, at: Int): Pair<Int?, Int> {
        val group = p[at]
        if (group.size > 1) {
            // Colon form: 38:5:n or 38:2:[colourspace:]r:g:b.
            return when (group[1]) {
                5 -> group.getOrNull(2)?.takeIf { it in 0..255 } to 0
                2 -> {
                    val rgb = if (group.size >= 6) group.copyOfRange(group.size - 3, group.size) else group.copyOfRange(2, group.size)
                    if (rgb.size == 3 && rgb.all { it in 0..255 }) (TerminalStyle.TRUE_COLOR or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]) to 0
                    else null to 0
                }
                else -> null to 0
            }
        }
        val kind = p.getOrNull(at + 1)?.firstOrNull()
        return when (kind) {
            5 -> p.getOrNull(at + 2)?.firstOrNull()?.takeIf { it in 0..255 } to 2
            2 -> {
                val r = p.getOrNull(at + 2)?.firstOrNull() ?: -1
                val g = p.getOrNull(at + 3)?.firstOrNull() ?: -1
                val b = p.getOrNull(at + 4)?.firstOrNull() ?: -1
                if (r in 0..255 && g in 0..255 && b in 0..255) (TerminalStyle.TRUE_COLOR or (r shl 16) or (g shl 8) or b) to 4 else null to 4
            }
            else -> null to 0
        }
    }

    private companion object {
        const val GROUND = 0
        const val ESCAPE = 1
        const val ESCAPE_INTER = 2
        const val CSI = 3
        const val OSC = 4
        const val IGNORE_STRING = 5

        /** DEC special graphics for `` ` `` through `~` (line drawing, as tmux draws its borders). */
        const val DEC_GRAPHICS = "◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·"
    }
}
