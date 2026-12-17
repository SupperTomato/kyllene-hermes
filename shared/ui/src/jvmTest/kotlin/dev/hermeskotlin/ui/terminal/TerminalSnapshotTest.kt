package dev.hermeskotlin.ui.terminal

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.terminal.TerminalGateway
import dev.hermeskotlin.core.terminal.TerminalKind
import dev.hermeskotlin.core.terminal.TerminalSession
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertTrue

/** Renders the terminal (not connected: nothing is dialled) with sample output, for a look at the drawing. */
class TerminalSnapshotTest {
    private fun session(): TerminalSession {
        val gateway = TerminalGateway(mintTicket = { _, _ -> ApiResult.Failed(404, "no") }, dial = { _, _, _ -> error("not dialled") })
        return TerminalSession(TerminalKind.HostShell, GatewayUrl.parse("http://gateway.test"), null, gateway, CoroutineScope(Dispatchers.Unconfined), cols = 46, rows = 20)
    }

    @Test
    fun drawsColoursSelectionAndTheTouchKeys() {
        val s = session()
        s.emulator.feed(
            "\u001b[1;32muser@host\u001b[0m:\u001b[1;34m~/project\u001b[0m$ ls --color\r\n" +
                "\u001b[34mdocs\u001b[0m  \u001b[32mrun.sh\u001b[0m  README.md  中文.txt\r\n" +
                "\u001b[1;32muser@host\u001b[0m:\u001b[1;34m~/project\u001b[0m$ git status\r\n" +
                "On branch main\r\n\u001b[31m\tmodified:   src/app.kt\u001b[0m\r\n" +
                "\u001b[7m inverse \u001b[0m \u001b[4munderline\u001b[0m \u001b[38;5;208m256-colour\u001b[0m \u001b[38;2;180;120;255mtrue colour\u001b[0m\r\n" +
                "\u001b(0lqqqqqqqqk\u001b(B\r\n\u001b(0x\u001b(B  tmux  \u001b(0x\u001b(B\r\n\u001b(0mqqqqqqqqj\u001b(B\r\n" +
                "\u001b[1;32muser@host\u001b[0m:\u001b[1;34m~/project\u001b[0m$ ",
        )
        for (dark in listOf(true, false)) {
            val file = magpieSnapshot("terminal-${if (dark) "dark" else "light"}", 412, 560, dark) {
                val view = remember { TerminalViewState().apply { selection = TerminalSelection(3, 0, 4, 25) } }
                Column(Modifier.fillMaxSize()) {
                    TerminalView(s, view, remember { FocusRequester() }, Modifier.weight(1f).fillMaxWidth())
                    TerminalSelectionBar(onCopy = {}, onSendToChat = {}, onSelectAll = {}, onClear = {})
                    TerminalKeyRow(view, s, tui = true, onCommands = {}, onPaste = {}, onKeyboard = {})
                }
            }
            assertTrue(file.length() > 0)
        }
    }

    @Test
    fun drawsTheNewTerminalChoices() {
        for (allowed in listOf(false, true)) {
            val file = magpieSnapshot("terminal-start-${if (allowed) "host" else "nohost"}", 412, 520, dark = true) {
                Column(Modifier.fillMaxSize()) {
                    TerminalStartRows(TerminalStarts(allowed, {}, {}, {}, {}))
                }
            }
            assertTrue(file.length() > 0)
        }
    }
}
