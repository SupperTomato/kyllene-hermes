package dev.hermeskotlin.ui.approvals3

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.chat.ApprovalChoice
import dev.hermeskotlin.core.chat.InputRequest
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Approvals3Settings
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.InputRequestPanel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class Approvals3UiTest {
    private val approval = InputRequest.Approval(
        "a1", "rm -rf build", "recursive delete", null,
        listOf(ApprovalChoice.Once, ApprovalChoice.Session, ApprovalChoice.Always, ApprovalChoice.Deny),
    )

    @Test
    fun slideToApproveReplacesTheButtonAndKeepsDeny() = runComposeUiTest {
        val answers = mutableListOf<JsonObject>()
        setContent {
            HermesTheme(ColorScheme.Light) {
                CompositionLocalProvider(LocalAppSettings provides AppSettings(approvals3 = Approvals3Settings(slideToApprove = true))) {
                    InputRequestPanel(listOf(approval), connected = true, onAnswer = { _, a -> answers += a })
                }
            }
        }
        mainClock.advanceTimeBy(1_000)
        assertTrue(onAllNodesWithTextCount("Allow once") == 0, "Allow once is a slider, not a button")
        onNodeWithText("Deny").assertExists()
        // A screen reader's plain Approve action on the slider allows once.
        onNodeWithContentDescription("Slide to allow this command once").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("once", answers.single()["choice"]!!.jsonPrimitive.content)
    }

    @Test
    fun editDeniesAndHandsTheCommandOver() = runComposeUiTest {
        val answers = mutableListOf<JsonObject>()
        var edited: String? = null
        setContent {
            HermesTheme(ColorScheme.Light) {
                InputRequestPanel(listOf(approval), connected = true, onAnswer = { _, a -> answers += a }, onEdit = { edited = it })
            }
        }
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("Allow once").assertExists()
        onNodeWithContentDescription("Deny, and put the command in the message box", substring = true).performClick()
        assertEquals("deny", answers.single()["choice"]!!.jsonPrimitive.content)
        assertEquals("rm -rf build", edited)
    }

    @Test
    fun withoutEditThereIsNoEditButton() = runComposeUiTest {
        setContent {
            HermesTheme(ColorScheme.Light) { InputRequestPanel(listOf(approval), connected = true, onAnswer = { _, _ -> }) }
        }
        assertEquals(0, onAllNodes(androidx.compose.ui.test.hasContentDescription("Deny, and put the command", substring = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun theSettingsPageChangesItsSettings() = runComposeUiTest {
        var settings by mutableStateOf(AppSettings())
        setContent {
            HermesTheme(ColorScheme.Light) {
                CompositionLocalProvider(LocalAppSettings provides settings) {
                    Approvals3SettingsView(settings, onUpdate = { settings = it(settings) }, onBack = {}, desktop = false)
                }
            }
        }
        // Approving is never made easier by default: the slider and voice answers are off, the reminder on.
        onNodeWithText("Slide to approve").assertIsOff().performClick().assertIsOn()
        assertTrue(settings.approvals3.slideToApprove)
        onNodeWithText("Answer by voice").assertIsOff()
        onNodeWithText("Remind me before it’s denied").assertIsOn()
        assertFalse(settings.approvals3.voiceTriage)
        assertEquals(0, settings.approvals3Phone.autoAnswerSeconds)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text, substring = false)).fetchSemanticsNodes().size
}
