package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.hasText
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.ProvideAppLanguage
import dev.hermeskotlin.ui.applyAppLanguage
import dev.hermeskotlin.ui.magpie.magpieSnapshot
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Settings as pages: each draws in light and dark without Koin, the search finds a row and opens its page. */
@OptIn(ExperimentalTestApi::class)
class LunaSettingsPagesTest {
    private val url = "https://fixture.example"

    @Test
    fun everyPageDrawsInLightAndDarkWithoutKoin() = runComposeUiTest {
        var shown by mutableStateOf(LunaSettingsPage.Root to false)
        var title = ""
        setContent {
            val (page, dark) = shown
            title = stringResource(page.titleRes)
            key(shown) {
                HermesTheme(if (dark) ColorScheme.Dark else ColorScheme.Light) {
                    SettingsView(AppSettings(), GatewayInfo(userLabel = "sam"), url, {}, {}, {}, {}, gatewayName = "Home gateway", startPage = page)
                }
            }
        }
        val pages = listOf(LunaSettingsPage.Root, LunaSettingsPage.Search) + LunaSettingsPage.drawn.filter(::lunaSettingsPageShown)
        for (page in pages) {
            for (dark in listOf(false, true)) {
                runOnIdle { shown = page to dark }
                waitForIdle()
                assertTrue(onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty(), "$page (dark $dark) shows its title $title")
            }
        }
    }

    @Test
    fun theRootListsTheCategoriesAndOpensOne() = runComposeUiTest {
        setContent {
            HermesTheme(ColorScheme.Light) {
                SettingsView(AppSettings(), GatewayInfo(userLabel = "sam"), url, {}, {}, {}, {}, gatewayName = "Home gateway")
            }
        }
        onNodeWithText("Home gateway · sam").assertExists()
        onNodeWithText("Account & gateways").assertExists()
        onNodeWithText("Backup & sync").assertExists()
        onNodeWithText("About Luna").assertExists()
        onNodeWithText("Chats & replies").performClick()
        onNodeWithText("Reading").performClick()
        onNode(isToggleable() and hasText("Show reasoning")).assertExists()
        // Back climbs: Reading, then Chats & replies, then the root.
        onAllNodesWithContentDescriptionBack().first().performClick()
        onNodeWithText("Chat list & transcript").assertExists()
    }

    @Test
    fun searchFindsARowByAWordOfItsTitleInTwoLanguages() = runComposeUiTest {
        val locale = Locale.getDefault()
        var language by mutableStateOf("en")
        try {
            setContent {
                ProvideAppLanguage(language) {
                    key(language) {
                        HermesTheme(ColorScheme.Light) {
                            SettingsView(AppSettings(), GatewayInfo(), url, {}, {}, {}, {})
                        }
                    }
                }
            }
            onNode(hasSetTextAction()).performTextInput("reasoning")
            waitForIdle()
            onNodeWithText("Show reasoning").assertExists()
            onNodeWithText("Chats & replies › Reading").assertExists()
            // A tap opens its page with the row on it.
            onNodeWithText("Show reasoning").performClick()
            waitForIdle()
            onNodeWithText("Reading").assertExists()
            onNode(isToggleable() and hasText("Show reasoning")).assertExists()

            runOnIdle { language = "de" }
            waitForIdle()
            onNode(hasSetTextAction()).performTextInput("denkprozess")
            waitForIdle()
            onNodeWithText("Denkprozess zeigen").assertExists()
            onNodeWithText("Chats & Antworten › Lesen").assertExists()
        } finally {
            applyAppLanguage(null)
            Locale.setDefault(locale)
        }
    }

    @Test
    fun aPageAskedForFromOutsideOpensOnce() = runComposeUiTest {
        LunaSettingsLinks.open(LunaSettingsPage.Backup)
        assertEquals(LunaSettingsPage.Backup, LunaSettingsLinks.take())
        assertEquals(null, LunaSettingsLinks.take())
        val nav = LunaSettingsNav(LunaSettingsPage.VoiceDictation.path)
        assertEquals(listOf(LunaSettingsPage.Root, LunaSettingsPage.Voice, LunaSettingsPage.VoiceDictation), nav.stack)
        assertTrue(nav.back())
        assertTrue(nav.back())
        assertEquals(false, nav.back())
        // No page is more than two levels below the root.
        assertTrue(LunaSettingsPage.entries.all { it.depth <= 2 })
    }

    @Test
    fun thePaletteOpensASettingsPage() = runComposeUiTest {
        var opened = 0
        var items = emptyList<dev.hermeskotlin.ui.components.PaletteItem>()
        val commands = dev.hermeskotlin.ui.HomeCommands(
            newChat = {}, settings = { opened++ }, gateways = {}, openChat = {}, openBot = {},
            chatMenu = null, usage = null, processes = null, checkpoints = null, theme = {}, fire = {},
        )
        setContent {
            val entries = dev.hermeskotlin.ui.paletteItems(emptyList(), emptyList(), commands, pushAvailable = false)
            androidx.compose.runtime.SideEffect { items = entries }
        }
        runOnIdle {
            // Settings itself is still there, as before.
            items.single { it.label == "Settings" }.run()
            assertEquals(1, opened)
            items.single { it.label == "Settings › Appearance" }.run()
            assertEquals(2, opened)
            assertEquals(LunaSettingsPage.Appearance, LunaSettingsLinks.take())
        }
    }

    @Test
    fun snapshots() {
        val settings = AppSettings()
        val info = GatewayInfo(userLabel = "sam", version = "0.9.0")
        for (dark in listOf(true, false)) {
            val mode = if (dark) "dark" else "light"
            magpieSnapshot("luna-settings-root-$mode", widthDp = 360, heightDp = 880, dark = dark) {
                SettingsView(settings, info, url, {}, {}, {}, {}, gatewayName = "Home gateway")
            }
            magpieSnapshot("luna-settings-appearance-$mode", widthDp = 360, heightDp = 1400, dark = dark) {
                SettingsView(settings, info, url, {}, {}, {}, {}, gatewayName = "Home gateway", startPage = LunaSettingsPage.Appearance)
            }
        }
        magpieSnapshot("luna-settings-notifications-dark", widthDp = 360, heightDp = 1400, dark = true) {
            SettingsView(settings.copy(otherChatsAlerts = true), info, url, {}, {}, {}, {}, gatewayName = "Home gateway", pushAvailable = true, startPage = LunaSettingsPage.Notifications)
        }
        magpieSnapshot("luna-settings-chats-dark", widthDp = 360, heightDp = 880, dark = true) {
            SettingsView(settings, info, url, {}, {}, {}, {}, gatewayName = "Home gateway", startPage = LunaSettingsPage.Chats)
        }
        magpieSnapshot("luna-settings-reading-dark", widthDp = 360, heightDp = 1200, dark = true) {
            SettingsView(settings, info, url, {}, {}, {}, {}, gatewayName = "Home gateway", startPage = LunaSettingsPage.ChatsReading)
        }
        magpieSnapshot("luna-settings-voice-dark", widthDp = 360, heightDp = 1200, dark = true) {
            SettingsView(settings.copy(dictation = true), info, url, {}, {}, {}, {}, gatewayName = "Home gateway", startPage = LunaSettingsPage.Voice)
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithContentDescriptionBack() =
        listOf(onNodeWithContentDescription("Back"))
}
