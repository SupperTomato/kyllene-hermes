package dev.hermeskotlin.ui.luna

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.composeunstyled.theme.ColorScheme
import dev.hermeskotlin.core.files.FilesDownloadState
import dev.hermeskotlin.core.files.FilesDownloadTask
import dev.hermeskotlin.core.gateway.ConnectLink
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.ProvideAppLanguage
import dev.hermeskotlin.ui.files.FilesDownloadsView
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveControlPhone
import dev.hermeskotlin.ui.settings.ConnectPairView
import dev.hermeskotlin.ui.settings.SensitiveControlSettingsView
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LunaOnboardingSurfacesTest {
    @Test
    fun downloadsInBothThemes() {
        val snapshots = LunaOnboardingSnapshotsTest()
        for ((mode, scheme) in modes) {
            snapshots.snapshot("luna-onb-downloads-empty-$mode", scheme) { Downloads(emptyList()) }
            snapshots.snapshot("luna-onb-downloads-queue-$mode", scheme, heightDp = 1000) { Downloads(downloads) }
            snapshots.snapshot("luna-onb-downloads-narrow-$mode", scheme, widthDp = 300, heightDp = 520, fontScale = 1.3f) {
                Downloads(downloads.filter { it.state == FilesDownloadState.Failed })
            }
        }
    }

    @Test
    fun pairingInBothThemes() {
        val snapshots = LunaOnboardingSnapshotsTest()
        for ((mode, scheme) in modes) {
            snapshots.snapshot("luna-onb-pair-$mode", scheme) { Pairing(tokenAvailable = true) }
            snapshots.snapshot("luna-onb-pair-address-only-$mode", scheme) { Pairing(tokenAvailable = false) }
            snapshots.snapshot("luna-onb-pair-narrow-$mode", scheme, widthDp = 300, heightDp = 560, fontScale = 1.3f) {
                Pairing(tokenAvailable = true)
            }
        }
    }

    @Test
    fun sensitivePowersInBothThemes() {
        val snapshots = LunaOnboardingSnapshotsTest()
        for ((mode, scheme) in modes) {
            snapshots.snapshot("luna-onb-sensitive-$mode", scheme) { SensitivePowers(AppSettings()) }
            snapshots.snapshot("luna-onb-sensitive-configured-$mode", scheme, heightDp = 2200) { SensitivePowers(configured) }
            snapshots.snapshot("luna-onb-sensitive-narrow-$mode", scheme, widthDp = 300, heightDp = 600, fontScale = 1.3f) {
                SensitivePowers(configured)
            }
        }
    }

    @Test
    fun narrowDownloadsKeepLongNamesPathsAndFailureReasonsReadable() = narrow {
        setContent {
            SurfaceTheme {
                Downloads(listOf(downloads.first { it.state == FilesDownloadState.Failed }, downloads.first { it.state == FilesDownloadState.Done }))
            }
        }
        val clear = onNodeWithText("Clear finished", useUnmergedTree = true).assertIsDisplayed()
        val failed = onNodeWithText("Stopped:", substring = true, useUnmergedTree = true).assertUnclipped()
        assertTrue(failed.fetchSemanticsNode().boundsInRoot.bottom < clear.fetchSemanticsNode().boundsInRoot.top)
        onNodeWithText(longName, useUnmergedTree = true).assertIsDisplayed().assertUnclipped()
        onNodeWithText("Retry", useUnmergedTree = true).assertIsDisplayed()
        onNode(hasScrollAction()).performScrollToNode(hasText("Saved to", substring = true))
        onNodeWithText("Saved to", substring = true, useUnmergedTree = true).assertIsDisplayed().assertUnclipped()
    }

    @Test
    fun narrowPairingWrapsTheWarningAndKeepsCloseReachable() = narrow {
        var closed = false
        setContent { SurfaceTheme { Pairing(tokenAvailable = true) { closed = true } } }
        onNodeWithContentDescription("Setup QR code for $gatewayLabel").assertIsDisplayed()
        val hint = onNodeWithText("Scan it with", substring = true, useUnmergedTree = true)
        hint.performScrollTo().assertIsDisplayed().assertUnclipped()
        val disclosure = onNodeWithText("Include the session token")
        disclosure.performScrollTo().assertIsDisplayed().assertIsOff()
        val warning = onNodeWithText("Anyone who scans", substring = true, useUnmergedTree = true)
        warning.performScrollTo().assertIsDisplayed().assertUnclipped()
        onNodeWithText("Close").assertIsDisplayed().performClick()
        runOnIdle { assertTrue(closed) }
    }

    @Test
    fun narrowSensitivePowersExposeEntireExplanationsAndPermissionSteps() = narrow(height = 650f) {
        setContent { SurfaceTheme { SensitivePowers(configured) } }
        onNodeWithText("Sensitive powers", useUnmergedTree = true).assertIsDisplayed().assertUnclipped()
        val paragraphs = listOf(
            "Each of these lets Luna",
            "A keyboard for any app",
            "Turn it on in Android’s keyboard list",
            "Hold a volume key",
            "Turn on Luna’s talk key in Accessibility",
            "Volume down",
            "Adds “Run in Termux on this phone”",
            "Allow running commands in Termux",
            "Termux also has to allow other apps",
        )
        for (start in paragraphs) {
            val node = onNodeWithText(start, substring = true, useUnmergedTree = true)
            node.performScrollTo().assertIsDisplayed().assertUnclipped()
        }
    }

    private fun narrow(height: Float = 520f, test: ComposeUiTest.() -> Unit) =
        runSkikoComposeUiTest(size = Size(300f, height), density = Density(1f, fontScale = 1.3f)) { test() }

    private fun SemanticsNodeInteraction.assertUnclipped(): SemanticsNodeInteraction {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val words = layout.layoutInput.text.text
        assertFalse(layout.didOverflowHeight || layout.isLineEllipsized(layout.lineCount - 1), "Text overflowed: $words (${layout.size})")
        val lineWidth = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        assertTrue(lineWidth <= layout.size.width + 1f, "Text exceeded available width: $words ($lineWidth > ${layout.size.width})")
        val bounds = fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width >= lineWidth - 1f && bounds.height >= layout.size.height - 1f, "Viewport clipped $words ($bounds, text=${layout.size})")
        return this
    }

    @Composable
    private fun SurfaceTheme(content: @Composable () -> Unit) {
        ProvideAppLanguage("en") {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                hermesTheme(AccentPalette.Gold)(ColorScheme.Dark) { Box(Modifier.fillMaxSize()) { content() } }
            }
        }
    }

    @Composable
    private fun Pairing(tokenAvailable: Boolean, onDismiss: () -> Unit = {}) {
        ConnectPairView(pairLink, gatewayLabel, tokenAvailable = tokenAvailable, includeToken = false, visible = true, onDismiss = onDismiss, onIncludeToken = {})
    }

    @Composable
    private fun Downloads(tasks: List<FilesDownloadTask>) {
        FilesDownloadsView(tasks, onBack = {}, onCancel = {}, onRetry = {}, onClearEnded = {})
    }

    @Composable
    private fun SensitivePowers(settings: AppSettings) {
        SensitiveControlSettingsView(settings, onUpdate = {}, phone = phone, onBack = {})
    }

    private val modes = listOf("night" to MoonlightNight, "dawn" to MoonlightDawn)
    private val gateway = "https://gateway.example"
    private val gatewayLabel = "Workshop gateway"
    private val pairLink = ConnectLink(gateway, localUrl = "https://workshop.example", name = gatewayLabel).toUri()
    private val longName = "Workshop-inventory-2026-with-annotations-and-reference-photos.pdf"
    private val downloads = listOf(
        FilesDownloadTask("active", gateway, path = "~/field-recordings.zip", name = "field-recordings.zip", total = 8_000_000, done = 3_700_000, state = FilesDownloadState.Running),
        FilesDownloadTask("queued", gateway, path = "~/garden-notes.md", name = "garden-notes.md", state = FilesDownloadState.Queued),
        FilesDownloadTask("saved", gateway, path = "~/plans.pdf", name = "plans.pdf", state = FilesDownloadState.Done, savedTo = "Downloads/Workshop/Reports/December 2026/Reviewed/plans.pdf"),
        FilesDownloadTask("failed", gateway, path = "~/inventory.pdf", name = longName, state = FilesDownloadState.Failed, reason = "The connection closed before the gateway finished sending the file"),
        FilesDownloadTask("cancelled", gateway, path = "~/references.zip", name = "references.zip", state = FilesDownloadState.Cancelled),
    )
    private val configured = AppSettings(sensitiveControl = SensitiveControlSettings(keyboard = true, talkKey = true, termux = true))
    private val phone = object : SensitiveControlPhone {
        override val keyboardListed = false
        override val keyboardInUse = false
        override val talkKeyOn = false
        override val termuxInstalled = true
        override val termuxAllowed = false
        override fun openKeyboardSettings() = Unit
        override fun pickKeyboard() = Unit
        override fun openAccessibilitySettings() = Unit
        override fun askTermux() = Unit
    }
}
