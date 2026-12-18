package dev.hermeskotlin.ui.desktop4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import dev.hermeskotlin.core.desktop4.localComputer4RiskReasons
import dev.hermeskotlin.core.desktop4.localComputer4Risky
import dev.hermeskotlin.designsystem.LocalDesktopLayout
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The question before commands run on this computer, in Night and Dawn: in a desktop window (where it runs), at phone
 * width and on the cover screen.
 */
class LocalComputer4SnapshotTest {
    private val modes = listOf("night" to true, "dawn" to false)

    @Test
    fun drawsTheQuestionBeforeCommandsRun() {
        val home = "/home/fixture"
        val steps = listOf(
            LocalComputer4Step("cd ~/Projects/garden && git status --short"),
            LocalComputer4Step("rm -rf build && ./gradlew assemble --console=plain --warning-mode=summary\nls build/outputs"),
            LocalComputer4Step("", path = "~/notes/todo.md", content = "- water the beds\n- order seeds\n"),
        )
        val scenes = listOf(Triple("desktop", 1100, 760), Triple("phone", 360, 760), Triple("cover", 340, 350))
        for ((mode, dark) in modes) for ((name, width, height) in scenes) {
            val file = magpieLunaSnapshot("desktop4-ask-$name-$mode", widthDp = width, heightDp = height, dark = dark) {
                CompositionLocalProvider(LocalDesktopLayout provides (name == "desktop")) {
                    Box(Modifier.fillMaxSize().padding(if (name == "cover") 8.dp else 20.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.widthIn(max = 420.dp)) {
                            LocalComputer4Ask(
                                steps = steps,
                                host = "fixture-laptop",
                                risky = { localComputer4Risky(it, home, home) },
                                reasons = { localComputer4RiskReasons(it, home, home) },
                                folder = localComputer4Shown("$home/Projects", home),
                                allowed = mutableListOf(),
                                running = null,
                                onRun = {}, onRefuse = {}, onStop = {}, onUnlink = {},
                                inPlace = true,
                            )
                        }
                    }
                }
            }
            assertTrue(file.length() > 1000, "nothing drawn to $file")
        }
        // One plain command that fits: Run is on at once, and the always-allow box is ticked.
        for ((mode, dark) in modes) {
            val file = magpieLunaSnapshot("desktop4-ask-single-$mode", widthDp = 360, heightDp = 640, dark = dark) {
                Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    LocalComputer4Ask(
                        steps = steps.take(1),
                        host = "fixture-laptop.fixture.example",
                        risky = { localComputer4Risky(it, home, home) },
                        folder = "~",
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

    @Test
    fun drawnTextKeepsFlagsAndPathsWhole() {
        val drawn = localComputer4Unbroken("./gradlew assemble --console=plain ~/a/b - x")
        assertEquals("./gradlew assemble --console=plain ~/a/b - x", drawn.replace("\u2060", ""))
        assertTrue("-\u2060-\u2060console" in drawn && "~/\u2060a/\u2060b" in drawn && "- x" in drawn, drawn)
        assertEquals("~/Projects", localComputer4Shown("/home/fixture/Projects", "/home/fixture/"))
        assertEquals("~", localComputer4Shown("/home/fixture", "/home/fixture"))
        assertEquals("/home/fixturex", localComputer4Shown("/home/fixturex", "/home/fixture"))
        assertEquals("fixture-laptop", localComputer4ShortHost("fixture-laptop.fixture.example"))
    }
}
