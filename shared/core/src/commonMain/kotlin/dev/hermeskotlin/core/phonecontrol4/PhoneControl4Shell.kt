package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.phone.PhoneToolException

/**
 * The only commands Luna's Shizuku service runs, with the shell's rights: taps, swipes, a few keys and plain text through
 * `input`, and pulling down the notification shade. Nothing else: no shell (`sh -c`), no `am`, `pm`, `cmd package`,
 * `settings` or `rm`. The UI dump, the screenshot and the window list are fixed commands inside the service itself. The
 * service checks every command with [allowed] again, so a bug on the app's side can't widen it.
 */
object PhoneControl4Shell {
    /** The key codes it may press: Home, Back, Enter, Recents, Wake. */
    val KEYS: Map<ControlKey, Int> = mapOf(ControlKey.Home to 3, ControlKey.Back to 4, ControlKey.Enter to 66, ControlKey.Recents to 187)
    const val KEY_WAKEUP = 224
    private val KEY_CODES = setOf(3, 4, 66, 187, KEY_WAKEUP)

    const val LONG_PRESS_MS = 600

    fun tap(x: Float, y: Float): List<String> = listOf("input", "tap", px(x), px(y))

    fun longPress(x: Float, y: Float): List<String> = listOf("input", "swipe", px(x), px(y), px(x), px(y), LONG_PRESS_MS.toString())

    fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Int): List<String> =
        listOf("input", "swipe", px(x), px(y), px(x2), px(y2), ms.coerceIn(50, 3_000).toString())

    fun key(key: ControlKey): List<String> = when (key) {
        ControlKey.Notifications -> listOf("cmd", "statusbar", "expand-notifications")
        else -> listOf("input", "keyevent", KEYS.getValue(key).toString())
    }

    fun wake(): List<String> = listOf("input", "keyevent", KEY_WAKEUP.toString())

    /**
     * `input text` for [text]: it types printable ASCII only, and reads `%s` as a space. Anything else can't go this
     * way, which the agent is told.
     */
    fun text(text: String): List<String> {
        if (text.isEmpty()) throw PhoneToolException("type needs the text.")
        if (text.any { it.code !in 0x20..0x7e }) {
            throw PhoneToolException("Through Shizuku Luna types plain ASCII only (no accents, emoji, other scripts or new lines). Turn on Luna's control service for those.")
        }
        if ("%s" in text) throw PhoneToolException("Through Shizuku Luna can't type \"%s\".")
        return listOf("input", "text", text.replace(" ", "%s"))
    }

    /** A swipe that moves the list in [bounds] (or the screen [width]×[height]) one page [direction]. */
    fun scroll(direction: ControlDirection, bounds: ControlBounds?, width: Int, height: Int): List<String> {
        val box = bounds ?: ControlBounds(0, height / 5, width, height * 4 / 5)
        val cx = box.centerX.toFloat()
        val cy = box.centerY.toFloat()
        val dx = (box.right - box.left) * 0.35f
        val dy = (box.bottom - box.top) * 0.35f
        // A finger moves the other way to the content: to see what's below, it swipes up.
        return when (direction) {
            ControlDirection.Down -> swipe(cx, cy + dy, cx, cy - dy, 350)
            ControlDirection.Up -> swipe(cx, cy - dy, cx, cy + dy, 350)
            ControlDirection.Right -> swipe(cx + dx, cy, cx - dx, cy, 350)
            ControlDirection.Left -> swipe(cx - dx, cy, cx + dx, cy, 350)
        }
    }

    /** Whether the service may run [argv]: exactly one of the forms above, numbers where numbers go. */
    fun allowed(argv: List<String>): Boolean {
        if (argv.isEmpty() || argv.size > 8 || argv.any { it.length > MAX_TYPE_CHARS * 2 || '\u0000' in it }) return false
        return when (argv[0]) {
            "input" -> when (argv.getOrNull(1)) {
                "tap" -> argv.size == 4 && argv.drop(2).all(::isPixel)
                "swipe" -> argv.size == 7 && argv.subList(2, 6).all(::isPixel) && argv[6].toIntOrNull()?.let { it in 50..3_000 } == true
                "keyevent" -> argv.size == 3 && argv[2].toIntOrNull() in KEY_CODES
                "text" -> argv.size == 3 && argv[2].isNotEmpty() && argv[2].all { it.code in 0x21..0x7e }
                else -> false
            }
            "cmd" -> argv == listOf("cmd", "statusbar", "expand-notifications")
            else -> false
        }
    }

    private fun isPixel(s: String): Boolean = s.toIntOrNull()?.let { it in 0..20_000 } == true

    private fun px(v: Float): String = v.toInt().coerceIn(0, 20_000).toString()

    /**
     * The app in front and whether its window is marked secure, from `dumpsys window windows`: the focused window's
     * block (`Window #n Window{hash u0 pkg/Activity}:`) and its `mAttrs` flags (`fl=… SECURE …`). Null parts when the
     * output doesn't say (a dump in another shape): Luna then treats the window as possibly secure only for screenshots.
     */
    fun focusedWindow(dumpsys: String): Pair<String?, Boolean?> {
        val focusLine = dumpsys.lineSequence().firstOrNull { "mCurrentFocus=Window{" in it } ?: return null to null
        val token = focusLine.substringAfter("mCurrentFocus=Window{").substringBefore('}').trim()
        // "1a2b3c u0 org.fixture.app/org.fixture.app.Main": the hash, then the package before the slash.
        val parts = token.split(' ').filter { it.isNotEmpty() }
        val hash = parts.firstOrNull() ?: return null to null
        val app = parts.getOrNull(2)?.substringBefore('/')?.takeIf { it.isNotEmpty() }
        val lines = dumpsys.lines()
        val start = lines.indexOfFirst { it.trimStart().startsWith("Window #") && "Window{$hash " in it }
        if (start < 0) return app to null
        for (i in start + 1 until lines.size) {
            val line = lines[i]
            if (line.trimStart().startsWith("Window #")) break
            // "fl=LAYOUT_IN_SCREEN SECURE HARDWARE_ACCELERATED" on a line of its own, or after mAttrs; pfl= is another set.
            val at = when {
                line.trimStart().startsWith("fl=") -> line.indexOf("fl=")
                " fl=" in line -> line.indexOf(" fl=") + 1
                else -> -1
            }
            if (at < 0) continue
            val flags = line.substring(at + 3).substringBefore(" pfl=").substringBefore(" vsysui=")
            return app to flags.split(' ', '|').any { it == "SECURE" }
        }
        return app to null
    }
}
