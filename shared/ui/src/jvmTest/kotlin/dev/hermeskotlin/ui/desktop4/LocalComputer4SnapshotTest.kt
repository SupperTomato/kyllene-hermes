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

/** The question before commands run on this computer, in Night and Dawn, at phone width and on the cover screen. */
class LocalComputer4SnapshotTest {
    private val modes = listOf("night" to true, "dawn" to false)

    @Test
    fun drawsTheQuestionBeforeCommandsRun() {
        val steps = listOf(
            LocalComputer4Step("cd ~/Projects/garden && git status --short"),
            LocalComputer4Step("rm -rf build && ./gradlew assemble"),
            LocalComputer4Step("", path = "~/notes/todo.md", content = "- water the beds\n- order seeds\n"),
        )
        for ((mode, dark) in modes) for ((name, width, height) in listOf(Triple("phone", 360, 760), Triple("cover", 340, 350))) {
            val file = magpieLunaSnapshot("desktop4-ask-$name-$mode", widthDp = width, heightDp = height, dark = dark) {
                Box(Modifier.fillMaxSize().padding(12.dp)) {
                    LocalComputer4Ask(
                        steps = steps,
                        host = "fixture-laptop",
                        risky = { it.script.startsWith("rm") },
                        allowed = mutableListOf(0),
                        running = null,
                        onRun = {}, onRefuse = {}, onStop = {}, onUnlink = {},
                        inPlace = true,
                    )
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
    }
}
