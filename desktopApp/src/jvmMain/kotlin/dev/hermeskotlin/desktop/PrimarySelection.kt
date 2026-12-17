package dev.hermeskotlin.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import java.awt.AWTEvent
import java.awt.Component
import java.awt.Cursor
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.Window
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.event.AWTEventListener
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import javax.swing.Timer
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * Linux's PRIMARY selection, as native Linux apps have it: text selected anywhere in Kyllene fills it, and a middle
 * click in a text field pastes it there. Compose has no API for it, so it rides on the app's own copy and paste:
 *
 * - After a mouse selection (a drag, or a double or triple click) the focused text gets a Copy that [PrimaryRouter]
 *   sends to PRIMARY instead of the clipboard. Only what Compose would copy goes there, so a password field, which
 *   never copies, never fills it.
 * - A middle click over text puts the caret there with a click and then Pastes, which [PrimaryRouter] answers with
 *   PRIMARY's text instead of the clipboard's. Over anything that isn't text (a button, a link) it does nothing.
 *
 * The keys it sends are [PrimarySelection.isSynthetic], so the window's own shortcuts let them be.
 */
internal object PrimarySelection {

    /** PRIMARY through AWT (X11 and XWayland), or `wl-copy`/`wl-paste` on a Wayland-only toolkit; null where there's none. */
    val selection: PrimaryStore? by lazy { PrimaryStore.find() }

    /** Whether it's on: the setting, read when each gesture starts. */
    @Volatile
    var enabled: Boolean = true

    val router = PrimaryRouter()

    /** Whether [event] is one of the keys this sends, which the window's shortcuts must not take. */
    fun isSynthetic(event: KeyEvent): Boolean = event.nativeKeyEvent is SyntheticKey

    private var installed = false

    /** Follows the setting: on, it watches the mouse (from the first time it's on); off, every gesture is ignored. */
    fun follow(on: Boolean) {
        enabled = on
        if (on) install()
    }

    /** Starts watching the mouse in every window of the app; once. Only where there's a PRIMARY selection. */
    fun install() {
        if (installed || selection == null) return
        installed = true
        val gestures = PrimaryGestures()
        Toolkit.getDefaultToolkit().addAWTEventListener(AWTEventListener { event ->
            val mouse = event as? MouseEvent ?: return@AWTEventListener
            if (mouse is SyntheticMouse || !enabled) return@AWTEventListener
            when (gestures.on(mouse.id, mouse.button, mouse.x, mouse.y, mouse.clickCount)) {
                PrimaryAction.Copy -> later(COPY_DELAY_MS) { copySelection(mouse.component) }
                PrimaryAction.Paste -> pasteAt(mouse)
                PrimaryAction.None -> Unit
            }
        }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK)
    }

    private fun copySelection(source: Component?) {
        val window = source?.let { SwingUtilities.getWindowAncestor(it) ?: it as? Window } ?: return
        val target = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner?.takeIf { SwingUtilities.getWindowAncestor(it) == window } ?: return
        router.arm(PrimaryRouter.Mode.Copy)
        sendShortcut(target, AwtKeyEvent.VK_C)
        later(DISARM_MS) { router.disarm(PrimaryRouter.Mode.Copy) }
    }

    /** Over text, a click puts the caret there, then Paste takes PRIMARY's text. */
    private fun pasteAt(press: MouseEvent) {
        val component = press.component ?: return
        val under = SwingUtilities.getDeepestComponentAt(component, press.x, press.y) ?: component
        if (under.cursor?.type != Cursor.TEXT_CURSOR && component.cursor?.type != Cursor.TEXT_CURSOR) return
        val text = selection?.read()?.takeIf { it.isNotEmpty() } ?: return
        val now = System.currentTimeMillis()
        for (id in listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
            component.dispatchEvent(SyntheticMouse(component, id, now, press.x, press.y))
        }
        later(PASTE_DELAY_MS) {
            val target = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusOwner ?: return@later
            router.arm(PrimaryRouter.Mode.Paste, text)
            sendShortcut(target, AwtKeyEvent.VK_V)
            later(DISARM_MS) { router.disarm(PrimaryRouter.Mode.Paste) }
        }
    }

    private fun sendShortcut(target: Component, key: Int) {
        val now = System.currentTimeMillis()
        target.dispatchEvent(SyntheticKey(target, AwtKeyEvent.KEY_PRESSED, now, InputEvent.CTRL_DOWN_MASK, key))
        target.dispatchEvent(SyntheticKey(target, AwtKeyEvent.KEY_RELEASED, now, InputEvent.CTRL_DOWN_MASK, key))
    }

    private fun later(millis: Int, block: () -> Unit) {
        Timer(millis) { block() }.apply { isRepeats = false; start() }
    }

    /** A selection settles a moment after the button comes up. */
    private const val COPY_DELAY_MS = 60
    private const val PASTE_DELAY_MS = 60
    private const val DISARM_MS = 400
}

/** The keys [PrimarySelection] sends, known by their class. */
internal class SyntheticKey(source: Component, id: Int, time: Long, modifiers: Int, code: Int) :
    AwtKeyEvent(source, id, time, modifiers, code, AwtKeyEvent.CHAR_UNDEFINED)

