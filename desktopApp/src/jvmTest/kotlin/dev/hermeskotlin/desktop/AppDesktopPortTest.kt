package dev.hermeskotlin.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.event.MouseEvent
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalComposeUiApi::class)
class AppDesktopPortTest {

    @Test
    fun aDragOrADoubleClickIsASelectionAndAMiddlePressIsAPaste() {
        val g = PrimaryGestures()
        // A plain click: nothing.
        assertEquals(PrimaryAction.None, g.on(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, 10, 10, 1))
        assertEquals(PrimaryAction.None, g.on(MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, 11, 10, 1))
        // A drag past the slop: copied when the button comes up.
        g.on(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, 10, 10, 1)
        g.on(MouseEvent.MOUSE_DRAGGED, 0, 40, 12, 0)
        assertEquals(PrimaryAction.Copy, g.on(MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, 40, 12, 1))
        // A double click selects a word.
        g.on(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1, 5, 5, 2)
        assertEquals(PrimaryAction.Copy, g.on(MouseEvent.MOUSE_RELEASED, MouseEvent.BUTTON1, 5, 5, 2))
        assertEquals(PrimaryAction.Paste, g.on(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON2, 5, 5, 1))
        assertEquals(PrimaryAction.None, g.on(MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON3, 5, 5, 1))
    }

    private class FakeClipboard : Clipboard {
        var entry: ClipEntry? = ClipEntry(StringSelection("on the clipboard"))
        override suspend fun getClipEntry(): ClipEntry? = entry
        override suspend fun setClipEntry(clipEntry: ClipEntry?) { entry = clipEntry }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override val nativeClipboard: Any get() = Unit
    }

    private class FakePrimary(var text: String? = null) : PrimaryStore {
        override fun read(): String? = text
        override fun write(text: String) { this.text = text }
    }

    private fun ClipEntry?.text(): String? = (this?.nativeClipEntry as? Transferable)?.getTransferData(DataFlavor.stringFlavor) as? String

    @Test
    fun onlyAnArmedCopyOrPasteGoesByPrimary() = runBlocking {
        val system = FakeClipboard()
        val primary = FakePrimary("selected elsewhere")
        val router = PrimaryRouter()
        val clipboard = PrimarySelectionClipboard(system, router) { primary }

        // Unarmed: the clipboard as it is.
        clipboard.setClipEntry(ClipEntry(StringSelection("copied with Ctrl+C")))
        assertEquals("copied with Ctrl+C", system.entry.text())
        assertEquals("copied with Ctrl+C", clipboard.getClipEntry().text())

        // A selection's Copy fills PRIMARY and leaves the clipboard alone, once.
        router.arm(PrimaryRouter.Mode.Copy)
        clipboard.setClipEntry(ClipEntry(StringSelection("a selection")))
        assertEquals("a selection", primary.text)
        assertEquals("copied with Ctrl+C", system.entry.text())
        clipboard.setClipEntry(ClipEntry(StringSelection("next Ctrl+C")))
        assertEquals("next Ctrl+C", system.entry.text())

        // A middle click's Paste takes PRIMARY's text, once.
        router.arm(PrimaryRouter.Mode.Paste, "from primary")
        assertEquals("from primary", clipboard.getClipEntry().text())
        assertEquals("next Ctrl+C", clipboard.getClipEntry().text())

        // Disarmed before it's used (nothing was selected): nothing goes astray.
        router.arm(PrimaryRouter.Mode.Copy)
        router.disarm(PrimaryRouter.Mode.Copy)
        clipboard.setClipEntry(ClipEntry(StringSelection("plain")))
        assertEquals("plain", system.entry.text())
    }

    @Test
    fun theBadgeFollowsTheChatsWaitingAndClearsWhenTurnedOff() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val settings = SettingsStore(InMemoryKeyValueStore(), scope)
            settings.settings.filterNotNull().first()
            val waiting = MutableStateFlow(0)
            val shown = Collections.synchronizedList(mutableListOf<Int>())
            val job = scope.launch { DockBadge.follow(settings, waiting, DockBadgeSink { shown += it }) }
            suspend fun waitFor(last: Int) = withTimeout(5_000) { while (shown.lastOrNull() != last) kotlinx.coroutines.delay(10) }
            waitFor(0)
            waiting.value = 3
            waitFor(3)
            waiting.value = 250
            waitFor(99)
            settings.update { it.copy(dockBadge = false) }
            waitFor(0)
            waiting.value = 4
            kotlinx.coroutines.delay(100)
            assertEquals(0, shown.last())
            job.cancel()
        } finally { scope.cancel() }
    }

    @Test
    fun theLauncherEntryNamesTheDesktopEntry() {
        assertEquals("application://io.github.suppertomato.Luna.Devel.desktop", launcherAppUri("io.github.suppertomato.Luna.Devel", inFlatpak = true))
        assertEquals("application://luna-luna.desktop", launcherAppUri(null, inFlatpak = false))
        assertEquals("application://luna-luna.desktop", launcherAppUri("io.github.suppertomato.Luna.Devel", inFlatpak = false))
        assertEquals("9+", dockBadgeLabel(12))
        assertEquals("3", dockBadgeLabel(3))
        assertNull(DockBadge.sinkFor("Plan 9") { null })
        assertEquals("macos", desktopPlatform("Mac OS X"))
        assertEquals("linux", desktopPlatform("Linux"))
    }
}
