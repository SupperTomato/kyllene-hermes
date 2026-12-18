package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.desktop4.HostClipboardDirection
import dev.hermeskotlin.core.desktop4.HostClipboardFailure
import dev.hermeskotlin.core.desktop4.HostClipboardWays
import dev.hermeskotlin.core.desktop4.LocalComputer4Step
import dev.hermeskotlin.core.desktop4.Vault4Note
import dev.hermeskotlin.core.desktop4.Vault4Scan
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** The gateway PC's clipboard page in Night and Dawn, at phone width and on the 340x350 cover screen. */
class HostClipboardSnapshotTest {
    private companion object {
        const val LINK = "https://fixture.example/docs/getting-started#install"
    }

    private val modes = listOf("night" to true, "dawn" to false)

    private fun clipboardScene(name: String, ways: HostClipboardWays?, notice: HostClipboardNotice?, last: HostClipboardLast?, width: Int, height: Int) {
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("desktop4-clip-$name-$mode", widthDp = width, heightDp = height, dark = dark) {
                Desktop4Scaffold("Clipboard", subtitle = "The gateway PC") {
                    HostClipboardView(ways, "fixture@pc.fixture.example", null, notice, last, onTo = {}, onFrom = {})
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }

    @Test
    fun drawsTheClipboardPage() {
        clipboardScene(
            "ssh", HostClipboardWays(plugin = false, ssh = true),
            HostClipboardNotice.Done(HostClipboardDirection.FromDesktop, LINK.length),
            HostClipboardLast(HostClipboardDirection.FromDesktop, LINK),
            360, 760,
        )
        clipboardScene("none", HostClipboardWays(plugin = false, ssh = false), null, null, 360, 760)
        clipboardScene("failed", HostClipboardWays(plugin = true, ssh = false), HostClipboardNotice.Failed(HostClipboardFailure.NoSession, ""), null, 360, 760)
        clipboardScene("cover", HostClipboardWays(plugin = true, ssh = false), null, null, 340, 350)
    }
}
