package dev.hermeskotlin.ui.composer4

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.AccentPalette
import dev.hermeskotlin.designsystem.hermesTheme
import dev.hermeskotlin.ui.chat.ComposerTextInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The long-draft editor: when the composer offers Expand, and the editor's Done and Send. */
@OptIn(ExperimentalTestApi::class)
class Composer4DraftEditorTest {

    @Test
    fun expandIsOfferedPastThreeLines() {
        assertFalse(composer4OffersExpand(0))
        assertFalse(composer4OffersExpand(3))
        assertTrue(composer4OffersExpand(4))
    }

    @Test
    fun wordsAreCountedAcrossLinesAndSpaces() {
        assertEquals(0, composer4WordCount(""))
        assertEquals(0, composer4WordCount("  \n "))
        assertEquals(5, composer4WordCount("One two\nthree   four\tfive "))
    }

    @Test
    fun aDraftWrappingPastThreeLinesShowsExpandAndOpensTheEditor() = runComposeUiTest {
        val state = TextFieldState("A short line")
        val draft = Composer4Draft()
        setContent {
            hermesTheme(AccentPalette.Gold)(ColorScheme.Dark) {
                Column(Modifier.width(240.dp)) {
                    ComposerTextInput(state, onTextLayout = draft.onTextLayout, placeholder = {})
                    Composer4ExpandButton(draft)
                }
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Expand the draft").assertDoesNotExist()
        state.edit { replace(0, length, "First line\nsecond line\nthird line\nfourth line\nand a fifth") }
        waitForIdle()
        assertTrue(draft.lines >= 5, "lines ${draft.lines}")
        onNodeWithContentDescription("Expand the draft").performClick()
        waitForIdle()
        assertTrue(draft.open)
    }

    @Test
    fun doneAndSendCloseTheEditorAndSendIsOffWhenItCantGo() = runComposeUiTest {
        val state = TextFieldState("A draft to read through")
        var done = 0
        var sent = 0
        var canSend = false
        setContent {
            hermesTheme(AccentPalette.Gold)(ColorScheme.Light) {
                Composer4DraftEditorPage(state, canSend = canSend, onDone = { done++ }, onSend = { sent++ }, autoFocus = false)
            }
        }
        onNodeWithText("Send").assertIsNotEnabled()
        onNodeWithText("5 words").assertExists()
        onNodeWithText("Back to chat").performClick()
        waitForIdle()
        assertEquals(1, done)
        assertEquals(0, sent)
        assertEquals("A draft to read through", state.text.toString())
    }
}
