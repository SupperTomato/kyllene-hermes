package dev.hermeskotlin.ui.update

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.crash.CrashRecord
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.update.AppUpdate
import dev.hermeskotlin.core.update.ReleaseNote
import dev.hermeskotlin.core.update.WhatsNewNotes
import dev.hermeskotlin.designsystem.HermesTheme
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.ProvideAppLanguage
import dev.hermeskotlin.ui.looksLikeSecretName
import dev.hermeskotlin.ui.settings.SettingsSyncPreviewDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AppDesktopPortUiTest {

    private val crash = CrashRecord(atMillis = 3_600_000L, type = "java.lang.IllegalStateException", trace = "java.lang.IllegalStateException: boom", appVersion = "1.2.3", platform = "linux")

    @Test
    fun theLastCrashOffersCopyAndOnlySendsWhereACollectorIsSet() = runComposeUiTest {
        val locale = Locale.getDefault()
        var dismissed = 0
        try {
            setContent {
                ProvideAppLanguage("en") { HermesTheme(ColorScheme.Light) {
                    CompositionLocalProvider(LocalAppSettings provides AppSettings()) {
                        CrashReportDialog(crash, onDismiss = { dismissed++ })
                    }
                } }
            }
            onNodeWithText("Kyllene closed unexpectedly").assertExists()
            onNodeWithText("Copy").assertExists()
            // No collector set: no Send, and nothing can leave the device.
            onAllNodesWithText("Send").assertCountEquals(0)
            onNodeWithText("Details").performClick()
            onNodeWithText("java.lang.IllegalStateException: boom", substring = true).assertExists()
            onNodeWithText("Dismiss").performClick()
            runOnIdle { assertEquals(1, dismissed) }
        } finally { Locale.setDefault(locale) }
    }

    @Test
    fun whatsNewListsEachReleasesNotes() = runComposeUiTest {
        val locale = Locale.getDefault()
        var closed = false
        try {
            setContent {
                ProvideAppLanguage("en") { HermesTheme(ColorScheme.Dark) {
                    WhatsNewDialog(WhatsNewNotes("1.2.0", "1.4.0", listOf(ReleaseNote("1.4.0", "Bigger", "- four"), ReleaseNote("1.3.0", "v1.3.0", "")))) { closed = true }
                } }
            }
            onNodeWithText("What’s new in 1.4.0").assertExists()
            onNodeWithText("Bigger").assertExists()
            onNodeWithText("v1.3.0").assertExists()
            onNodeWithText("Got it").performClick()
            runOnIdle { assertTrue(closed) }
        } finally { Locale.setDefault(locale) }
    }

    @Test
    fun aChecksumMismatchIsSaidAndNothingFallsBackToTheBrowser() = runComposeUiTest {
        val locale = Locale.getDefault()
        val uris = mutableListOf<String>()
        val installer = object : VerifyingUpdateInstaller {
            val state = MutableStateFlow<UpdateDownload>(UpdateDownload.Idle)
            override val download: StateFlow<UpdateDownload> = state
            override suspend fun install(update: AppUpdate): Boolean {
                state.value = UpdateDownload.Mismatch
                return true
            }
        }
        try {
            setContent {
                ProvideAppLanguage("en") { HermesTheme(ColorScheme.Light) {
                    CompositionLocalProvider(
                        LocalUpdateOffer provides UpdateOffer(AppUpdate("2.0", "https://fixture.invalid/release", "https://fixture.invalid/app.apk", sha256 = "a".repeat(64))) {},
                        LocalUpdateInstaller provides installer,
                        LocalUriHandler provides object : UriHandler { override fun openUri(uri: String) { uris += uri } },
                    ) { UpdateBanner() }
                } }
            }
            onNodeWithText("Install").performClick()
            waitUntil { installer.state.value == UpdateDownload.Mismatch }
            onNodeWithText("didn’t match its published checksum", substring = true).assertExists()
            runOnIdle { assertTrue(uris.isEmpty()) }
        } finally { Locale.setDefault(locale) }
    }

    @Test
    fun turningSyncOnFirstListsWhatItShares() = runComposeUiTest {
        val locale = Locale.getDefault()
        var confirmed = false
        try {
            setContent {
                ProvideAppLanguage("en") { HermesTheme(ColorScheme.Light) {
                    SettingsSyncPreviewDialog(listOf("showReasoning", "theme"), onDismiss = {}, onConfirm = { confirmed = true })
                } }
            }
            onNodeWithText("These 2 settings", substring = true).assertExists()
            onNodeWithText("• Show reasoning").assertExists()
            onNodeWithText("Turn on").performClick()
            runOnIdle { assertTrue(confirmed) }
        } finally { Locale.setDefault(locale) }
    }

    @Test
    fun secretsAreToldByTheirNames() {
        for (name in listOf("OPENAI_API_KEY", "auth.token", "smtp_password", "github_pat", "client_secret", "model.api_key")) {
            assertTrue(looksLikeSecretName(name), name)
        }
        for (name in listOf("model.default", "display.theme", "agent.max_turns", "voice.keyboard")) {
            assertFalse(looksLikeSecretName(name), name)
        }
    }
}
