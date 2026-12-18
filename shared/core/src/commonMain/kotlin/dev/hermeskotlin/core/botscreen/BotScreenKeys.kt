package dev.hermeskotlin.core.botscreen

/**
 * The keys of the bot's screen that have no character, named the way VNC names them (an X11 key symbol). A printable
 * character is its own key symbol, so a phone keyboard's letters need no table. From Giton22/kyllene PR #319 (MIT);
 * the modifiers and Ctrl+Alt+Del keys follow PR #321's phone controls.
 */
enum class BotScreenKey(val keysym: Int) {
    Enter(0xFF0D),
    Backspace(0xFF08),
    Tab(0xFF09),
    Escape(0xFF1B),
    Left(0xFF51),
    Right(0xFF53),
    Up(0xFF52),
    Down(0xFF54),
    Home(0xFF50),
    End(0xFF57),
    PageUp(0xFF55),
    PageDown(0xFF56),
    Delete(0xFFFF),
    Insert(0xFF63),
    F1(0xFFBE), F2(0xFFBF), F3(0xFFC0), F4(0xFFC1), F5(0xFFC2), F6(0xFFC3),
    F7(0xFFC4), F8(0xFFC5), F9(0xFFC6), F10(0xFFC7), F11(0xFFC8), F12(0xFFC9),
}

/** A key held down while another is pressed: the bar's sticky Ctrl, Alt, Shift and Super. */
enum class BotScreenModifier(val keysym: Int) {
    Ctrl(0xFFE3),
    Alt(0xFFE9),
    Shift(0xFFE1),
    Super(0xFFEB),
}

/**
 * The key symbol for a character, or 0 when it has none. Latin-1 characters are their own code; anything else in
 * Unicode is X11's `0x01000000 + code point` (Xvnc maps those itself); control characters map to their keys.
 */
fun botScreenKeysym(ch: Char): Int = when {
    ch == '\n' || ch == '\r' -> BotScreenKey.Enter.keysym
    ch == '\t' -> BotScreenKey.Tab.keysym
    ch == '\b' -> BotScreenKey.Backspace.keysym
    ch.code == 0x1B -> BotScreenKey.Escape.keysym
    ch.code in 0x20..0x7E || ch.code in 0xA0..0xFF -> ch.code
    ch.isSurrogate() || ch.code < 0x20 || ch.code in 0x7F..0x9F -> 0
    else -> 0x01000000 or ch.code
}

/** One step on the bot's screen: a key going down or up. */
data class BotScreenKeyEvent(val keysym: Int, val down: Boolean)

/**
 * The key events that press [keysym] once with [modifiers] held: each modifier down in order, the key down and up,
 * then the modifiers up in reverse, so nothing is left held on the bot's screen.
 */
fun botScreenChord(keysym: Int, modifiers: Collection<BotScreenModifier> = emptyList()): List<BotScreenKeyEvent> {
    val held = modifiers.distinct()
    return held.map { BotScreenKeyEvent(it.keysym, true) } +
        BotScreenKeyEvent(keysym, true) + BotScreenKeyEvent(keysym, false) +
        held.reversed().map { BotScreenKeyEvent(it.keysym, false) }
}

/** The key events that type [text] on the bot's screen; characters without a key are skipped. */
fun botScreenTyping(text: String, modifiers: Collection<BotScreenModifier> = emptyList()): List<BotScreenKeyEvent> =
    text.flatMap { ch -> botScreenKeysym(ch).takeIf { it != 0 }?.let { botScreenChord(it, modifiers) }.orEmpty() }

/** Ctrl+Alt+Del, for a screen locker or a stuck window. */
val BOT_SCREEN_CTRL_ALT_DEL: List<BotScreenKeyEvent> =
    botScreenChord(BotScreenKey.Delete.keysym, listOf(BotScreenModifier.Ctrl, BotScreenModifier.Alt))
