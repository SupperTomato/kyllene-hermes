package dev.hermeskotlin.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.appearance3.Appearance3HighContrast
import dev.hermeskotlin.core.sessions.SessionSummary
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Appearance3Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.LocalLunaMotion
import dev.hermeskotlin.ui.ProvideAppLanguage
import dev.hermeskotlin.ui.appearance3.rememberAppearance3Theme
import dev.hermeskotlin.ui.home.LunaCoverHome
import dev.hermeskotlin.ui.sessions.LunaHomeSample
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LunaShellLargeTextTest {
    private val systemLocale = Locale.getDefault()
    private val phone = Size(360f, 880f)
    private val cover = Size(340f, 350f)
    private val settings = AppSettings(lunaMenuHidden = listOf(LunaDestination.Plugins.name))
    private val chats = listOf(
        SessionSummary("orbit", title = "Orbit notes", preview = "Review tomorrow’s schedule", pinned = true),
        SessionSummary("garden", title = "Garden notes", preview = "Order more seeds"),
    )

    @AfterTest
    fun restoreLocale() {
        Locale.setDefault(systemLocale)
    }

    @Test
    fun homeKeepsTheRaisedTalkTargetInsideItsReserveAtLargeText() {
        for ((scheme, contrast) in appearances()) runSkikoComposeUiTest(size = phone) {
            setContent {
                LunaShellTestTheme(scheme, contrast, "de") { LunaHomeSample(chats) }
            }
            onNodeWithText("Orbit notes").assertIsDisplayed()
            val talk = onNodeWithContentDescription("Mit Hermes sprechen").assertIsDisplayed()
            val menu = onNodeWithContentDescription("Menü").assertIsDisplayed().getUnclippedBoundsInRoot()
            val bounds = talk.getUnclippedBoundsInRoot()
            assertEquals(60.dp, bounds.right - bounds.left)
            assertEquals(60.dp, bounds.bottom - bounds.top)
            assertEquals(14.dp, menu.top - 7.dp - bounds.top)
            assertEquals(22.dp, phone.height.dp - menu.bottom - 7.dp)
            assertTrue(bounds.top > phone.height.dp - LunaDockReserve)
        }
    }

    @Test
    fun dockTalkRespondsToTouchAboveThePillAndToKeyboardFocus() = runSkikoComposeUiTest(size = phone) {
        var calls = 0
        setContent {
            LunaShellTestTheme(MoonlightNight, Appearance3HighContrast.Cobalt, "de") {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    LunaHomeDock(LunaDockPlace.Chats, true, {}, { calls++ }, {})
                }
            }
        }
        val talk = onNodeWithContentDescription("Mit Hermes sprechen")
        talk.performTouchInput { click(Offset(center.x, 7f)) }
        runOnIdle { assertEquals(1, calls) }
        talk.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        talk.performKeyInput { pressKey(Key.Enter) }
        runOnIdle { assertEquals(2, calls) }
    }

    @Test
    fun localizedCoverActionsFitAndRespondToTouch() {
        for ((scheme, contrast) in appearances()) runSkikoComposeUiTest(size = cover) {
            val taps = mutableListOf<String>()
            setContent {
                LunaShellTestTheme(scheme, contrast, "pt-BR") {
                    LunaCoverHome(chats, emptyMap(), { taps += it.id }, { taps += "talk" }, { taps += "all" })
                }
            }
            onNodeWithText("Garden notes").assertIsDisplayed()
            val talk = onNodeWithContentDescription("Falar com o Hermes").performScrollTo().assertIsDisplayed()
            val all = onNodeWithText("Todas as conversas").performScrollTo().assertIsDisplayed()
            assertTextFits(onNodeWithText("Todas as conversas", useUnmergedTree = true), "Todas as conversas")
            val talkBounds = talk.getUnclippedBoundsInRoot()
            val allBounds = all.getUnclippedBoundsInRoot()
            assertTrue(talkBounds.right <= allBounds.left, "Cover actions overlap: $talkBounds and $allBounds")
            val talkHeight = talkBounds.bottom - talkBounds.top
            val allHeight = allBounds.bottom - allBounds.top
            assertTrue(talkHeight >= 48.dp, "Talk target is $talkHeight")
            assertTrue(allHeight >= 48.dp, "All chats target is $allHeight")
            talk.performTouchInput { click() }
            all.performTouchInput { click() }
            runOnIdle { assertEquals(listOf("talk", "all"), taps) }
        }
    }

    @Test
    fun theRealMenuAndEditorCanBeScrolledAndUsedInBothViewports() {
        for ((scheme, contrast) in appearances()) {
            val size = if (scheme == MoonlightNight) phone else cover
            checkMenuAndEditor(size, scheme, contrast)
        }
    }

    private fun checkMenuAndEditor(size: Size, scheme: ColorScheme, contrast: Appearance3HighContrast?) =
        runSkikoComposeUiTest(size = size) {
            var menu by mutableStateOf(false)
            var edit by mutableStateOf(false)
            var edited by mutableStateOf(settings)
            val picked = mutableListOf<LunaDestination>()
            setContent {
                LunaShellTestTheme(scheme, contrast, "de") {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        LunaHomeDock(LunaDockPlace.Chats, true, {}, {}, { menu = true })
                    }
                    LunaMenuSheet(menu, lunaMenuShown(edited), "Sample", true, 2, { picked += it }, {}, {}, { edit = true }, { menu = false })
                    LunaMenuEditSheet(edit, edited, { edited = it(edited) }, { edit = false })
                }
            }
            val menuButton = onNodeWithContentDescription("Menü")
            menuButton.performTouchInput { click() }
            val insights = onNodeWithText("Einblicke & Nutzung").performScrollTo().assertIsDisplayed()
            assertTextFits(onNodeWithText("Einblicke & Nutzung", useUnmergedTree = true), "Einblicke & Nutzung at $size")
            insights.performTouchInput { click() }
            runOnIdle { assertEquals(listOf(LunaDestination.InsightsUsage), picked) }

            menuButton.performTouchInput { click() }
            onNodeWithText("Einstellungen").performScrollTo().assertIsDisplayed()
            onNodeWithText("Menü bearbeiten").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            onNodeWithContentDescription("Plugins einblenden").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            runOnIdle { assertFalse(LunaDestination.Plugins.name in edited.lunaMenuHidden) }
            onNodeWithText("Fertig").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            menuButton.assertIsDisplayed()
            runOnIdle { assertFalse(edit) }
        }

    private fun appearances() = listOf(MoonlightNight, MoonlightDawn).flatMap { scheme ->
        (listOf(null) + Appearance3HighContrast.entries).map { scheme to it }
    }

    private fun assertTextFits(node: SemanticsNodeInteraction, description: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(layout.hasVisualOverflow || (0 until layout.lineCount).any(layout::isLineEllipsized),
            "$description is clipped at ${layout.size.width}px (${layout.lineCount} lines)")
    }
}

@Composable
internal fun LunaShellTestTheme(
    scheme: ColorScheme,
    contrast: Appearance3HighContrast?,
    language: String,
    fontScale: Float = 1.3f,
    content: @Composable () -> Unit,
) {
    val appearance = rememberAppearance3Theme(
        AppSettings(appearance3 = Appearance3Settings(highContrast = contrast?.key.orEmpty())), AccentPalette.Gold,
    )
    val density = Density(LocalDensity.current.density, fontScale = fontScale)
    ProvideAppLanguage(language) {
        hermesTheme(appearance.palette, appearance.look)(scheme) {
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalDesktopLayout provides false,
                LocalLunaMotion provides false,
                LocalAccentPalette provides appearance.palette,
                content = content,
            )
        }
    }
}
