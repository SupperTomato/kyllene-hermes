package dev.hermeskotlin.ui.shell

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import dev.hermeskotlin.core.appearance3.Appearance3HighContrast
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Appearance3Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.appearance3.rememberAppearance3Theme
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "de-w340dp-h350dp-mdpi")
class LunaMenuBackTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(TestRule { base, _ ->
        object : org.junit.runners.model.Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(
                    ComponentName(app.packageName, ComponentActivity::class.java.name),
                )
                base.evaluate()
            }
        }
    }).around(compose)

    @Test
    fun backDismissesTheRealMenuAndEditorAtLargeText() {
        val settings = AppSettings(appearance3 = Appearance3Settings(highContrast = Appearance3HighContrast.Amber.key))
        var menu by mutableStateOf(false)
        var edit by mutableStateOf(false)
        compose.setContent {
            val appearance = rememberAppearance3Theme(settings, AccentPalette.Gold)
            hermesTheme(appearance.palette, appearance.look)(MoonlightDawn) {
                CompositionLocalProvider(
                    LocalDesktopLayout provides false,
                    LocalDensity provides Density(LocalDensity.current.density, 1.3f),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        LunaHomeDock(LunaDockPlace.Chats, false, {}, {}, { menu = true })
                    }
                    LunaMenuSheet(menu, lunaMenuShown(settings), "Sample", true, 0, {}, {}, {}, { edit = true }, { menu = false })
                    LunaMenuEditSheet(edit, settings, {}, { edit = false })
                }
            }
        }

        val menuButton = compose.onNodeWithContentDescription("Menü")
        val editButton = compose.onNodeWithText("Menü bearbeiten")
        menuButton.performClick()
        editButton.performScrollTo().assertIsDisplayed()
        backFromSheet()
        compose.runOnIdle { assertFalse(menu) }
        menuButton.assertIsDisplayed().performClick()
        editButton.performScrollTo().performClick()
        compose.onNodeWithText("Fertig").performScrollTo().assertIsDisplayed()
        backFromSheet()
        compose.runOnIdle {
            assertFalse(edit)
            assertFalse(compose.activity.isFinishing)
        }
        menuButton.assertIsDisplayed()
    }

    private fun backFromSheet() {
        compose.runOnUiThread {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.waitForIdle()
    }
}