private class SyntheticMouse(source: Component, id: Int, time: Long, x: Int, y: Int) :
    MouseEvent(source, id, time, InputEvent.BUTTON1_DOWN_MASK.takeIf { id == MOUSE_PRESSED } ?: 0, x, y, 1, false, BUTTON1)

/** What a mouse event means for PRIMARY. */
internal enum class PrimaryAction { None, Copy, Paste }

/**
 * Tells a selection from a click: a left-button drag past a few pixels, or a double or triple click, ends in
 * [PrimaryAction.Copy] when the button comes up; a middle press is [PrimaryAction.Paste].
 */
internal class PrimaryGestures(private val slop: Int = 4) {
    private var downX = 0
    private var downY = 0
    private var down = false
    private var dragged = false
    private var clicks = 0

    fun on(id: Int, button: Int, x: Int, y: Int, clickCount: Int): PrimaryAction = when (id) {
        MouseEvent.MOUSE_PRESSED -> when (button) {
            MouseEvent.BUTTON1 -> {
                down = true; dragged = false; downX = x; downY = y; clicks = clickCount
                PrimaryAction.None
            }
            MouseEvent.BUTTON2 -> PrimaryAction.Paste
            else -> PrimaryAction.None
        }
        MouseEvent.MOUSE_DRAGGED -> {
            if (down && (kotlin.math.abs(x - downX) > slop || kotlin.math.abs(y - downY) > slop)) dragged = true
            PrimaryAction.None
        }
        MouseEvent.MOUSE_RELEASED -> if (button == MouseEvent.BUTTON1 && down) {
            down = false
            if (dragged || clicks >= 2) PrimaryAction.Copy else PrimaryAction.None
        } else PrimaryAction.None
        else -> PrimaryAction.None
    }
}

/**
 * Sends the next Copy to PRIMARY, or answers the next Paste with PRIMARY's text, while armed; otherwise the
 * clipboard is the clipboard. Each arming serves one Copy or one Paste.
 */
internal class PrimaryRouter {
    enum class Mode { Copy, Paste }

    private var mode: Mode? = null
    private var pasteText: String? = null

    @Synchronized
    fun arm(mode: Mode, text: String? = null) {
        this.mode = mode
        pasteText = text
    }

    @Synchronized
    fun disarm(mode: Mode) {
        if (this.mode == mode) {
            this.mode = null
            pasteText = null
        }
    }

    /** True when this Copy goes to PRIMARY (and is taken). */
    @Synchronized
    fun takeCopy(): Boolean = (mode == Mode.Copy).also { if (it) mode = null }

    /** PRIMARY's text for this Paste, when armed (and taken). */
    @Synchronized
    fun takePaste(): String? = pasteText?.takeIf { mode == Mode.Paste }.also { if (it != null) { mode = null; pasteText = null } }
}

/**
 * The window's clipboard, with [router] turning an armed Copy into a PRIMARY write and an armed Paste into PRIMARY's
 * text. Everything else goes to [system] untouched.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal class PrimarySelectionClipboard(
    private val system: Clipboard,
    private val router: PrimaryRouter,
    private val primary: () -> PrimaryStore?,
) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? {
        router.takePaste()?.let { return ClipEntry(StringSelection(it)) }
        return system.getClipEntry()
    }

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        if (router.takeCopy()) {
            val text = clipEntry?.nativeClipEntry?.let { it as? Transferable }?.let { t ->
                runCatching { t.getTransferData(DataFlavor.stringFlavor) as? String }.getOrNull()
            }
            if (!text.isNullOrEmpty()) primary()?.write(text)
            return
        }
        system.setClipEntry(clipEntry)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override val nativeClipboard: Any
        get() = system.nativeClipboard
}

/** Where PRIMARY's text is read and written. */
internal interface PrimaryStore {
    fun read(): String?
    fun write(text: String)

    companion object {
        fun find(): PrimaryStore? {
            if (System.getProperty("os.name") != "Linux") return null
            runCatching { Toolkit.getDefaultToolkit().systemSelection }.getOrNull()?.let { awt ->
                return object : PrimaryStore {
                    override fun read(): String? = runCatching { awt.getData(DataFlavor.stringFlavor) as? String }.getOrNull()
                    override fun write(text: String) {
                        runCatching { awt.setContents(StringSelection(text), null) }
                    }
                }
            }
            // A Wayland toolkit without AWT's selection: wl-clipboard's tools, when they're installed.
            if (System.getenv("WAYLAND_DISPLAY").isNullOrEmpty() || !onPath("wl-copy") || !onPath("wl-paste")) return null
            return WlClipboardPrimary
        }

        private fun onPath(tool: String): Boolean =
            System.getenv("PATH").orEmpty().split(':').any { it.isNotEmpty() && java.io.File(it, tool).canExecute() }
    }
}

private object WlClipboardPrimary : PrimaryStore {
    override fun read(): String? = runCatching {
        val process = ProcessBuilder("wl-paste", "--primary", "--no-newline").redirectErrorStream(false).start()
        val text = process.inputStream.readBytes().decodeToString()
        if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroy()
        text.takeIf { process.exitValue() == 0 }
    }.getOrNull()

    override fun write(text: String) {
        runCatching {
            val process = ProcessBuilder("wl-copy", "--primary").start()
            process.outputStream.use { it.write(text.encodeToByteArray()) }
        }
    }
}
