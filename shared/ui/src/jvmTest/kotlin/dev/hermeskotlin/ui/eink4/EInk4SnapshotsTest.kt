package dev.hermeskotlin.ui.eink4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.hermeskotlin.core.admin.KanbanBoard
import dev.hermeskotlin.core.admin.KanbanBoards
import dev.hermeskotlin.core.kanban4.Kanban4BoardView
import dev.hermeskotlin.core.kanban4.Kanban4Column
import dev.hermeskotlin.core.kanban4.Kanban4Task
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.EInk4Palette
import dev.hermeskotlin.core.settings.EInk4Settings
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.LocalAccentPalette
import dev.hermeskotlin.designsystem.MoonlightDawn
import dev.hermeskotlin.designsystem.MoonlightNight
import dev.hermeskotlin.designsystem.components.SkyBackground
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.SceneThread
import dev.hermeskotlin.ui.admin.AdminScaffold
import dev.hermeskotlin.ui.admin.Kanban4BoardView
import dev.hermeskotlin.ui.admin.Kanban4UiState
import dev.hermeskotlin.ui.appearance3.appearance3AppTheme
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The E Ink look over a real screen, from the same theme path the app takes (the appearance theme with the E Ink colours,
 * then [eInk4Locals]): it must come out black and white whatever the scheme, and the look off must leave the app as it is.
 */
class EInk4SnapshotsTest {

    private val on = AppSettings(eInk4 = EInk4Settings(enabled = true))

    private val state = Kanban4UiState(
        boards = KanbanBoards(listOf(KanbanBoard("default", "Default", current = true, total = 3)), current = "default"),
        view = Kanban4BoardView(
            columns = listOf(
                Kanban4Column("ready", listOf(Kanban4Task("t_1", "Tidy the docs folder", status = "ready", assignee = "writer", priority = 1), Kanban4Task("t_2", "Check the backups", status = "ready"))),
                Kanban4Column("running", listOf(Kanban4Task("t_3", "Summarise the week", status = "running"))),
            ),
            now = 10,
        ),
        lane = "ready",
    )

    private fun render(name: String, dark: Boolean, settings: AppSettings, widthDp: Int = 360, heightDp: Int = 760, content: @Composable () -> Unit): File {
        val scale = 2f
        val out = File("build/magpie-snapshots/$name.png").absoluteFile
        out.parentFile.mkdirs()
        val look = if (settings.eInk4.enabled) appearance3AppTheme(AccentPalette.Gold, EInk4Palette.look, null).look else dev.hermeskotlin.designsystem.HermesLook.Default
        val sceneThread = SceneThread()
        ImageComposeScene((widthDp * scale).toInt(), (heightDp * scale).toInt(), Density(scale), coroutineContext = sceneThread) {
            hermesTheme(AccentPalette.Gold, look)(if (dark) MoonlightNight else MoonlightDawn) {
                CompositionLocalProvider(LocalAccentPalette provides AccentPalette.Gold, *eInk4Locals(settings, LocalDensity.current)) {
                    SkyBackground(Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) { content() } }
                }
            }
        }.use { scene ->
            var image = sceneThread.render(scene, 0)
            for (frame in 1..8) {
                Thread.sleep(60)
                image = sceneThread.render(scene, frame * 100_000_000L)
            }
            out.writeBytes(requireNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
        }
        return out
    }

    @Composable
    private fun BoardScreen() = AdminScaffold("Board", onBack = {}, onRefresh = {}) {
        Kanban4BoardView(state, busy = false, onPickBoard = {}, onPickLane = {}, onOpen = {}, onNewTask = {}, onNewBoard = {}, onRename = { _, _ -> }, onArchive = { _, _ -> })
    }

    /** The share of pixels that are neither near-black nor near-white, nor a grey between (any colour at all). */
    private fun colourShare(file: File): Double {
        val pixels = Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap().toPixelMap()
        var coloured = 0L
        var total = 0L
        for (y in 0 until pixels.height step 3) for (x in 0 until pixels.width step 3) {
            val c = pixels[x, y]
            val spread = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
            if (spread > 16f / 255f) coloured++
            total++
        }
        return coloured.toDouble() / total
    }

    @Test
    fun theBoardInEInkIsBlackAndWhiteInBothSchemes() {
        for ((mode, dark) in listOf("night" to true, "dawn" to false)) {
            val file = render("eink4-kanban-board-$mode", dark, on) { BoardScreen() }
            assertTrue(file.length() > 1000)
            val share = colourShare(file)
            assertTrue(share < 0.002, "E Ink $mode has colour in ${"%.3f".format(share * 100)}% of the screen")
        }
        render("eink4-kanban-board-cover", dark = false, settings = on, widthDp = 340, heightDp = 350) { BoardScreen() }
    }

    @Test
    fun offTheAppIsDrawnAsBefore() {
        val off = AppSettings()
        assertEquals(0, eInk4Locals(off, Density(2f)).size)
        // Night keeps its colour: the look is off.
        val night = render("eink4-off-kanban-board-night", dark = true, settings = off) { BoardScreen() }
        assertTrue(colourShare(night) > 0.01, "Night lost its colour with the E Ink look off")
    }

    @Test
    fun spacingIsTighterAndTextKeepsItsSize() {
        val d = eInk4Density(Density(2f, 1f), textScale = 1f)
        assertEquals(2f * EInk4Palette.SPACING, d.density)
        // A text size in sp comes out at the same pixels as before.
        assertEquals(2f * 1f, d.density * d.fontScale, 0.0001f)
    }
}
