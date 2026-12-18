package dev.hermeskotlin.ui.shell

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.SidebarLayout
import dev.hermeskotlin.designsystem.components.SidebarState
import dev.hermeskotlin.designsystem.components.rememberSidebarState
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.shell.LunaHomeBackHandler
import dev.hermeskotlin.ui.shell.LunaShellLayout
import dev.hermeskotlin.ui.shell.LunaShellState
import dev.hermeskotlin.ui.shell.rememberLunaShellState
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Back on a phone in Luna's shell: in the chat it goes to Home (the chat list), and on Home it leaves the app; what's
 * open in front (a sheet, the list's search) takes it first. A docked list (a wide screen) and a desktop keep Back as
 * it was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LunaHomeBackTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(RegisterHostActivity()).around(composeRule)

    private lateinit var shell: LunaShellState

    private fun showShell(
        docksFrom: Dp = 10_000.dp,
        chatShown: Boolean = true,
        desktop: Boolean = false,
        inFront: @Composable () -> Unit = {},
    ) {
        composeRule.setContent {
            HermesTheme(ColorScheme.Light) {
                shell = rememberLunaShellState(rememberSidebarState(), desktop = desktop)
                LunaHomeBackHandler(shell, chatShown, onShowContent = { shell.showContent() }, desktop = desktop)
                LunaShellLayout(shell, dockedBreakpoint = docksFrom, dockedWidth = 304.dp, onDockedWidthChange = null, list = { Text("Chats") }) {
                    Box(Modifier.fillMaxSize()) { Text("Chat") }
                }
                inFront()
            }
        }
        composeRule.waitForIdle()
    }

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun openChat() {
        composeRule.runOnIdle { shell.showContent() }
        composeRule.waitForIdle()
    }

    @Test
    fun aPhoneOpensOnHome() {
        showShell()
        assertTrue(shell.homeShown)
        assertTrue(shell.listShown)
    }

    @Test
    fun backInTheChatGoesHome() {
        showShell()
        openChat()
        assertFalse(shell.homeShown)

        back()

        assertTrue(shell.homeShown)
        assertFalse(composeRule.activity.isFinishing)
    }

    @Test
    fun backOnHomeLeavesTheApp() {
        showShell()

        back()

        assertTrue(composeRule.activity.isFinishing)
    }

    @Test
    fun aHandlerInFrontTakesBackFirst() {
        var searching by mutableStateOf(true)
        showShell { PlatformBackHandler(enabled = searching) { searching = false } }
        openChat()

        back()

        assertFalse(searching)
        assertFalse(shell.homeShown)

        back()

        assertTrue(shell.homeShown)
    }

    @Test
    fun backLeavesAPageOverTheChatAlone() {
        showShell(chatShown = false)
        openChat()

        back()

        assertFalse(shell.homeShown)
        assertTrue(composeRule.activity.isFinishing)
    }

    @Test
    fun aDockedListKeepsBackAsItWas() {
        showShell(docksFrom = 0.dp)
        assertTrue(shell.docked)
        openChat()

        back()

        assertTrue(composeRule.activity.isFinishing)
    }

    @Test
    fun aDesktopStartsOnTheChatAndKeepsBackAsItWas() {
        showShell(desktop = true)
        assertFalse(shell.homeShown)

        back()

        assertTrue(composeRule.activity.isFinishing)
    }

    private class RegisterHostActivity : TestRule {
        override fun apply(base: Statement, description: Description): Statement = object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(
                    ComponentName(app.packageName, ComponentActivity::class.java.name),
                )
                base.evaluate()
            }
        }
    }
}
