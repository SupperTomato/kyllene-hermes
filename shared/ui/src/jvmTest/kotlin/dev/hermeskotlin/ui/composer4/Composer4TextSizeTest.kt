package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.composer3.Composer3ChatDisplay
import dev.hermeskotlin.core.composer3.Composer3Settings
import dev.hermeskotlin.core.composer3.displayFor
import dev.hermeskotlin.core.composer3.withDisplay
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.magpie.magpieLunaSnapshot
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Text size per chat: the steps, 100% meaning the app's own, keeping it per chat, and the row's one-tap reset. */
@OptIn(ExperimentalTestApi::class)
class Composer4TextSizeTest {

    @Test
    fun stepsGoUpAndDownAndLandingOnTheAppsSizeFollowsTheAppAgain() {
        assertEquals(1.15f, composer4StepTextScale(null, up = true))
        assertEquals(0.85f, composer4StepTextScale(null, up = false))
        assertNull(composer4StepTextScale(1.15f, up = false))
        assertNull(composer4StepTextScale(0.85f, up = true))
        assertEquals(1.3f, composer4StepTextScale(1.15f, up = true))
        // At the ends it stays.
        assertEquals(1.75f, composer4StepTextScale(1.75f, up = true))
        assertEquals(0.85f, composer4StepTextScale(0.85f, up = false))
        // Between steps, to the nearest step that way.
        assertEquals(1.3f, composer4StepTextScale(1.2f, up = true))
        assertEquals(1.15f, composer4StepTextScale(1.2f, up = false))
    }

    @Test
    fun aGarbledStoredSizeIsKeptInRange() {
        assertNull(composer4SafeTextScale(null))
        assertNull(composer4SafeTextScale(1f))
        assertNull(composer4SafeTextScale(Float.NaN))
        assertEquals(1.75f, composer4SafeTextScale(40f))
        assertEquals(0.85f, composer4SafeTextScale(0.1f))
        assertEquals("100%", composer4TextScaleLabel(null))
        assertEquals("115%", composer4TextScaleLabel(1.15f))
    }

    @Test
    fun theSizeIsKeptPerChatAndOlderSettingsStillRead() {
        val settings = Composer3Settings()
            .withDisplay("gw|a", Composer3ChatDisplay(textScale = 1.3f))
            .withDisplay("gw|b", Composer3ChatDisplay(showUsage = false))
        assertEquals(1.3f, settings.displayFor("gw|a").textScale)
        assertNull(settings.displayFor("gw|b").textScale)
        assertFalse(Composer3ChatDisplay(textScale = 1.3f).isEmpty)
        // Reset drops the chat's entry once nothing else is set.
        val reset = settings.withDisplay("gw|a", settings.displayFor("gw|a").copy(textScale = null))
        assertTrue("gw|a" !in reset.displayOverrides)
        // A chat display saved before text size existed still reads, following the app's size.
        val old = Json { ignoreUnknownKeys = true }.decodeFromString(Composer3ChatDisplay.serializer(), """{"showUsage":false}""")
        assertNull(old.textScale)
        assertEquals(false, old.showUsage)
    }

    @Test
    fun theRowStepsAndResetsInOneTap() = runComposeUiTest {
        var scale by mutableStateOf<Float?>(null)
        setContent {
            hermesTheme(AccentPalette.Gold)(ColorScheme.Dark) {
                Composer4TextSizeRow(scale) { scale = it }
            }
        }
        onNodeWithText("Reset").assertIsNotEnabled()
        onNodeWithContentDescription("Larger text").performClick()
        onNodeWithContentDescription("Larger text").performClick()
        waitForIdle()
        assertEquals(1.3f, scale)
        onNodeWithText("130%").assertExists()
        onNodeWithText("Reset").performClick()
        waitForIdle()
        assertNull(scale)
        onNodeWithText("100%").assertExists()
    }

    @Test
    fun theRowSnapshots() {
        for (dark in listOf(true, false)) {
            val mode = if (dark) "night" else "dawn"
            magpieLunaSnapshot("composer4-text-size-$mode", 412, 160, dark) {
                Box(Modifier.padding(18.dp)) { Composer4TextSizeRow(1.3f) {} }
            }
            magpieLunaSnapshot("composer4-text-size-cover-$mode", 340, 160, dark) {
                Box(Modifier.padding(18.dp)) { Composer4TextSizeRow(null) {} }
            }
        }
    }
}

