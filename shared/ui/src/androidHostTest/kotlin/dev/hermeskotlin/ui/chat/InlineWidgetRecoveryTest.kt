package dev.hermeskotlin.ui.chat

import android.content.ComponentName
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.designsystem.HermesTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A widget on a phone whose WebView is too old offers Update WebView and Retry in place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h700dp-xxhdpi")
class InlineWidgetRecoveryTest {
    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(
                    ComponentName(app.packageName, ComponentActivity::class.java.name),
                )
                base.evaluate()
            }
        }
    }).around(composeRule)

    @Test
    fun updateOpensTheStoreListingAndRetryChecksAgain() {
        var retries = 0
        composeRule.setContent {
            HermesTheme(ColorScheme.Dark) {
                WidgetWebViewRecovery(
                    openUpdate = { openWebViewUpdate(composeRule.activity, "com.android.chrome") },
                    onRetry = { retries++ },
                )
            }
        }
        composeRule.onNodeWithText("This widget needs a newer Android System WebView.").assertExists()
        val update = composeRule.onNodeWithText("Update WebView")
        val retry = composeRule.onNodeWithText("Retry")
        val updateBounds = update.fetchSemanticsNode().boundsInRoot
        val retryBounds = retry.fetchSemanticsNode().boundsInRoot
        assertTrue(updateBounds.right <= retryBounds.left)
        update.performClick()
        assertEquals("market://details?id=com.android.chrome", Shadows.shadowOf(composeRule.activity).nextStartedActivity.dataString)

        // Nothing can open it: say where to look instead.
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        update.performClick()
        composeRule.onNodeWithText("Check your app store or system settings for a WebView update.").assertExists()

        retry.performClick()
        composeRule.onNodeWithText("Check your app store or system settings for a WebView update.").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun theBuiltInProviderGoesToSystemUpdates() {
        val intents = webViewUpdateIntents("com.android.webview")
        assertEquals("android.settings.SYSTEM_UPDATE_SETTINGS", intents.first().action)
        val store = webViewUpdateIntents(null)
        assertEquals(Intent.ACTION_VIEW, store.first().action)
        assertEquals("market://details?id=com.google.android.webview", store.first().dataString)
        assertEquals("https://play.google.com/store/apps/details?id=com.google.android.webview", store.last().dataString)
    }
}
